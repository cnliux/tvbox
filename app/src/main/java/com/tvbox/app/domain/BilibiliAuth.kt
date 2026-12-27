package com.tvbox.app.domain

import android.os.Environment
import com.tvbox.app.data.network.HttpClients
import com.tvbox.app.util.TLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.net.URLDecoder

/**
 * 哔哩哔哩账号态（宿主侧通用适配，不绑定具体订阅）。
 *
 * 生态里的哔哩哔哩 spider（`csp_Bili` / `csp_BiliFilm` 等）约定：
 * - 登录 cookie 持久化在 `/sdcard/TV/.bilibili_user`（`B.j.g("bilibili_user")`），
 *   启动/初始化时由 jar 内部 `U.t(ext)` 读取；文件为空才回落到 ext 里的 `cookie` 字段；
 * - 部分 spider 版本在 `playerContent` 需要有效 cookie 才能换取 DASH 地址。
 *
 * 因此宿主提供扫码登录并把 cookie 写入同一路径，使任何订阅里的这类站点都自动生效；
 * 写文件失败（如分区存储受限）时，[patchExt] 会把 cookie 注入到 spider 的 ext.cookie 作为兜底。
 */
object BilibiliAuth {
    private const val TAG = "BilibiliAuth"
    private const val FILE_NAME = ".bilibili_user"
    private const val DIR_NAME = "TV"
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/109.0.0.0 Safari/537.36"
    private const val REFERER = "https://www.bilibili.com"
    private const val DEFAULT_BUVID3 = "84B0395D-C9F2-C490-E92E-A09AB48FE26E71636infoc"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Volatile
    private var cachedCookie: String? = null

    /** 应用私有目录中的 cookie 文件；旧版外部存储路径仅用于一次性迁移。 */
    fun cookieFile(): File {
        val ctx = com.github.catvod.Init.context()
        val base = ctx?.filesDir ?: File(System.getProperty("java.io.tmpdir") ?: ".", "tvbox")
        return File(File(base, "bilibili"), FILE_NAME)
    }

    private fun legacyCookieFile(): File = File(File(Environment.getExternalStorageDirectory(), DIR_NAME), FILE_NAME)

    /** 当前保存的 cookie（空串表示未登录）；首次读取时把旧外部存储文件迁到私有目录。 */
    fun cookie(): String {
        cachedCookie?.let { return it }
        val file = cookieFile()
        val text = runCatching {
            if (file.isFile) {
                file.readText().trim()
            } else {
                val legacy = legacyCookieFile()
                if (legacy.isFile) {
                    val migrated = legacy.readText().trim()
                    if (migrated.isNotEmpty()) {
                        save(migrated)
                        runCatching { legacy.delete() }
                    }
                    migrated
                } else {
                    ""
                }
            }
        }.getOrDefault("")
        cachedCookie = text
        return text
    }

    /**
     * 哔哩哔哩接口/播放请求头，字段名与 jar 内部 `U.r()` 保持一致（cookie / User-Agent / Referer）；
     * 未登录时回落到 jar 同款默认 buvid3，保证匿名清晰度仍可请求。
     */
    fun playbackHeaders(): Map<String, String> {
        val value = cookie().ifBlank { "buvid3=$DEFAULT_BUVID3" }
        return linkedMapOf(
            "cookie" to value,
            "User-Agent" to UA,
            "Referer" to REFERER,
        )
    }

    fun isLoggedIn(): Boolean = cookie().isNotBlank()

    /**
     * 保存登录 cookie：先更新进程内缓存，再落盘到 jar 约定的文件路径。
     * @return true 表示已写入文件；false 表示仅缓存成功（文件写入失败，由 ext 注入兜底）。
     */
    fun save(cookie: String): Boolean {
        val value = cookie.trim()
        cachedCookie = value
        if (value.isEmpty()) {
            runCatching { cookieFile().delete() }
            return true
        }
        return runCatching {
            val file = cookieFile()
            val parent = file.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()
            FileOutputStream(file).use { it.write(value.toByteArray(Charsets.UTF_8)) }
            true
        }.onFailure { TLog.w(TAG) { "写入 $FILE_NAME 失败：${it.message}" } }.getOrDefault(false)
    }

    /** 退出登录：清缓存并删除 jar 读取的 cookie 文件。 */
    fun clear() {
        cachedCookie = ""
        runCatching { cookieFile().delete() }
    }

    /**
     * 把已保存的 cookie 注入哔哩哔哩类站点的 ext（仅当 ext 是 JSON 对象且未配置 cookie 时）：
     * 作为「外部存储不可写」环境的兜底，也对任何订阅里的 `csp_Bili*` 站点一视同仁。
     */
    fun patchExt(api: String, ext: String): String {
        val cookie = cookie()
        if (cookie.isBlank()) return ext
        val className = api.trim().removePrefix("csp_")
        if (!className.startsWith("Bili", ignoreCase = true)) return ext
        val trimmed = ext.trim()
        if (!trimmed.startsWith("{")) return ext
        return runCatching {
            val obj = json.parseToJsonElement(trimmed).jsonObject
            val existing = (obj["cookie"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (existing.isNotEmpty()) return ext
            JsonObject(obj + ("cookie" to JsonPrimitive(cookie))).toString()
        }.getOrDefault(ext)
    }

    // ---- 扫码登录 ----

    data class QrCode(val url: String, val qrcodeKey: String)

    sealed interface QrPollResult {
        data class Success(val cookie: String) : QrPollResult
        /** 已扫码，等待手机端确认。 */
        data object Scanned : QrPollResult
        /** 未扫码。 */
        data object Waiting : QrPollResult
        /** 二维码已过期。 */
        data object Expired : QrPollResult
        data class Failed(val reason: String) : QrPollResult
    }

    data class NavInfo(val isLogin: Boolean, val uname: String, val mid: String)

    suspend fun generateQr(): Result<QrCode> = withContext(Dispatchers.IO) {
        runCatching {
            val body = getText("https://passport.bilibili.com/x/passport-login/web/qrcode/generate?source=main-mini")
            val root = json.parseToJsonElement(body).jsonObject
            val data = root["data"] as? JsonObject ?: error("二维码接口无 data")
            val url = data["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val key = data["qrcode_key"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (url.isBlank() || key.isBlank()) error("二维码接口缺少 url/qrcode_key")
            QrCode(url, key)
        }.onFailure { TLog.w(TAG) { "生成登录二维码失败：${it.message}" } }
    }

    suspend fun pollQr(qrcodeKey: String): QrPollResult = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url("https://passport.bilibili.com/x/passport-login/web/qrcode/poll?qrcode_key=$qrcodeKey&source=main_mini")
                .header("User-Agent", UA)
                .header("Referer", REFERER)
                .get()
                .build()
            HttpClients.content.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext QrPollResult.Failed("HTTP ${response.code}")
                val setCookies = response.headers.values("Set-Cookie")
                val body = response.body?.string().orEmpty()
                val root = json.parseToJsonElement(body).jsonObject
                val data = root["data"] as? JsonObject
                    ?: return@withContext QrPollResult.Failed("响应缺少 data")
                val code = data["code"]?.jsonPrimitive?.intOrNull ?: -1
                when (code) {
                    0 -> {
                        val dataUrl = data["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val cookie = buildCookie(setCookies, dataUrl)
                        if (cookie.isBlank()) QrPollResult.Failed("登录成功但未取到 cookie")
                        else QrPollResult.Success(cookie)
                    }
                    86090 -> QrPollResult.Scanned
                    86038 -> QrPollResult.Expired
                    86101 -> QrPollResult.Waiting
                    else -> QrPollResult.Failed(
                        data["message"]?.jsonPrimitive?.contentOrNull ?: "登录失败（code=$code）",
                    )
                }
            }
        }.getOrElse { QrPollResult.Failed(it.message ?: "网络异常") }
    }

    /** 用已保存 cookie 查询账号信息（用于设置页显示昵称 / 校验登录态）。 */
    suspend fun fetchNav(cookie: String = cookie()): NavInfo? = withContext(Dispatchers.IO) {
        if (cookie.isBlank()) return@withContext null
        runCatching {
            val request = Request.Builder()
                .url("https://api.bilibili.com/x/web-interface/nav")
                .header("User-Agent", UA)
                .header("Referer", REFERER)
                .header("Cookie", cookie)
                .get()
                .build()
            HttpClients.content.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                val data = json.parseToJsonElement(body).jsonObject["data"] as? JsonObject ?: return@withContext null
                NavInfo(
                    isLogin = (data["isLogin"] as? JsonPrimitive)?.booleanOrNull == true,
                    uname = (data["uname"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                    mid = (data["mid"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                )
            }
        }.getOrNull()
    }

    private fun getText(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Referer", REFERER)
            .get()
            .build()
        return HttpClients.content.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            response.body?.string().orEmpty()
        }
    }

    /**
     * 对齐 jar 的 cookie 组装：
     * poll 响应的 Set-Cookie + 成功跳转 URL query 参数（排除 ticket/gourl）+ 请求跳转 URL 的 Set-Cookie；
     * 缺少 buvid3 时补默认值。
     */
    private fun buildCookie(pollSetCookies: List<String>, dataUrl: String): String {
        val map = LinkedHashMap<String, String>()
        fun putSetCookies(values: List<String>) {
            for (raw in values) {
                val first = raw.substringBefore(';')
                val eq = first.indexOf('=')
                if (eq <= 0) continue
                val name = first.substring(0, eq).trim()
                val value = first.substring(eq + 1).trim()
                if (name.isNotEmpty()) map[name] = value
            }
        }
        putSetCookies(pollSetCookies)
        if (dataUrl.isNotBlank()) {
            val query = dataUrl.substringAfter('?', "").substringBefore('#')
            if (query.isNotBlank()) {
                for (pair in query.split('&')) {
                    val eq = pair.indexOf('=')
                    if (eq <= 0) continue
                    val name = pair.substring(0, eq).trim()
                    if (name == "ticket" || name == "gourl") continue
                    val rawValue = pair.substring(eq + 1).trim()
                    val value = runCatching { URLDecoder.decode(rawValue, "UTF-8") }.getOrDefault(rawValue)
                    map[name] = value
                }
            }
            runCatching {
                val request = Request.Builder()
                    .url(dataUrl)
                    .header("User-Agent", UA)
                    .header("Referer", REFERER)
                    .get()
                    .build()
                HttpClients.content.newCall(request).execute().use { response ->
                    putSetCookies(response.headers.values("Set-Cookie"))
                }
            }.onFailure { TLog.w(TAG) { "拉取登录跳转 cookie 失败：${it.message}" } }
        }
        if (!map.containsKey("buvid3")) map["buvid3"] = DEFAULT_BUVID3
        return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }
}
