package com.tvbox.app.data

import com.tvbox.app.data.network.HttpClients
import com.tvbox.app.domain.QuantitySettings
import com.tvbox.app.data.network.executeCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 搜索词扩展：把「拼音首字母」翻译成真实片名，并为搜索页提供输入联想。
 *
 * 背景（v1.0.82 修复）：此前只用 360 搜索建议。360 对 `bz` 返回的是「b站 / 壁纸 / b站官网」，
 * 拿这些词去各影视源搜索自然搜不到「宝珠」；随后拼音首字母过滤再把「b站」类结果全滤掉，
 * 用户看到的就是「搜 bz 什么都没有」。影视垂直联想源（爱奇艺 / 腾讯视频）对 `bz` 直接给出
 * 「宝珠」，再用首字母校验一遍，才能既召回正确片名又不引入无关词。
 */
interface SearchKeywordExpander {
    /**
     * 将拼音首字母（如 xclf）扩展为候选中文片名。
     * 非拼音首字母输入返回空列表，调用方回退为原始关键词搜索。
     */
    suspend fun expandInitials(
        query: String,
        limit: Int = QuantitySettings.SearchSuggestionCount.default,
    ): List<String>

    /**
     * 输入联想：不做拼音校验，供搜索页「相关搜索」区展示（中文/英文输入同样可用）。
     * 网络失败返回空列表，UI 直接隐藏该区，不影响搜索主流程。
     */
    suspend fun suggest(
        query: String,
        limit: Int = QuantitySettings.SearchSuggestionCount.default,
    ): List<String> = emptyList()
}

class DefaultSearchKeywordExpander(
    private val client: OkHttpClient = HttpClients.probe,
    /** 单个联想源的单次预算：联想只是增强项，不能拖慢搜索主流程。 */
    private val perProviderTimeoutMs: Long = PROVIDER_TIMEOUT_MS,
) : SearchKeywordExpander {

    /**
     * 原始候选缓存：`updateSearchQuery` 的「相关搜索」与搜索管线的拼音扩展会对同一个词各请求一次，
     * 共用缓存后只打一轮网络；遥控器逐字符输入时也避免每个前缀都重新打三个源。
     * 只缓存合并后的原始候选，过滤/排序仍按各自语义实时计算。
     */
    private val rawCache = object : LinkedHashMap<String, CacheEntry>(CACHE_MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry>?): Boolean =
            size > CACHE_MAX_ENTRIES
    }

    private class CacheEntry(val words: List<String>, val fetchedAtMs: Long)

    /** 同词进行中的拉取：缓存尚未写入时并发调用只打一轮网络，其余等待共享结果。 */
    private val inFlight = HashMap<String, CompletableDeferred<List<String>>>()

    override suspend fun expandInitials(query: String, limit: Int): List<String> = withContext(Dispatchers.IO) {
        val normalized = query.trim()
        if (!isPinyinInitialQuery(normalized)) {
            return@withContext emptyList()
        }
        // 总预算兜底：联想只是让搜索更准，不能把「输入 bz 回车」拖成好几秒。
        val fetched = candidatesFor(normalized)
        // 候选数直接决定搜索扇出（每个候选 × 全部视频源）。首字母查询只需最像的几条：
        // 上限 3 条正好覆盖「宝珠（完全档）+ 宝珠传奇 / 宝珠电视剧（前缀档）」，
        // 再多就把一次点击放大成 6~8 轮，低端盒子上明显变慢。
        selectInitialCandidates(fetched, normalized, MAX_INITIAL_CANDIDATES)
    }

    override suspend fun suggest(query: String, limit: Int): List<String> = withContext(Dispatchers.IO) {
        val normalized = query.trim()
        if (normalized.isEmpty()) return@withContext emptyList()
        candidatesFor(normalized).take(limit)
    }

    /** 取候选：命中未过期缓存直接用，否则带总预算拉一轮并写入缓存。 */
    private suspend fun candidatesFor(normalized: String): List<String> {
        val now = System.currentTimeMillis()
        synchronized(rawCache) {
            rawCache[normalized]?.let { entry ->
                if (now - entry.fetchedAtMs <= CACHE_TTL_MS) return entry.words
            }
        }
        // 合并重复在途请求：联想（450ms 防抖）与搜索管线的拼音扩展（280ms 防抖）几乎同时
        // 打同一个词，缓存尚未写入，不合并就会各发一轮三源请求。
        val owner = CompletableDeferred<List<String>>()
        val existing = synchronized(inFlight) { inFlight.putIfAbsent(normalized, owner) }
        if (existing != null) return existing.await()
        try {
            val fetched = withTimeoutOrNull(TOTAL_TIMEOUT_MS) { fetchAll(normalized) }.orEmpty()
            if (fetched.isNotEmpty()) {
                synchronized(rawCache) { rawCache[normalized] = CacheEntry(fetched, now) }
            }
            owner.complete(fetched)
            return fetched
        } catch (error: Throwable) {
            // 发起方被取消时，等待方拿到空候选自行兜底，不被连带取消。
            owner.complete(emptyList())
            if (error is CancellationException) throw error
            return emptyList()
        } finally {
            synchronized(inFlight) { inFlight.remove(normalized, owner) }
        }
    }

    /** 并行请求全部联想源；单源失败/超时只丢该源，不影响其它源。 */
    private suspend fun fetchAll(query: String): List<String> = coroutineScope {
        val requests = providers.map { provider ->
            async {
                runCatching { fetch(provider, query) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrDefault(emptyList())
            }
        }
        mergeCandidates(requests.awaitAll())
    }

    private suspend fun fetch(provider: SuggestProvider, query: String): List<String> {
        val request = Request.Builder()
            .url(provider.url(query))
            .header("User-Agent", MOBILE_USER_AGENT)
            .build()
        val body = withTimeoutOrNull(perProviderTimeoutMs) {
            client.executeCancellable(request).use { response -> response.body.string() }
        } ?: return emptyList()
        return runCatching { provider.parse(body) }.getOrDefault(emptyList())
    }

    private companion object {
        const val PROVIDER_TIMEOUT_MS = 3_500L
        /** 联想总预算：超时就用已拿到的候选，剩下的交给原文关键词兜底。 */
        const val TOTAL_TIMEOUT_MS = 6_000L
        /** 候选缓存条数（Lru 语义）：遥控器逐字符输入时前缀词不多，32 条足够。 */
        const val CACHE_MAX_ENTRIES = 32
        /** 候选缓存有效期：联想词变化慢，10 分钟内重复搜索不必重打网络。 */
        const val CACHE_TTL_MS = 10L * 60L * 1000L
        /**
         * 首字母查询最多用几个候选词扇出。每个候选会对全部视频源各发一轮请求，
         * 低端盒子上多一轮就多几百毫秒。3 条正好覆盖
         * 「宝珠（完全档）+ 宝珠传奇 / 宝珠电视剧（前缀档）」，都能进入结果列表。
         */
        const val MAX_INITIAL_CANDIDATES = 3
        const val MOBILE_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
    }
}

/**
 * 从多源候选里挑出「拼音首字母能拼出查询词」的片名，按可信度排好序返回。
 *
 * 排序优先级（v1.0.84 起，交错取用以保证候选「换片」）：
 * 1. 主片名：完全档第一名（`bz` → 宝珠），源优先级保证影视源候选在前；
 * 2. 其它完全档：与主片名无关但同为首字母的候选（不忠 / 北辙南辕）；
 * 3. 同系列：以主片名开头的候选（宝珠 → 宝珠代露娃 / 宝珠传奇）；
 * 4. 前缀档与包含档，前几档凑不满时兜底。
 *
 * 为什么把「其它完全档」插到「同系列」前面：三个候选全落在同一系列时
 * （宝珠 / 宝珠电视剧 / 宝珠代露娃），搜出来的仍是同一部片的不同来源，
 * 用户看到的还是「只有宝珠」。交错取一条不同片，结果区才有真正的多部影片。
 *
 * 为什么要 limit 上限：每个候选都会对全部视频源各发一轮请求，
 * 上限由调用方控制（当前 3 条），避免一次点击放大成 6~8 轮。
 */
internal fun selectInitialCandidates(
    candidates: List<String>,
    query: String,
    limit: Int,
): List<String> {
    if (candidates.isEmpty() || limit <= 0) return emptyList()
    val normalized = query.trim().lowercase()
    if (normalized.isEmpty()) return candidates.take(limit)
    val initials = candidates.map { it to initialsOf(it) }
    val exact = rankInitialCandidates(
        initials.filter { (_, seq) -> seq == normalized }.map { it.first },
        normalized,
    )
    val prefix = initials
        .filter { (_, seq) -> seq.length > normalized.length && seq.startsWith(normalized) }
        .map { it.first }
    val loose = initials
        .filter { (_, seq) -> seq.contains(normalized) && !seq.startsWith(normalized) }
        .map { it.first }

    // 主片名：完全档的第一名（源优先级已保证影视源的候选在前）。
    val primary = exact.firstOrNull()
    // 同系列：以主片名开头的候选（「宝珠」→「宝珠代露娃 / 宝珠传奇」）。
    val family = if (primary == null) {
        emptyList()
    } else {
        rankInitialCandidates(
            candidates.filter { it != primary && it.startsWith(primary) },
            normalized,
        )
    }
    // 其它完全档（「不忠」「北辙南辕」）：与主片名无关，但同样是 bz 的合法候选。
    val otherExact = exact.drop(1)
    val prefixed = rankInitialCandidates(prefix, normalized)
    val looseRanked = rankInitialCandidates(loose, normalized)

    // 交错取用，保证候选「换片」而不是全落在同一系列里：
    // 只按「主片名 + 同系列」取，搜 bz 得到的是「宝珠 / 宝珠电视剧 / 宝珠代露娃」，
    // 三个候选搜出来的仍是同一部片的不同来源，结果区看起来还是「只有宝珠」。
    // 按 主片名 → 其它完全档 → 同系列 → 前缀档 → 包含档 的顺序各取一条，
    // 结果区才会同时出现「宝珠」和「不忠」这类不同的片。
    val ordered = LinkedHashSet<String>()
    primary?.let { ordered.add(it) }
    otherExact.firstOrNull()?.let { ordered.add(it) }
    family.firstOrNull()?.let { ordered.add(it) }
    otherExact.drop(1).forEach { ordered.add(it) }
    family.drop(1).forEach { ordered.add(it) }
    prefixed.forEach { ordered.add(it) }
    looseRanked.forEach { ordered.add(it) }
    return ordered.take(limit)
}

/**
 * 联想源顺序即优先级：影视垂直源在前（支持拼音首字母），综合搜索源垫底兜底。
 * 每个源只贡献清洗后的片名候选，统一由 [mergeCandidates] 去重计分。
 */
private val providers: List<SuggestProvider> = listOf(
    SuggestProvider(
        name = "iqiyi",
        url = { query -> "https://suggest.video.iqiyi.com/?if=mobile&key=${encodeQuery(query)}" },
        parse = ::parseIqiyiSuggestions,
    ),
    SuggestProvider(
        name = "tencent",
        url = { query ->
            "https://tv.aiseet.atianqi.com/i-tvbin/qtv_video/search/get_search_smart_box" +
                "?format=json&page_num=0&page_size=10&key=${encodeQuery(query)}"
        },
        parse = ::parseTencentSuggestions,
    ),
    SuggestProvider(
        name = "360",
        url = { query -> "https://sug.so.360.cn/suggest?word=${encodeQuery(query)}&encodein=utf-8&encodeout=utf-8" },
        // 360 是综合搜索源，返回「b站 / 壁纸 / b站官网」这类营销长词条；
        // 走一遍出现频次统计再裁后缀，能滤掉一批纯站点名，剩下的交给拼音首字母校验。
        parse = { raw -> extractTitleCandidates(parseSuggestionWords(raw), limit = 6) },
    ),
)

private class SuggestProvider(
    val name: String,
    val url: (String) -> String,
    val parse: (String) -> List<String>,
)

private fun encodeQuery(query: String): String =
    java.net.URLEncoder.encode(query, "UTF-8")

private val suggestionJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    isLenient = true
}

@Serializable
private data class SuggestionResponse(val result: List<SuggestionItem> = emptyList())

@Serializable
private data class SuggestionItem(val word: String = "")

internal fun parseSuggestionWords(rawResponse: String): List<String> =
    runCatching {
        suggestionJson.decodeFromString<SuggestionResponse>(rawResponse).result.map { it.word }
    }.getOrDefault(emptyList())

@Serializable
private data class IqiyiResponse(val data: List<IqiyiItem> = emptyList())

@Serializable
private data class IqiyiItem(val name: String = "")

/** 爱奇艺联想：`data[].name` 直接就是片名，对拼音首字母支持最好（bz → 宝珠）。 */
internal fun parseIqiyiSuggestions(rawResponse: String): List<String> =
    runCatching {
        suggestionJson.decodeFromString<IqiyiResponse>(rawResponse).data
            .mapNotNull { normalizeSuggestionTitle(it.name) }
    }.getOrDefault(emptyList())

@Serializable
private data class TencentResponse(val data: TencentData? = null)

@Serializable
private data class TencentData(val search_data: TencentSearch? = null)

@Serializable
private data class TencentSearch(val vecGroupData: List<TencentGroup> = emptyList())

@Serializable
private data class TencentGroup(val group_data: List<TencentItem> = emptyList())

@Serializable
private data class TencentItem(
    val action: TencentAction? = null,
    val cell_info: TencentCellInfo? = null,
)

@Serializable
private data class TencentAction(val actionArgs: TencentArgs? = null)

@Serializable
private data class TencentArgs(val search_keyword: TencentStringValue? = null)

@Serializable
private data class TencentStringValue(val strVal: String = "")

@Serializable
private data class TencentCellInfo(val title: String = "")

/** 腾讯视频「猜你想搜」：片名藏在 actionArgs.search_keyword.strVal，缺失时退回 cell_info.title。 */
internal fun parseTencentSuggestions(rawResponse: String): List<String> =
    runCatching {
        suggestionJson.decodeFromString<TencentResponse>(rawResponse).data
            ?.search_data?.vecGroupData.orEmpty()
            .flatMap { it.group_data }
            .mapNotNull { item ->
                val keyword = item.action?.actionArgs?.search_keyword?.strVal.orEmpty()
                normalizeSuggestionTitle(keyword.ifBlank { item.cell_info?.title.orEmpty() })
            }
    }.getOrDefault(emptyList())

private val pinyinInitialPattern = Regex("[a-zA-Z]{2,12}")

/** 只接受纯字母且长度 2~12 的输入，避免把英文片名或中文误判为拼音首字母。 */
internal fun isPinyinInitialQuery(query: String): Boolean =
    pinyinInitialPattern.matches(query.trim())

private val titleNoiseMarkers = listOf(
    "在线观看",
    "免费观看",
    "免费版",
    "完整版",
    "高清",
    "剧情介绍",
    "分集介绍",
    "演员表",
    "百度百科",
    "第一集",
    "第二集",
    "下载",
    "星辰影院",
    "策驰影院",
    "在线看",
)

private val titleSuffixes = listOf("电视剧", "电影", "综艺", "动漫", "动画", "纪录片")

/**
 * 联想源返回的是「宝珠电视剧在线观看完整版」这类长词条，
 * 这里裁掉营销后缀并统计候选片名，出现次数越多的片名越可信。
 */
internal fun extractTitleCandidates(words: List<String>, limit: Int = 3): List<String> {
    if (words.isEmpty()) return emptyList()
    val scores = LinkedHashMap<String, Int>()
    words.forEachIndexed { index, raw ->
        val candidate = normalizeSuggestionTitle(raw) ?: return@forEachIndexed
        val weight = (words.size - index) * 2
        scores[candidate] = (scores[candidate] ?: 0) + weight
    }
    return scores.entries
        .sortedWith(
            compareByDescending<Map.Entry<String, Int>> { it.value }
                .thenBy { it.key.length },
        )
        .map { it.key }
        .filter { it.length in 2..14 }
        .take(limit)
}

/** 多源候选合并：保持源优先级顺序去重（前序源的结果更可信）。 */
internal fun mergeCandidates(groups: List<List<String>>): List<String> {
    val merged = LinkedHashSet<String>()
    groups.forEach { group -> group.forEach { if (it.isNotBlank()) merged.add(it.trim()) } }
    return merged.toList()
}

/**
 * 拼音首字母候选排序：首字母**完全等于**查询词的片名最可信
 * （`bz` → 「宝珠」= bz，而「宝珠电视剧」= bzd 只是前缀命中），同档再取更短的。
 */
internal fun rankInitialCandidates(candidates: List<String>, query: String): List<String> {
    val normalized = query.trim().lowercase()
    if (normalized.isEmpty()) return candidates
    return candidates.sortedWith(
        compareBy<String> { candidate ->
            when (initialsOf(candidate)) {
                normalized -> 0
                else -> 1
            }
        }.thenBy { it.length },
    )
}

/** 片名的拼音首字母序列（与 [PinyinInitialsMatcher.matches] 同口径，供排序使用）。 */
private fun initialsOf(name: String): String = buildString {
    for (ch in name) {
        if (ch.isWhitespace()) continue
        val initial = PinyinInitialsMatcher.firstInitial(ch.toString()) ?: continue
        append(initial.lowercaseChar())
    }
}

internal fun normalizeSuggestionTitle(raw: String): String? {
    var title = raw.trim()
    if (title.isBlank()) return null
    val cutIndex = titleNoiseMarkers
        .map { title.indexOf(it) }
        .filter { it >= 0 }
        .minOrNull()
    if (cutIndex != null) {
        title = title.substring(0, cutIndex)
    }
    title = title.trim { it == ' ' || it == '·' || it == '-' || it == '，' || it == ',' || it == '。' || it == '.' }
    titleSuffixes.forEach { suffix ->
        if (title.length > suffix.length + 1 && title.endsWith(suffix)) {
            title = title.removeSuffix(suffix).trim()
        }
    }
    if (title.length < 2 || title.length > 14) return null
    if (title.none { it.code > 127 }) return null
    return title
}