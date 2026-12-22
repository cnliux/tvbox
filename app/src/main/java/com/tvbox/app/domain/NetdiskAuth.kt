package com.tvbox.app.domain

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL

/**
 * 网盘登录鉴权（对标 FongMi 网盘登录）。
 *
 * 账号数据在 [AppSettings.netdiskAccounts]（key=网盘标识，value=账号凭据 JSON）持久化。
 * 播放网盘直链时由播放器数据源工厂调用 [authHeadersFor] 注入鉴权头：
 * - 阿里云盘：直链需要 `Authorization: Bearer <access_token>`（由 refresh_token 换取并缓存）；
 * - 夸克网盘：直链需要 `Cookie: <pan.quark.cn cookie>`。
 *
 * 本对象只做纯函数鉴权与 token 换取，不持有账号数据；账号 map 由调用方提供。
 */
object NetdiskAuth {

    /** 序列化账号凭据的 Json 配置（与设置 codec 一致，容忍未知字段）。 */
    val json: Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
    }

    // ---- 网盘 host 识别 ----

    /**
     * 各网盘的直链域名后缀（含子域）。命中即按对应网盘注入鉴权头。
     * 只列「实际下发直链/下载」的域，避免把登录态带到无关接口。
     */
    private val HOST_SUFFIXES: Map<NetdiskKind, List<String>> = linkedMapOf(
        // 阿里云盘：直链/resolution 的下载地址。
        NetdiskKind.Aliyun to listOf("aliyundrive.com", "alipan.com", "aliyundrive.net"),
        // 夸克网盘：直链下载地址。
        NetdiskKind.Quark to listOf("quark.cn", "quarkcloud.cn"),
        // UC 网盘：与夸克同源基础设施，直链落在 UC 域。
        NetdiskKind.Uc to listOf("uc.cn", "ucweb.com"),
        // 115：直链走 115 自己的 CDN 域。
        NetdiskKind.Yun115 to listOf("115.com", "115cdn.com"),
        // 123 云盘：下载域名按线路轮换（123pan / 123684 / 123865 / 123912）。
        NetdiskKind.Yun123 to listOf("123pan.com", "123684.com", "123865.com", "123912.com"),
        // 天翼云盘。
        NetdiskKind.Yun189 to listOf("189.cn"),
        // 百度网盘：下载直链在 baidupcs。
        NetdiskKind.Baidu to listOf("baidu.com", "baidupcs.com"),
        // 迅雷云盘。
        NetdiskKind.Xunlei to listOf("xunlei.com"),
    )

    /** 依 host 命中网盘类型；未命中返回 null（非网盘直链，不注入）。 */
    fun kindForHost(host: String): NetdiskKind? {
        val h = host.lowercase()
        if (h.isBlank()) return null
        return HOST_SUFFIXES.entries.firstOrNull { (_, suffixes) ->
            suffixes.any { h == it || h.endsWith(".$it") }
        }?.key
    }

    // ---- 凭据序列化 ----

    fun encode(account: NetdiskAccount): String = json.encodeToString(account)

    fun decode(raw: String): NetdiskAccount? = try {
        json.decodeFromString<NetdiskAccount>(raw)
    } catch (e: Exception) {
        null
    }

    /** 从账号 map 取指定网盘的已登录凭据；未登录返回 null。 */
    fun accountOf(accounts: Map<String, String>, kind: NetdiskKind): NetdiskAccount? =
        accounts[kind.storageKey]?.let(::decode)

    /** 是否已登录（对应网盘有有效凭据）。 */
    fun isLoggedIn(accounts: Map<String, String>, kind: NetdiskKind): Boolean =
        accountOf(accounts, kind)?.let { hasCredential(it, kind) } ?: false

    private fun hasCredential(account: NetdiskAccount, kind: NetdiskKind): Boolean = when (kind) {
        NetdiskKind.Aliyun -> account.refreshToken.isNotBlank()
        // 其余网盘均以登录后的域 cookie 作为凭据。
        else -> account.cookie.isNotBlank()
    }

    // ---- 鉴权头构建 ----

    /**
     * 为某 host 的网盘直链构建鉴权请求头。
     * - 阿里云盘：`Authorization: Bearer <access_token>`（未缓存/过期时尝试换取一次）；
     * - 其余网盘：`Cookie: <cookie>`（与 FongMi 网盘播放口径一致）。
     * 非网盘 host 或未登录返回空 map，调用方原样继续。
     */
    fun authHeadersFor(host: String, accounts: Map<String, String>): Map<String, String> {
        val kind = kindForHost(host) ?: return emptyMap()
        val account = accountOf(accounts, kind) ?: return emptyMap()
        if (!hasCredential(account, kind)) return emptyMap()
        return when (kind) {
            NetdiskKind.Aliyun -> aliyunHeaders(account)
            else -> mapOf("Cookie" to account.cookie)
        }
    }

    /**
     * 把网盘登录态同步给 spider jar：网盘类 spider 从宿主的默认 SharedPreferences
     * 读 `quarkCookie` / `ucCookie` / `yun115Cookie` / `yun123Account` / `baiduCookie` /
     * `xunleiAccount`（键名对齐 FongMi 与 jar 字符串）。不同步会出现「已登录仍无法观看」。
     */
    fun syncJarPrefs(accounts: Map<String, String>) {
        val context = runCatching { com.github.catvod.Init.context() }.getOrNull() ?: return
        val prefs = runCatching {
            android.preference.PreferenceManager.getDefaultSharedPreferences(context)
        }.getOrNull() ?: return
        val editor = prefs.edit()
        var changed = false
        for (kind in NetdiskKind.entries) {
            val key = kind.jarPrefKey ?: continue
            val value = accountOf(accounts, kind)?.cookie.orEmpty()
            if (prefs.getString(key, null) == value) continue
            editor.putString(key, value)
            changed = true
        }
        if (changed) runCatching { editor.apply() }
    }

    private fun aliyunHeaders(account: NetdiskAccount): Map<String, String> {
        // 优先用缓存的 access_token：进程内缓存 > 持久化字段，未过期直接用。
        val cached = tokenCache.get(account.refreshToken)
            ?: account.accessToken.takeIf { it.isNotBlank() && !isExpired(account.accessTokenExpiresAtMs) }
        if (cached != null) return mapOf("Authorization" to "Bearer $cached")
        // 无可用 token：用 refresh_token 同步换取一次；失败则回退原始 refresh_token 头（放行，成败由播放结果决定）。
        val token = refreshAliyunAccessTokenSync(account.refreshToken)
        if (token != null) {
            tokenCache.set(account.refreshToken, token)
            return mapOf("Authorization" to "Bearer $token")
        }
        return mapOf("Authorization" to "Bearer ${account.refreshToken}")
    }

    private fun isExpired(expiresAtMs: Long): Boolean =
        expiresAtMs <= 0L || expiresAtMs <= System.currentTimeMillis()

    // ---- 阿里云盘 refresh_token → access_token 换取 ----

    /** 阿里云盘公开 token 接口：用 refresh_token 换 access_token；失败返回 null。 */
    suspend fun refreshAliyunAccessToken(refreshToken: String): String? =
        withContext(Dispatchers.IO) { refreshAliyunAccessTokenSync(refreshToken) }

    private fun refreshAliyunAccessTokenSync(refreshToken: String): String? {
        if (refreshToken.isBlank()) return null
        return try {
            val connection = URL("https://api.aliyundrive.com/oauth/access_token")
                .openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = 8_000
                connection.readTimeout = 8_000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 12) TVBox-Android/1.3",
                )
                val body = json.encodeToString(TokenReq(refresh_token = refreshToken))
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                if (connection.responseCode !in 200..299) return null
                val resp = connection.inputStream.bufferedReader().use { it.readText() }
                json.parseToJsonElement(resp).jsonObject["access_token"]?.jsonPrimitive?.contentOrNull
            } finally {
                connection.disconnect()
            }
        } catch (e: Exception) {
            null
        }
    }

    /** 阿里云盘 token 换取的请求体。 */
    @Serializable
    private data class TokenReq(
        val grant_type: String = "refresh_token",
        val refresh_token: String,
    )

    /**
     * 进程内 access_token 缓存：避免每次播放都走网络换取。
     * 仅本次进程有效；持久化 accessToken 由登录成功时经 ViewModel 写入。
     */
    private object tokenCache {
        private var token: String? = null
        private var refresh: String = ""
        private var atMs: Long = 0L
        private const val TTL_MS = 90L * 60L * 1000L

        @Synchronized
        fun set(refreshToken: String, accessToken: String) {
            token = accessToken
            refresh = refreshToken
            atMs = System.currentTimeMillis()
        }

        @Synchronized
        fun get(refreshToken: String): String? {
            val cached = token ?: return null
            if (refresh != refreshToken) return null
            if (System.currentTimeMillis() - atMs > TTL_MS) return null
            return cached
        }
    }
}

/**
 * 进程内网盘账号 map 的全局持有点（对标 [com.tvbox.app.data.network.GlobalUserAgent]）：
 * 播放器数据源工厂（[com.tvbox.app.ui.headerAwareMediaSourceFactory]）在构建请求头时读取，
 * 由 ViewModel 在设置加载/网盘登录变更时推入，无需把账号逐层传给播放器。
 */
object GlobalNetdiskAccounts {
    @Volatile
    var value: Map<String, String> = emptyMap()
}
