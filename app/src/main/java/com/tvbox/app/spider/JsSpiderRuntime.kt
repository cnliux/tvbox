package com.tvbox.app.spider

import android.content.Context
import com.github.catvod.crawler.Spider
import com.github.catvod.crawler.SpiderNull
import com.tvbox.app.util.TLog
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.select.Elements
import org.mozilla.javascript.ClassShutter
import org.mozilla.javascript.Context as RhinoContext
import org.mozilla.javascript.Function
import org.mozilla.javascript.NativeArray
import org.mozilla.javascript.NativeJSON
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import org.mozilla.javascript.Wrapper
import org.mozilla.javascript.json.JsonParser
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * JS spider 运行时（TVBox type 4 生态：api 为 .js 脚本地址）。
 *
 * 每个 .js 站点一个 [SpiderJs] 实例：脚本按 URL 下载（2MiB 上限，与 jar 同口径），
 * 在 Rhino 沙箱作用域中执行，宿主注入 TVBox 生态常用的全局助手（req/pdfh/pdfa/pd/
 * md5/base64/aes/setItem 等）。脚本约定导出 init/home/homeVod/category/detail/search/play
 * 等函数，返回 MacCMS 风格 JSON（字符串或对象均可）。
 *
 * 兼容口径为生态主流子集：不支持的助手以空实现兜底，脚本缺函数按空结果处理，
 * 不会比「站点不可用」更差；失败原因进 logcat（SpiderJarLog）便于报障定位。
 *
 * .py 站点当前无 Python 运行时，仅保留导入建模（见 SpiderSource），不进入本运行时。
 */
object JsSpiderRuntime {

    internal const val TAG = "JsSpider"
    // HttpClients.content 的响应体上限 20MiB，这里脚本收紧到 2MiB（生态脚本远小于此）。
    internal const val MAX_JS_BYTES = 2L * 1024 * 1024

    @Volatile
    private var appContext: Context? = null

    /** 已实例化的 js 站点（键 md5(api|ext)）。失败站点不缓存，允许重试。 */
    private val spiders = ConcurrentHashMap<String, Spider>()

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** 与 [SpiderRuntime.apiFor] 对接：js 站点返回可用的 Spider，失败返回 SpiderNull。 */
    fun getSpider(source: SpiderSource): Spider {
        val key = md5Hex("${source.api.trim()}|${source.ext}")
        val cached = spiders[key]
        if (cached != null) return cached
        val context = appContext ?: return SpiderNull()
        val spider = SpiderJs(source, context)
        return synchronized(key.intern()) {
            spiders[key] ?: run {
                if (spider.ensureLoaded()) {
                    spiders.put(key, spider) ?: spider
                } else {
                    // 加载失败不缓存：网络恢复/脚本修正后允许重试。
                    SpiderNull()
                }
            }
        }
    }

    fun remove(api: String, ext: String) {
        spiders.remove(md5Hex("${api.trim()}|$ext"))
    }

    fun clear() {
        spiders.values.forEach { it.destroy() }
        spiders.clear()
    }

    internal fun md5Hex(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { String.format("%02x", it) }
}

/**
 * 一个 .js 站点的 Spider 实现：延迟下载脚本 → 建立带宿主助手的作用域 → 按调用分发到脚本函数。
 * 所有调用点都在 SpiderApi 的 IO 线程；作用域访问以 synchronized 串行（Rhino 作用域非线程安全）。
 */
internal class SpiderJs(
    private val source: SpiderSource,
    private val appContext: Context,
) : Spider() {

    private var scope: Scriptable? = null
    private var loadError: String = ""

    /** 下载并初始化脚本作用域；成功后返回 true，失败记录原因（只报一次）。 */
    fun ensureLoaded(): Boolean {
        if (scope != null) return true
        val script = downloadScript(source.api.trim()) ?: return false
        return try {
            val context = RhinoContext.enter()
            try {
                context.optimizationLevel = -1 // Android 无 JIT 类，必须解释执行
                context.languageVersion = RhinoContext.VERSION_ES6
                context.setClassShutter(JsClassShutter)
                val newScope = context.initStandardObjects()
                val newEnv = JsEnv(source, newScope, appContext)
                ScriptableObject.putProperty(newScope, "env", RhinoContext.javaToJS(newEnv, newScope))
                context.evaluateString(newScope, BOOTSTRAP_JS, "js-bootstrap", 1, null)
                context.evaluateString(newScope, script, "spider-js", 1, null)
                this.siteKey = source.siteKey
                scope = newScope
                true
            } finally {
                RhinoContext.exit()
            }
        } catch (t: Throwable) {
            loadError = t.message ?: t.javaClass.simpleName
            SpiderJarLog.failure("js 脚本执行失败 key=${source.siteKey} err=$loadError")
            false
        }
    }

    private fun downloadScript(url: String): String? {
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
            SpiderJarLog.failure("js 站点拒绝：api 不是 http(s) 脚本地址 key=${source.siteKey}")
            return null
        }
        return runCatching {
            val request = okhttp3.Request.Builder().url(url).get().build()
            com.tvbox.app.data.network.HttpClients.content.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw java.io.IOException("HTTP ${response.code}")
                val bytes = response.body.byteStream().readBytes()
                if (bytes.size > JsSpiderRuntime.MAX_JS_BYTES) throw java.io.IOException("脚本超过 ${JsSpiderRuntime.MAX_JS_BYTES} 字节上限")
                String(bytes, Charsets.UTF_8)
            }
        }.onFailure {
            SpiderJarLog.failure("js 脚本下载失败 key=${source.siteKey} err=${it.message}")
        }.getOrNull()
    }

    /** 调用脚本函数：缺函数/抛异常返回空串，由上层按「空结果」处理。 */
    private fun callJs(name: String, args: Array<Any?>): String {
        val currentScope = scope ?: return ""
        return synchronized(currentScope) {
            val context = try {
                RhinoContext.enter()
            } catch (t: Throwable) {
                return@synchronized ""
            }
            try {
                val fn = ScriptableObject.getProperty(currentScope, name)
                if (fn !is Function) return@synchronized ""
                val jsArgs = args.map { RhinoContext.javaToJS(it, currentScope) }.toTypedArray()
                val result = fn.call(context, currentScope, currentScope, jsArgs)
                stringify(currentScope, result)
            } catch (t: Throwable) {
                TLog.w(JsSpiderRuntime.TAG) { "js ${source.siteKey}.$name 失败: ${t.message}" }
                ""
            } finally {
                RhinoContext.exit()
            }
        }
    }

    /** 脚本返回可能是字符串或 JSON 对象：统一序列化成 MacCMS JSON 文本。 */
    private fun stringify(scope: Scriptable, result: Any?): String = when (result) {
        null -> ""
        is String -> result
        is CharSequence -> result.toString()
        is Wrapper -> stringify(scope, result.unwrap())
        else -> {
            val context = RhinoContext.enter()
            try {
                NativeJSON.stringify(context, scope, result, null, null)?.toString().orEmpty()
            } finally {
                RhinoContext.exit()
            }
        }
    }

    override fun init(context: Context, extend: String) {
        ensureLoaded()
        callJs("init", arrayOf(extend))
    }

    override fun homeContent(filter: Boolean): String = callJs("home", arrayOf(filter))

    override fun homeVideoContent(): String = callJs("homeVod", arrayOf<Any?>())

    override fun categoryContent(tid: String, pg: String, filter: Boolean, extend: HashMap<String, String>): String =
        callJs("category", arrayOf(tid, pg, filter, extend))

    override fun detailContent(ids: List<String>): String = callJs("detail", arrayOf(ids.joinToString(",")))

    override fun searchContent(key: String, quick: Boolean): String = callJs("search", arrayOf(key, quick, "1"))

    override fun searchContent(key: String, quick: Boolean, pg: String): String =
        callJs("search", arrayOf(key, quick, pg))

    override fun playerContent(flag: String, id: String, vipFlags: List<String>): String =
        callJs("play", arrayOf(flag, id, vipFlags))

    override fun liveContent(url: String): String = callJs("live", arrayOf(url))

    override fun action(action: String): String? {
        val result = callJs("action", arrayOf(action))
        return result.ifBlank { null }
    }

    override fun destroy() {
        scope = null
        JsSpiderRuntime.remove(source.api, source.ext)
    }
}

/** 站点级请求头（source.header JSON）作为 req 的默认头。 */
internal fun parseSpiderSiteHeader(headerJson: String): Map<String, String> {
    if (headerJson.isBlank()) return emptyMap()
    return runCatching {
        val obj = JSONObject(headerJson)
        val map = LinkedHashMap<String, String>()
        obj.keys().forEach { key ->
            val value = obj.opt(key)?.toString()
            if (!value.isNullOrBlank()) map[key] = value
        }
        map
    }.getOrDefault(emptyMap())
}

/** Rhino 类访问兜底：阻断脚本直接操作进程/文件系统/网络套接字的 Java 类（网络统一走 req 助手）。 */
private object JsClassShutter : ClassShutter {
    private val denyPrefixes = listOf(
        "java.lang.Runtime", "java.lang.ProcessBuilder", "java.io.File",
        "java.io.FileInputStream", "java.io.FileOutputStream", "java.net.Socket",
        "java.net.ServerSocket", "dalvik.", "android.app.",
    )

    override fun visibleToScripts(fullClassName: String): Boolean =
        denyPrefixes.none { fullClassName.startsWith(it) }
}

/** req 助手的返回：属性 + json() 方法（Rhino 按 bean 规则直接访问）。 */
class JsResp internal constructor(
    val content: String,
    val code: Int,
    val headers: Map<String, String>,
    val cookies: String,
) {
    fun json(): Any? {
        val context = RhinoContext.enter()
        try {
            return JsonParser(context, context.initStandardObjects()).parseValue(content)
        } finally {
            RhinoContext.exit()
        }
    }
}

/**
 * 宿主助手集合：bootstrap 脚本把这里的公开方法挂成全局函数（req/pdfh/pdfa/pd/...）。
 * 保持非 private 顶层类：Rhino 反射调用 host 对象方法时需要可访问的类与方法。
 */
internal class JsEnv(
    internal val source: SpiderSource,
    private val scope: Scriptable,
    appContext: Context,
) {
    private val defaultHeaders: Map<String, String> = parseSpiderSiteHeader(source.header)
    private val prefs = appContext.getSharedPreferences("tvbox_js_spider_prefs", Context.MODE_PRIVATE)
    private val keyPrefix = "${source.siteKey.take(64)}:"

    // ── 网络助手 ──────────────────────────────────────────────────────────

    fun req(url: String, options: Any? = null): JsResp {
        val opts = jsMap(options)
        val headers = LinkedHashMap<String, String>()
        defaultHeaders.forEach { (k, v) -> headers[k] = v }
        jsMap(opts["headers"]).forEach { (k, v) -> headers[k] = v }
        val method = opts["method"]?.toString()?.uppercase()?.takeIf { it == "POST" } ?: "GET"
        val builder = okhttp3.Request.Builder().url(url.trim())
        headers.forEach { (k, v) -> builder.header(k, v) }
        if (method == "POST") {
            val body = opts["body"]?.toString().orEmpty()
            val contentType = headers.entries
                .firstOrNull { it.key.equals("Content-Type", true) }?.value
                ?: "application/x-www-form-urlencoded"
            builder.post(body.toRequestBody(contentType.toMediaTypeOrNull()))
        }
        com.tvbox.app.data.network.HttpClients.content.newCall(builder.build()).execute().use { response ->
            val content = response.body.string()
            val respHeaders = LinkedHashMap<String, String>()
            response.headers.forEach { (k, v) -> respHeaders[k] = v }
            val cookies = response.headers("Set-Cookie").joinToString("; ")
            return JsResp(content, response.code, respHeaders, cookies)
        }
    }

    fun get(url: String, headers: Any? = null): JsResp =
        req(url, mapOf("headers" to headers))

    fun post(url: String, body: String, headers: Any? = null): JsResp =
        req(url, mapOf("method" to "POST", "body" to body, "headers" to headers))

    // ── HTML 规则助手（FongMi 生态口径子集）──────────────────────────────

    fun pdfh(html: String, rule: String): String {
        val parts = rule.split("&&").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return ""
        val last = parts.last()
        val selectorParts: List<String> = when {
            last.isExtractKeyword() -> parts.dropLast(1).ifEmpty { listOf("body") }
            last.contains('@') -> {
                // a@href 形态：@ 前仍是选择器，@ 后是属性名。
                val selector = last.substringBeforeLast('@').trim()
                parts.dropLast(1) + listOf(selector.ifEmpty { "a" })
            }
            else -> parts
        }
        val element = selectFirst(html, selectorParts) ?: return ""
        return when {
            last.equals("Text", true) || last.equals("text", true) -> element.text()
            last.equals("textNodes", true) -> element.wholeText()
            last.equals("Html", true) || last.equals("html", true) -> element.html()
            last.equals("outerHtml", true) -> element.outerHtml()
            last.contains('@') -> element.attr(last.substringAfterLast('@')).ifBlank { element.text() }
            else -> element.text()
        }.trim()
    }

    fun pdfa(html: String, rule: String): NativeArray {
        val parts = rule.split("&&").map { it.trim() }.filter { it.isNotEmpty() }
        val items = if (parts.isEmpty()) emptyList() else selectAll(html, parts).map { it.outerHtml() }
        val context = RhinoContext.enter()
        try {
            val wrapped = items.map { RhinoContext.javaToJS(it, scope) }.toTypedArray()
            return NativeArray(wrapped)
        } finally {
            RhinoContext.exit()
        }
    }

    fun pd(html: String, rule: String, baseUrl: String): String {
        val value = pdfh(html, rule)
        if (value.isBlank()) return ""
        return resolveUrl(baseUrl, value)
    }

    // ── KV 助手 ──────────────────────────────────────────────────────────

    fun setItem(key: String, value: String) {
        prefs.edit().putString(keyPrefix + key, value).apply()
    }

    fun getItem(key: String): String = prefs.getString(keyPrefix + key, null).orEmpty()

    fun clearItem(key: String) {
        prefs.edit().remove(keyPrefix + key).apply()
    }

    // ── 工具助手 ──────────────────────────────────────────────────────────

    fun md5(text: String): String = JsSpiderRuntime.md5Hex(text)

    fun base64Encode(text: String): String =
        android.util.Base64.encodeToString(text.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP)

    fun base64Decode(text: String): String = runCatching {
        String(android.util.Base64.decode(text, android.util.Base64.DEFAULT), Charsets.UTF_8)
    }.getOrDefault("")

    fun aesDecrypt(text: String, key: String, iv: String): String = runAes(Cipher.DECRYPT_MODE, text, key, iv)

    fun aesEncrypt(text: String, key: String, iv: String): String = runAes(Cipher.ENCRYPT_MODE, text, key, iv)

    fun joinUrl(base: String, relative: String): String = resolveUrl(base, relative)

    fun getProxyUrl(encodeUrl: String? = null): String = ""

    fun log(message: String) {
        TLog.w("JsSpider") { "js ${source.siteKey}: ${message.take(300)}" }
    }

    // ── 内部实现 ──────────────────────────────────────────────────────────

    private fun runAes(mode: Int, text: String, key: String, iv: String): String = runCatching {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        val keyBytes = decodeKeyOrIv(key)
        val ivBytes = decodeKeyOrIv(iv)
        cipher.init(mode, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(ivBytes))
        if (mode == Cipher.DECRYPT_MODE) {
            String(cipher.doFinal(android.util.Base64.decode(text, android.util.Base64.DEFAULT)), Charsets.UTF_8)
        } else {
            android.util.Base64.encodeToString(cipher.doFinal(text.toByteArray(Charsets.UTF_8)), android.util.Base64.NO_WRAP)
        }
    }.getOrDefault("")

    /** key/iv 兼容 base64 与原文两种形态；统一截断/补齐到 16 字节。 */
    private fun decodeKeyOrIv(text: String): ByteArray = runCatching {
        android.util.Base64.decode(text, android.util.Base64.DEFAULT)
    }.getOrElse { text.toByteArray(Charsets.UTF_8) }
        .let { bytes -> if (bytes.size >= 16) bytes.copyOf(16) else bytes + ByteArray(16 - bytes.size) }

    private fun resolveUrl(base: String, relative: String): String {
        val rel = relative.trim()
        if (rel.startsWith("http://", true) || rel.startsWith("https://", true)) return rel
        return runCatching {
            if (rel.startsWith("//")) {
                val scheme = java.net.URI(base.trim()).scheme ?: "https"
                return "$scheme:$rel"
            }
            java.net.URI(base.trim()).resolve(rel).toString()
        }.getOrDefault(rel)
    }

    private fun jsMap(value: Any?): Map<String, String> = when (value) {
        null -> emptyMap()
        is Wrapper -> jsMap(value.unwrap())
        is Map<*, *> -> value.entries.associate { (k, v) ->
            val unwrapped = if (v is Wrapper) v.unwrap() else v
            k.toString() to unwrapped?.toString().orEmpty()
        }
        else -> emptyMap()
    }

    /** 选择器段 → Jsoup CSS。支持 class:xxx / id:xxx / tag:xxx / 普通 css / 尾部 .N 索引（1 起）。 */
    private fun cssOf(segment: String): String {
        var css = segment
        val indexMatch = Regex("\\.(\\d+)$").find(css)
        var index = -1
        if (indexMatch != null) {
            index = indexMatch.groupValues[1].toInt()
            css = css.removeSuffix(indexMatch.value)
        }
        return when {
            css.startsWith("class:", true) -> "." + css.substringAfter(':')
            css.startsWith("id:", true) -> "#" + css.substringAfter(':')
            css.startsWith("tag:", true) -> css.substringAfter(':')
            else -> css
        } + if (index > 0) ":nth-of-type($index)" else ""
    }

    private fun String.isExtractKeyword(): Boolean = when (this.lowercase()) {
        "text", "textnodes", "html", "outerhtml" -> true
        else -> false
    }

    private fun selectFirst(html: String, selectorParts: List<String>): Element? {
        var current: Elements = Elements(Jsoup.parse(html).body())
        selectorParts.forEach { segment ->
            current = current.select(cssOf(segment))
            if (current.isEmpty()) return null
            current = Elements(current.first() ?: return null)
        }
        return current.first()
    }

    private fun selectAll(html: String, selectorParts: List<String>): Elements {
        var current: Elements = Elements(Jsoup.parse(html).body())
        selectorParts.forEach { segment ->
            current = current.select(cssOf(segment))
            if (current.isEmpty()) return Elements()
        }
        return current
    }
}

/**
 * 宿主助手挂载脚本：把 env 上的方法挂成生态全局函数。
 * 逐个包一层函数而非直接赋引用，保证 Rhino 以 JS 帧调用（this 无关）。
 */
private const val BOOTSTRAP_JS = """
var req = function(url, options) { return env.req(url, options); };
var get = function(url, headers) { return env.get(url, headers); };
var post = function(url, body, headers) { return env.post(url, body, headers); };
var fetch = function(url, options) { return env.req(url, options); };
var pdfh = function(html, rule) { return env.pdfh(html, rule); };
var pdfa = function(html, rule) { return env.pdfa(html, rule); };
var pd = function(html, rule, baseUrl) { return env.pd(html, rule, baseUrl); };
var pd2 = function(html, rule, baseUrl) { return env.pd(html, rule, baseUrl); };
var setItem = function(key, value) { return env.setItem(key, value); };
var getItem = function(key) { return env.getItem(key); };
var clearItem = function(key) { return env.clearItem(key); };
var md5 = function(text) { return env.md5(text); };
var base64Encode = function(text) { return env.base64Encode(text); };
var base64Decode = function(text) { return env.base64Decode(text); };
var aesEncrypt = function(text, key, iv) { return env.aesEncrypt(text, key, iv); };
var aesDecrypt = function(text, key, iv) { return env.aesDecrypt(text, key, iv); };
var joinUrl = function(base, relative) { return env.joinUrl(base, relative); };
var getProxyUrl = function(encodeUrl) { return env.getProxyUrl(encodeUrl); };
var log = function(message) { env.log(message); };
var print = function(message) { env.log(message); };
var getVar = function(key) { return env.getItem(key); };
var setVar = function(key, value) { return env.setItem(key, value); };
var siteKey = env.source.siteKey;
"""
