package com.tvbox.app.data

import com.tvbox.app.domain.ApiLine
import com.tvbox.app.domain.Category
import com.tvbox.app.domain.Movie
import com.tvbox.app.domain.PagedMovies
import com.tvbox.app.domain.PlaySource
import com.tvbox.app.domain.cleanHtml
import com.tvbox.app.spider.PlaybackPlayUrl
import com.tvbox.app.spider.SpiderSourceCodec
import com.tvbox.app.spider.isDirectPlayableUrl
import com.tvbox.app.domain.isBlockedContent
import com.tvbox.app.domain.parsePlaySources
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class MacCmsResponse(
    val code: Int = 0,
    val msg: String = "",
    val page: JsonElement? = null,
    val pagecount: JsonElement? = null,
    val total: JsonElement? = null,
    // MacCMS / App 源常在响应根级声明「播放地址是否需要网页解析」：
    // parse=1 或 jx=1 时 vod_play_url 多为网页而非直链，需要走嗅探（对齐 FongMi ParseJob）。
    @Serializable(with = FlexibleTypeId::class)
    val parse: Int = 0,
    @Serializable(with = FlexibleTypeId::class)
    val jx: Int = 0,
    @SerialName("class")
    val categories: List<CategoryDto> = emptyList(),
    val list: List<VodDto> = emptyList(),
) {
    fun toPagedMovies(apiLine: ApiLine): PagedMovies {
        val hiddenCategoryIds = hiddenCategoryIdsFor(apiLine)
        val blockedCategoryIds = mutableSetOf<Int>()
        var addedBlockedCategory: Boolean
        do {
            addedBlockedCategory = false
            categories.forEach { category ->
                if (
                    category.typeId > 0 &&
                    (isBlockedContent(cleanHtml(category.typeName)) || category.typePid in blockedCategoryIds)
                ) {
                    addedBlockedCategory = blockedCategoryIds.add(category.typeId) || addedBlockedCategory
                }
            }
        } while (addedBlockedCategory)

        return PagedMovies(
            page = page.asInt(defaultValue = 1).coerceAtLeast(1),
            pageCount = pagecount.asInt(defaultValue = 1).coerceAtLeast(1),
            // 部分 spider 用 Int.MAX_VALUE 表示「总数未知」：直接显示会变成「共 2147483647 部」。
            total = total.asInt(defaultValue = 0).coerceAtLeast(0).let { if (it >= Int.MAX_VALUE) 0 else it },
            apiLine = apiLine,
            categories = inferMacCmsCategoryParents(
                categories
                    .filterNot { it.typeId in blockedCategoryIds }
                    .mapNotNull { it.toDomainOrNull(hiddenCategoryIds) },
            ),
            movies = list
                .filterNot { it.typeId in blockedCategoryIds }
                .mapNotNull {
                    it.toDomainOrNull(apiLine, needsPlayParse = parse != 0 || jx != 0)
                        ?.withPlaybackHeaders(apiLine.headers)
                },
        )
    }
}

/**
 * 分类提取：优先 `class[]`；部分 MacCMS 源 `ac=list` 不返回 `class`（或只返回影片列表），
 * 此时从 `list[]` 的 `type_id/type_name` 反推分类，避免首页分类栏整块为空。
 */
fun MacCmsResponse.categoriesOrDerived(apiLine: ApiLine? = null): List<Category> {
    val hiddenCategoryIds = hiddenCategoryIdsFor(apiLine)
    val fromClass = categories.mapNotNull { it.toDomainOrNull(hiddenCategoryIds) }
    if (fromClass.isNotEmpty()) return inferMacCmsCategoryParents(fromClass)
    val derived = list.mapNotNull { vod ->
        val id = vod.typeId
        val name = cleanHtml(vod.typeName)
        if (id <= 0 || name.isBlank() || isBlockedContent(name)) {
            null
        } else {
            Category(id = id, parentId = vod.typeId1.coerceAtLeast(0), name = name)
        }
    }.distinctBy { it.id }
    val derivedIds = derived.mapTo(HashSet()) { it.id }
    return inferMacCmsCategoryParents(
        derived.map { category ->
            val parentId = category.parentId
            if (parentId == category.id || parentId !in derivedIds) category.copy(parentId = 0) else category
        },
    )
}

@Serializable
data class CategoryDto(
    @SerialName("type_id")
    @Serializable(with = FlexibleTypeId::class)
    val typeId: Int = 0,
    @SerialName("type_pid")
    @Serializable(with = FlexibleTypeId::class)
    val typePid: Int = 0,
    @SerialName("type_name")
    val typeName: String = "",
    // MacCMS/spider 生态的分类筛选声明（class[].filters）：类型/地区/年份/排序等。
    val filters: List<FilterGroupDto> = emptyList(),
) {
    fun toDomainOrNull(hiddenCategoryIds: Set<Int> = emptySet()): Category? {
        if (typeId <= 0 || typeName.isBlank()) return null
        if (typeId in hiddenCategoryIds) return null
        val name = cleanHtml(typeName)
        if (isBlockedContent(name)) return null
        return Category(
            id = typeId,
            parentId = typePid.coerceAtLeast(0),
            name = name,
            filters = filters.mapNotNull { it.toDomainOrNull() },
        )
    }
}

/** class[].filters[] 分组：`{name, key, value[]}`（word/class 类无 key 的输入项跳过）。 */
@Serializable
data class FilterGroupDto(
    val name: String = "",
    val key: String = "",
    val value: List<FilterValueDto> = emptyList(),
) {
    fun toDomainOrNull(): com.tvbox.app.domain.CategoryFilterGroup? {
        if (name.isBlank() || key.isBlank() || value.isEmpty()) return null
        val values = value.mapNotNull { it.toDomainOrNull() }
        if (values.isEmpty()) return null
        return com.tvbox.app.domain.CategoryFilterGroup(name = name.trim(), key = key.trim(), values = values)
    }
}

/** filters[].value[] 选项：`{n: 显示名, v: 提交值}`（n 兼容数字/字符串）。 */
@Serializable
data class FilterValueDto(
    val n: JsonElement? = null,
    val v: String = "",
) {
    fun toDomainOrNull(): com.tvbox.app.domain.CategoryFilterValue? {
        if (v.isBlank()) return null
        val label = n?.jsonPrimitive?.content?.trim().orEmpty().ifBlank { v.trim() }
        return com.tvbox.app.domain.CategoryFilterValue(label = label, value = v.trim())
    }
}

@Serializable
data class VodDto(
    // vod_id 兼容数字与字符串（含 URL）：字符串 ID 统一收成 String，
    // 数字 ID 仍走原 Int 语义，超界/非数字在映射时单独处理，避免整包解析失败。
    @SerialName("vod_id")
    @Serializable(with = FlexibleVodId::class)
    val vodId: String = "",
    @SerialName("type_id")
    @Serializable(with = FlexibleTypeId::class)
    val typeId: Int = 0,
    @SerialName("type_name")
    val typeName: String = "",
    @SerialName("type_id_1")
    @Serializable(with = FlexibleTypeId::class)
    val typeId1: Int = 0,
    @SerialName("vod_name")
    val vodName: String = "",
    @SerialName("vod_sub")
    val vodSub: String = "",
    @SerialName("vod_class")
    val vodClass: String = "",
    @SerialName("vod_tag")
    val vodTag: String = "",
    @SerialName("vod_pic")
    val vodPic: String = "",
    @SerialName("vod_actor")
    val vodActor: String = "",
    @SerialName("vod_director")
    val vodDirector: String = "",
    @SerialName("vod_content")
    val vodContent: String = "",
    @SerialName("vod_blurb")
    val vodBlurb: String = "",
    @SerialName("vod_remarks")
    val vodRemarks: String = "",
    @SerialName("vod_area")
    val vodArea: String = "",
    @SerialName("vod_lang")
    val vodLang: String = "",
    @SerialName("vod_year")
    val vodYear: String = "",
    @SerialName("vod_duration")
    val vodDuration: String = "",
    @SerialName("vod_play_from")
    val vodPlayFrom: String = "",
    @SerialName("vod_play_url")
    val vodPlayUrl: String = "",
) {
    fun toDomainOrNull(
        apiLine: ApiLine,
        needsPlayParse: Boolean = false,
        /**
         * 是否套用内容过滤（`伦理` / `电影解说`）。
         * 浏览列表要过滤（产品选择），但详情映射不能再过滤：详情描述里出现这些词时
         * 整条会被丢掉，用户看到的是「主线路获取失败」，而 FongMi 不做这层过滤、照样能播。
         */
        applyContentFilter: Boolean = true,
    ): Movie? {
        val rawId = vodId.trim()
        if (rawId.isBlank()) return null
        // 列表必须要有片名（否则卡片空白）；详情里 jar 常不回 `vod_name`（`*Amns` 壳站实测就是这样），
        // 此时仍要保留条目，片名由列表阶段记下的名字兜底——FongMi 也不做这个校验。
        if (applyContentFilter && vodName.isBlank()) return null
        if (vodName.isNotBlank()) RawVodIdStore.rememberName(apiLine.id, rawId, cleanHtml(vodName))
        // 域模型 id 仍是 Int（UI/历史/详情接口全链路按 Int 索引）：
        // - 数字 ID 在 int32 内直接使用，超出范围单条跳过（PE-13）；
        // - 字符串 ID（盘搜 URL / App 源）生成稳定代理 ID，详情前由 RawVodIdStore 还原。
        val numericId = rawId.toLongOrNull()
        val id = when {
            numericId == null -> RawVodIdStore.surrogate(apiLine.id, rawId)
            // 只有「原样等于数字规范形式」才直接当 Int：带前导零的 ID（`00123`）转成 123 后
            // 回传给 jar 就变样了，详情/取流会查不到——FongMi 全程用字符串 ID，不存在这个问题。
            numericId.toString() == rawId && numericId in 1..Int.MAX_VALUE.toLong() -> numericId.toInt()
            // 超出 int32 的「数字 ID」不能丢条目：短剧/聚合站大量使用雪花 ID
            // （如 7641639037580608046），此前直接 return null 会把整页条目丢光，
            // 表现为「分类下无条目」，而 FongMi 用 String ID 能正常打开。
            else -> RawVodIdStore.surrogate(apiLine.id, rawId)
        }
        if (
            applyContentFilter &&
            isBlockedContent(
                vodName,
                vodSub,
                typeName,
                vodClass,
                vodTag,
                vodRemarks,
                vodContent,
                vodBlurb,
            )
        ) {
            return null
        }
        return Movie(
            id = id,
            apiLineId = apiLine.id,
            apiLineName = apiLine.name,
            name = cleanHtml(vodName),
            typeId = typeId,
            typeName = cleanHtml(typeName),
            posterUrl = normalizePosterUrl(vodPic, apiLine),
            remarks = cleanHtml(vodRemarks),
            year = cleanHtml(vodYear),
            area = cleanHtml(vodArea),
            language = cleanHtml(vodLang),
            actor = cleanHtml(vodActor),
            director = cleanHtml(vodDirector),
            duration = cleanHtml(vodDuration),
            description = cleanHtml(vodContent.ifBlank { vodBlurb }),
            playSources = parsePlaySources(vodPlayFrom, vodPlayUrl)
                .let { sources -> markSpiderPlaceholders(sources, apiLine) }
                .let { if (needsPlayParse) it.withSniffTargets() else it },
        )
    }
}

/**
 * spider 站点详情里的占位 id（base64/裸 id/网盘 key）不在详情阶段解析，
 * 统一打上 needsPlayerContent 标记，播放时按当前集调用一次 spider.playerContent。
 * 直链（含 pan/quark 自定义 scheme）保持原样，避免多一次无意义请求。
 */
private fun markSpiderPlaceholders(sources: List<PlaySource>, apiLine: ApiLine): List<PlaySource> {
    // 双口径判定：baseUrl 是 spider 伪 URL，或行 id 来自 spider_ 前缀（自定义源重建时 baseUrl 可能被归一）。
    // 只要漏判一次，占位 id（如 `NBY-...|...@end`）就会被当作 URL 交给 ExoPlayer，
    // 报 2001/3003 的误导性错误——因此这里宁可多包一层。
    val isSpider = apiLine.baseUrls.firstOrNull()?.let(SpiderSourceCodec::isSpiderUrl) == true ||
        apiLine.id.startsWith("spider_")
    if (!isSpider) return sources
    return sources.map { source ->
        source.copy(
            episodes = source.episodes.map { episode ->
                if (episode.url.isBlank() || isDirectPlayableUrl(episode.url) || PlaybackPlayUrl.isWrapped(episode.url)) {
                    episode
                } else {
                    episode.copy(
                        url = PlaybackPlayUrl.encode(
                            url = episode.url,
                            headers = emptyMap(),
                            needsSniff = false,
                            flag = source.name,
                            needsPlayerContent = true,
                            lineId = apiLine.id,
                        ),
                    )
                }
            },
        )
    }
}

/**
 * MacCMS 根级 parse/jx=1：把非直链的播放页包成 `tvbox-play://` 嗅探目标。
 * 直链（m3u8/mp4/flv/ts 等）保持原样，避免无谓地走 WebView。
 */
private fun List<PlaySource>.withSniffTargets(): List<PlaySource> = map { source ->
    source.copy(
        episodes = source.episodes.map { episode ->
            val url = episode.url
            if (url.startsWith("http", ignoreCase = true) && !isDirectMediaUrl(url)) {
                // 携带播放源 flag，供全局 parses 按 ext.flag 选解析接口（对齐 FongMi getParses(type, flag)）。
                episode.copy(url = PlaybackPlayUrl.encode(url, emptyMap(), needsSniff = true, flag = source.name))
            } else {
                episode
            }
        },
    )
}

private fun isDirectMediaUrl(url: String): Boolean {
    val path = url.substringBefore('?').substringBefore('#').lowercase()
    return listOf(".m3u8", ".mp4", ".flv", ".ts", ".mkv", ".m4a", ".mp3").any(path::endsWith)
}

/**
 * 详情响应 → 可播放 Movie：补齐 parse/jx 嗅探包装与站点级请求头（与列表口径一致）。
 * 此前详情走 `toDomainOrNull` 直出，丢了站点头与嗅探包装，导致「列表能播、点进详情起播 403 / 拿到网页地址」。
 */
internal fun MacCmsResponse.primaryPlayableMovieOrNull(
    apiLine: ApiLine,
    /**
     * 详情响应里 `vod_id` 缺失时的兜底 ID（用请求时用的那个）。
     * 部分短剧/聚合站的 detailContent 不回填 vod_id，此前 `toDomainOrNull` 直接判空，
     * 表现为「主线路获取失败」，而 FongMi 用请求 ID 继续往下取流。
     */
    fallbackId: String? = null,
): Movie? {
    val needsPlayParse = parse != 0 || jx != 0
    return list.firstOrNull()
        ?.let { vod ->
            val withId = if (vod.vodId.isBlank() && !fallbackId.isNullOrBlank()) vod.copy(vodId = fallbackId) else vod
            // 详情缺片名：用列表阶段记下的名字兜底，否则详情页标题会是空的。
            if (withId.vodName.isBlank()) {
                val remembered = RawVodIdStore.nameOf(apiLine.id, withId.vodId)
                if (!remembered.isNullOrBlank()) withId.copy(vodName = remembered) else withId
            } else {
                withId
            }
        }
        // 详情映射不做内容过滤：过滤只用于浏览列表，否则详情描述命中关键词会让整片「消失」。
        ?.toDomainOrNull(apiLine, needsPlayParse = needsPlayParse, applyContentFilter = false)
        ?.withPlaybackHeaders(apiLine.headers)
}

/** 站点级 header 挂到每一集播放地址上（播放器/投屏复用 `tvbox-play://` 包装）。 */
private fun Movie.withPlaybackHeaders(headers: Map<String, String>): Movie {
    if (headers.isEmpty()) return this
    return copy(
        playSources = playSources.map { source ->
            source.copy(
                episodes = source.episodes.map { episode ->
                    val wrapped = PlaybackPlayUrl.decode(episode.url)
                    if (wrapped != null) {
                        // 已包装（parse=1 嗅探占位 / 已带 playerContent header）：站点头并入包装，
                        // playerContent 显式头优先，站点头补齐缺失项；不再整条跳过导致站点头丢失。
                        val merged = headers + wrapped.headers
                        episode.copy(
                            url = PlaybackPlayUrl.encode(
                                url = wrapped.url,
                                headers = merged,
                                needsSniff = wrapped.needsSniff,
                                flag = wrapped.flag,
                                parseDirective = wrapped.parseDirective,
                                clickScript = wrapped.clickScript,
                                timeoutSec = wrapped.timeoutSec,
                                needsPlayerContent = wrapped.needsPlayerContent,
                                lineId = wrapped.lineId,
                                mime = wrapped.mime,
                                qualities = wrapped.qualities,
                            ),
                        )
                    } else {
                        episode.copy(url = PlaybackPlayUrl.encode(episode.url, headers, needsSniff = false))
                    }
                },
            )
        },
    )
}

/** FongMi UrlAdapter 同口径：只裁掉已知请求头后缀，URL 里的 `@`（query/path）必须保留。 */
private val POSTER_HEADER_SUFFIX = Regex("@(?:Headers|Cookie|Referer|User-Agent)=", RegexOption.IGNORE_CASE)

/**
 * 采集站镜像域名并列写法：`http://h1,h2,h3/upload/x.jpg`（authority 里逗号分隔多个镜像）。
 * 直接当 URL 用会得到非法 host（表现为整站海报全灰），这里取第一个镜像。
 */
internal fun firstMirrorUrl(raw: String): String {
    val schemeEnd = raw.indexOf("://")
    if (schemeEnd <= 0) return raw
    val rest = raw.substring(schemeEnd + 3)
    val slash = rest.indexOf('/')
    val authority = if (slash >= 0) rest.substring(0, slash) else rest
    if (!authority.contains(',')) return raw
    val first = authority.split(',').map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return raw
    return raw.substring(0, schemeEnd + 3) + first + if (slash >= 0) rest.substring(slash) else ""
}

internal fun stripPosterHeaderSuffix(raw: String): String {
    val match = POSTER_HEADER_SUFFIX.find(raw) ?: return raw
    if (match.range.first == 0) return raw
    return raw.substring(0, match.range.first).trim()
}

private fun normalizePosterUrl(raw: String, apiLine: ApiLine): String {
    val text = raw.trim()
    if (text.isEmpty()) return ""
    // 部分源把 vod_pic 写成 JSON 数组（["https://...jpg"]）或方括号包裹：取第一条并去引号。
    val bracket = text.removePrefix("[").substringBefore("]").trim()
    val candidate = if (text.startsWith("[") && bracket.isNotEmpty()) bracket else text
    val cleaned = candidate.trim().trim('"', '\'').trim()
    if (cleaned.isEmpty()) return ""
    // 生态约定：图片地址可带 `@Header=Value` 后缀（jar 直接拼在 pic 后面），必须截断，
    // 否则 Coil 拿到带 `@...` 的非法 URL，表现为「源有数据但海报全灰」。
    val mirrored = firstMirrorUrl(cleaned)
    val bare = stripPosterHeaderSuffix(mirrored).ifEmpty { mirrored }
    val siteRoot = runCatching {
        val uri = java.net.URI(apiLine.baseUrls.firstOrNull().orEmpty())
        if (uri.scheme != null && uri.host != null) "${uri.scheme}://${uri.host}" else ""
    }.getOrDefault("")
    return when {
        bare.startsWith("//") -> "https:$bare"
        bare.startsWith("http://", ignoreCase = true) || bare.startsWith("https://", ignoreCase = true) -> bare
        // 站内相对路径（/upload/x.jpg）补站点根，否则 Coil 拿到相对地址必失败（「缺少封面」）。
        bare.startsWith("/") && siteRoot.isNotEmpty() -> siteRoot + bare
        !bare.contains("://") && siteRoot.isNotEmpty() -> "$siteRoot/$bare"
        else -> bare
    }
}

private fun JsonElement?.asInt(defaultValue: Int): Int {
    val primitive = this?.jsonPrimitive ?: return defaultValue
    return primitive.intOrNull ?: primitive.content.toIntOrNull() ?: defaultValue
}

private val legacyQuantumHiddenCategoryIds = setOf(41, 42, 43, 44)

/**
 * 41–44 是旧量子采集源的演员/资讯分类，属于站点私有分类，不能对所有源一刀切隐藏
 * （通用站点里 44 是正常的「港台动漫」等分类）。
 */
private fun hiddenCategoryIdsFor(apiLine: ApiLine?): Set<Int> {
    val baseUrl = apiLine?.baseUrls?.firstOrNull().orEmpty()
    val host = runCatching { java.net.URI(baseUrl).host }.getOrNull().orEmpty().lowercase()
    val isLegacyQuantum = host.contains("lziapi.com") ||
        host.contains("lzzy.tv") ||
        host.startsWith("lzizy")
    return if (isLegacyQuantum) legacyQuantumHiddenCategoryIds else emptySet()
}
