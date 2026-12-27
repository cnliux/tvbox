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

    /** siteKey -> JS 站点实例，供 /proxy?siteKey=... 精确定位。 */
    private val bySiteKey = ConcurrentHashMap<String, SpiderJs>()

    /** 最近一次访问的 JS 站点，对应 FongMi JsLoader.recent（/proxy?do=js 默认路由目标）。 */
    @Volatile
    private var recent: SpiderJs? = null

    /**
     * 配置声明的 JS 站点（siteKey → source）：站点尚未被进入时 `/proxy?do=js&siteKey=`
     * 也能惰性创建实例，消除「先进站点才能代理」的时序边界。
     */
    private val declared = ConcurrentHashMap<String, SpiderSource>()

    fun registerDeclared(source: SpiderSource) {
        if (source.siteKey.isNotBlank() && SpiderSource.isJsApi(source.api)) {
            declared[source.siteKey] = source
        }
    }

    fun clearDeclared() {
        declared.clear()
    }

    fun init(context: Context) {
        appContext = context.applicationContext
        SpiderProxyServer.init(context.applicationContext)
    }

    /** 与 [SpiderRuntime.apiFor] 对接：js 站点返回可用的 Spider，失败返回 SpiderNull。 */
    fun getSpider(source: SpiderSource): Spider {
        val key = md5Hex("${source.api.trim()}|${source.ext}")
        val cached = spiders[key]
        if (cached != null) {
            if (cached is SpiderJs) {
                recent = cached
                if (source.siteKey.isNotBlank()) bySiteKey[source.siteKey] = cached
            }
            return cached
        }
        val context = appContext ?: return SpiderNull()
        // JS 站点可能通过 getProxyUrl() 拼本地代理地址：进入站点前启动端点并登记端口。
        SpiderProxyServer.ensureStarted()
        val spider = SpiderJs(source, context)
        return synchronized(key.intern()) {
            spiders[key] ?: run {
                if (spider.ensureLoaded()) {
                    // 对齐 jar loader：站点创建后立即注入 ext（drpy2 的 init 会下载并解析站点规则）。
                    runCatching { spider.init(context, source.ext) }
                    spiders.put(key, spider) ?: spider
                    if (source.siteKey.isNotBlank()) bySiteKey[source.siteKey] = spider
                    recent = spider
                    spider
                } else {
                    // 加载失败不缓存：网络恢复/脚本修正后允许重试。
                    SpiderNull()
                }
            }
        }
    }

    /** /proxy?do=js（或 siteKey 指向 JS 站点）：委派给对应 JS 站点的脚本 proxy(params)。 */
    fun proxy(params: Map<String, String>): Array<Any?>? {
        val siteKey = params["siteKey"].orEmpty()
        val target = when {
            siteKey.isNotBlank() ->
                bySiteKey[siteKey]
                    // 声明过但未进入过的站点：惰性创建（脚本下载+初始化较重，仅一次）。
                    ?: declared[siteKey]?.let { getSpider(it) as? SpiderJs }
            else -> recent ?: bySiteKey.values.firstOrNull()
        }
        return target?.proxy(params)
    }

    fun remove(api: String, ext: String) {
        val key = md5Hex("${api.trim()}|$ext")
        val removed = spiders.remove(key)
        if (removed is SpiderJs) {
            if (recent === removed) recent = null
            bySiteKey.entries.removeAll { it.value === removed }
            removed.destroy()
        }
    }

    fun clear() {
        spiders.values.forEach { it.destroy() }
        spiders.clear()
        bySiteKey.clear()
        declared.clear()
        recent = null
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
        val baseUrl = source.api.trim()
        val script = downloadScript(baseUrl) ?: return false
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
                // 支持简单 ESM 静态 import/export（如 drpy2 的 `import {...} from "./lib.js"`）：
                // 递归拉取依赖并把 export 改写为全局赋值，再与主脚本合并成同一作用域一次执行。
                val composed = composeModule(baseUrl, script, mutableSetOf(baseUrl), 0)
                context.evaluateString(newScope, composed, "spider-js", 1, null)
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

    /**
     * 递归拼装 ESM 模块：静态 import 先拉取并展开依赖（同一作用域执行，export 改写为全局赋值），
     * 同名符号直接可见，`a as b` 补绑定赋值。仅支持生态常见静态 import/export；动态 import 忽略。
     */
    private fun composeModule(
        baseUrl: String,
        rawScript: String,
        includedModules: MutableSet<String>,
        depth: Int,
    ): String {
        if (depth > MAX_MODULE_DEPTH) throw IllegalStateException("js 模块导入层级超过 $MAX_MODULE_DEPTH")
        val dependencies = StringBuilder()
        val bindings = StringBuilder()
        var text = rawScript

        fun includeDependency(spec: String): Boolean {
            val moduleUrl = resolveModuleUrl(baseUrl, spec)
            if (!includedModules.add(moduleUrl)) return true
            val moduleSource = downloadScript(moduleUrl)
                ?: throw IllegalStateException("js 模块下载失败：${spec.take(120)}")
            dependencies.append(
                composeModule(moduleUrl, moduleSource, includedModules, depth + 1),
            ).append('\n')
            return true
        }

        // import { a, b as c } from "./x.js"
        text = NAMED_IMPORT_REGEX.replace(text) { match ->
            val spec = match.groupValues[2]
            includeDependency(spec)
            match.groupValues[1].split(',').forEach { rawBinding ->
                val part = rawBinding.trim()
                if (part.isEmpty()) return@forEach
                val pieces = part.split(AS_KEYWORD_REGEX).map { it.trim() }
                val original = pieces.getOrNull(0).orEmpty()
                val alias = pieces.getOrNull(1) ?: original
                if (original.isNotEmpty() && alias.isNotEmpty() && original != alias) {
                    bindings.append("var $alias=$original;")
                }
            }
            ""
        }
        // import x from "./x.js"（默认导出暂不绑定具体符号，仅保证依赖先执行）
        text = DEFAULT_IMPORT_REGEX.replace(text) { match ->
            includeDependency(match.groupValues[2])
            ""
        }
        // import "./x.js"
        text = SIDE_IMPORT_REGEX.replace(text) { match ->
            includeDependency(match.groupValues[1])
            ""
        }
        text = transpileRhinoCompat(transformModuleExports(text))
        return dependencies.toString() + bindings.toString() + text
    }

    /**
     * Rhino 1.7.15（ES6 子集）兼容降级：实测 drpy-core-lite + drpy2.min.js 仅缺以下语法支持。
     * - const/let 改为 var（Rhino 对块级作用域/重复 const 报 redeclaration）；
     * - 对象方法简写 `foo(a) {` → `foo: function(a) {`；
     * - 命名函数默认参数 `function f(a, b = 1) {` → 函数体首部注入 undefined 判断；
     * - 对象/数组解构赋值 → 临时变量 + 逐项赋值；
     * - `for (let x of arr)` / `for (const x in obj)` → 下标循环/var。
     */
    private fun transpileRhinoCompat(input: String): String {
        // 先把字符串/模板字面量换成占位符：正则降级只作用于代码文本，
        // 防止字符串里出现 `const `/`for (`/`{` 时被误改写。
        val (guarded, literals) = protectStringLiterals(input)
        var text = CONST_LET_REGEX.replace(guarded, "var")
        text = SHORTHAND_METHOD_REGEX.replace(text) { match ->
            val name = match.groupValues[2]
            if (name in RESERVED_METHOD_NAMES) {
                match.value
            } else {
                "${match.groupValues[1]}$name: function(${match.groupValues[3]}) {\n"
            }
        }
        var tmpCounter = 0
        var ofCounter = 0
        text = FUNC_HEAD_REGEX.replace(text) { match ->
            val params = splitTopLevel(match.groupValues[2], ',')
            val names = ArrayList<String>()
            val inject = StringBuilder()
            for (raw in params) {
                val part = raw.trim()
                if (part.isEmpty()) continue
                val (left, right) = splitAssignment(part)
                val name = left.trim()
                names.add(name)
                if (right != null) {
                    inject.append("if($name===undefined)$name=${right.trim()};")
                }
            }
            if (inject.isEmpty()) {
                match.value
            } else {
                "function ${match.groupValues[1]}(${names.joinToString(",")}){$inject"
            }
        }
        // 对象解构：const/let/var { a, b = 1 } = obj;
        text = OBJECT_DESTRUCTURE_REGEX.replace(text) { match ->
            val kind = match.groupValues[1]
            val body = match.groupValues[2]
            val init = match.groupValues[3].trim()
            val tmp = "__tvbox_d${++tmpCounter}"
            val out = StringBuilder()
            out.append(kind).append(' ').append(tmp).append('=').append(init).append(';')
            for (raw in splitTopLevel(body, ',')) {
                val part = raw.trim()
                if (part.isEmpty()) continue
                val (left, right) = splitAssignment(part)
                val name = left.trim()
                if (name.isEmpty()) continue
                val access = "$tmp.$name"
                val expr = if (right != null) "($access!==undefined?$access:${right.trim()})" else access
                out.append(kind).append(' ').append(name).append('=').append(expr).append(';')
            }
            out.toString()
        }
        // 数组解构：let [a, b] = arr;
        text = ARRAY_DESTRUCTURE_REGEX.replace(text) { match ->
            val kind = match.groupValues[1]
            val body = match.groupValues[2]
            val init = match.groupValues[3].trim()
            val tmp = "__tvbox_a${++tmpCounter}"
            val out = StringBuilder()
            out.append(kind).append(' ').append(tmp).append('=').append(init).append(';')
            body.split(',').forEachIndexed { index, raw ->
                val name = raw.trim()
                if (name.isNotEmpty()) {
                    out.append(kind).append(' ').append(name).append('=').append(tmp).append('[')
                        .append(index).append("];")
                }
            }
            out.toString()
        }
        // for (let x of expr) { -> for (var i=0, a=expr; i<a.length; i++) { var x=a[i];
        text = transformForOf(text) { ++ofCounter }
        text = FOR_IN_HEAD_REGEX.replace(text, "for (var ")
        return restoreStringLiterals(text, literals)
    }

    /** 把 `'…'` / `"…"` / `` `…` `` 字面量替换为 `\u0001<idx>\u0001` 占位符（含转义符处理）。 */
    private fun protectStringLiterals(input: String): Pair<String, MutableList<String>> {
        val literals = ArrayList<String>()
        val out = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (c == '"' || c == '\'' || c == '`') {
                val start = i
                i++
                while (i < input.length) {
                    val d = input[i]
                    if (d == '\\') {
                        i += 2
                        continue
                    }
                    if (d == c) {
                        i++
                        break
                    }
                    i++
                }
                literals.add(input.substring(start, i.coerceAtMost(input.length)))
                out.append('\u0001').append(literals.size - 1).append('\u0001')
                continue
            }
            out.append(c)
            i++
        }
        return out.toString() to literals
    }

    /** 还原 [protectStringLiterals] 的占位符；越界占位符原样保留（不应出现）。 */
    private fun restoreStringLiterals(text: String, literals: List<String>): String {
        if (literals.isEmpty()) return text
        return LITERAL_PLACEHOLDER_REGEX.replace(text) { match ->
            literals.getOrNull(match.groupValues[1].toIntOrNull() ?: -1) ?: match.value
        }
    }

    private fun transformForOf(text: String, nextId: () -> Int): String {
        val out = StringBuilder()
        var idx = 0
        while (true) {
            val pos = findNextForKeyword(text, idx)
            if (pos < 0) {
                out.append(text, idx, text.length)
                break
            }
            var open = pos + 3
            while (open < text.length && text[open].isWhitespace()) open++
            if (open >= text.length || text[open] != '(') {
                out.append(text, idx, pos + 3)
                idx = pos + 3
                continue
            }
            val close = findMatchingParen(text, open)
            if (close < 0) {
                out.append(text, idx, text.length)
                break
            }
            val head = text.substring(open + 1, close)
            val match = FOR_OF_HEAD_REGEX.matchEntire(head)
            if (match == null) {
                out.append(text, idx, close + 1)
                idx = close + 1
                continue
            }
            val variable = match.groupValues[1]
            val expression = match.groupValues[2].trim()
            out.append(text, idx, pos)
            val id = nextId()
            val indexVar = "__of_i$id"
            val arrayVar = "__of_a$id"
            out.append("for (var ").append(indexVar).append("=0,").append(arrayVar).append('=')
                .append(expression).append(';').append(indexVar).append('<').append(arrayVar)
                .append(".length;").append(indexVar).append("++){var ").append(variable).append('=')
                .append(arrayVar).append('[').append(indexVar).append("];")
            idx = close + 1
            while (idx < text.length && text[idx].isWhitespace()) idx++
            if (idx < text.length && text[idx] == '{') {
                idx++
            } else {
                val end = findStatementEnd(text, idx)
                out.append(text, idx, end)
                out.append('}')
                idx = end
            }
        }
        return out.toString()
    }

    private fun isIdentChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_' || c == '$'

    private fun skipQuoted(text: String, start: Int): Int {
        val quote = text[start]
        var i = start + 1
        while (i < text.length) {
            val c = text[i]
            if (c == '\\') {
                i += 2
                continue
            }
            if (c == quote) return i + 1
            i++
        }
        return text.length
    }

    private fun findNextForKeyword(text: String, from: Int): Int {
        var i = from
        while (i < text.length) {
            val c = text[i]
            if (c == '"' || c == '\'' || c == '`') {
                i = skipQuoted(text, i)
                continue
            }
            if (c == '/' && i + 1 < text.length) {
                if (text[i + 1] == '/') {
                    val end = text.indexOf('\n', i + 2)
                    i = if (end < 0) text.length else end + 1
                    continue
                }
                if (text[i + 1] == '*') {
                    val end = text.indexOf("*/", i + 2)
                    i = if (end < 0) text.length else end + 2
                    continue
                }
            }
            if (text.startsWith("for", i) &&
                (i == 0 || !isIdentChar(text[i - 1])) &&
                (i + 3 >= text.length || !isIdentChar(text[i + 3]))
            ) {
                return i
            }
            i++
        }
        return -1
    }

    private fun findMatchingParen(text: String, open: Int): Int {
        var depth = 0
        var i = open
        while (i < text.length) {
            val c = text[i]
            if (c == '"' || c == '\'' || c == '`') {
                i = skipQuoted(text, i)
                continue
            }
            if (c == '/' && i + 1 < text.length) {
                if (text[i + 1] == '/') {
                    val end = text.indexOf('\n', i + 2)
                    i = if (end < 0) text.length else end + 1
                    continue
                }
                if (text[i + 1] == '*') {
                    val end = text.indexOf("*/", i + 2)
                    i = if (end < 0) text.length else end + 2
                    continue
                }
            }
            if (c == '(') depth++
            if (c == ')') {
                depth--
                if (depth == 0) return i
            }
            i++
        }
        return -1
    }

    private fun skipWs(text: String, from: Int): Int {
        var i = from
        while (i < text.length && text[i].isWhitespace()) i++
        return i
    }

    private fun findStatementEnd(text: String, start: Int): Int {
        var i = skipWs(text, start)
        if (i >= text.length) return i
        if (text[i] == '{') {
            var depth = 0
            while (i < text.length) {
                val c = text[i]
                if (c == '"' || c == '\'' || c == '`') {
                    i = skipQuoted(text, i)
                    continue
                }
                if (c == '{') depth++
                if (c == '}') {
                    depth--
                    if (depth == 0) return i + 1
                }
                i++
            }
            return text.length
        }
        val keyword = listOf("if", "for", "while", "with").firstOrNull { kw ->
            text.startsWith(kw, i) && (i + kw.length >= text.length || !isIdentChar(text[i + kw.length]))
        }
        if (keyword != null) {
            val open = skipWs(text, i + keyword.length)
            if (open < text.length && text[open] == '(') {
                val close = findMatchingParen(text, open)
                if (close >= 0) {
                    val bodyEnd = findStatementEnd(text, close + 1)
                    if (keyword == "if") {
                        val elsePos = skipWs(text, bodyEnd)
                        if (text.startsWith("else", elsePos) &&
                            (elsePos + 4 >= text.length || !isIdentChar(text[elsePos + 4]))
                        ) {
                            return findStatementEnd(text, elsePos + 4)
                        }
                    }
                    return bodyEnd
                }
            }
        }
        var depth = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '"' || c == '\'' || c == '`') {
                i = skipQuoted(text, i)
                continue
            }
            if (c == '/' && i + 1 < text.length) {
                if (text[i + 1] == '/') {
                    val end = text.indexOf('\n', i + 2)
                    i = if (end < 0) text.length else end + 1
                    continue
                }
                if (text[i + 1] == '*') {
                    val end = text.indexOf("*/", i + 2)
                    i = if (end < 0) text.length else end + 2
                    continue
                }
            }
            when (c) {
                '(', '[', '{' -> depth++
                ')', ']', '}' -> {
                    if (depth == 0) return i
                    depth--
                }
                ';' -> if (depth == 0) return i + 1
            }
            i++
        }
        return text.length
    }

    private fun splitTopLevel(source: String, separator: Char): List<String> {
        val result = ArrayList<String>()
        val current = StringBuilder()
        var depth = 0
        var inString = false
        var quote = '\u0000'
        var i = 0
        while (i < source.length) {
            val c = source[i]
            if (inString) {
                current.append(c)
                if (c == '\\' && i + 1 < source.length) {
                    current.append(source[++i])
                    i++
                    continue
                }
                if (c == quote) inString = false
                i++
                continue
            }
            if (c == '"' || c == '\'' || c == '`') {
                inString = true
                quote = c
                current.append(c)
            } else {
                if (c == '(' || c == '[' || c == '{') depth++
                else if (c == ')' || c == ']' || c == '}') depth--
                if (c == separator && depth == 0) {
                    result.add(current.toString())
                    current.setLength(0)
                } else {
                    current.append(c)
                }
            }
            i++
        }
        result.add(current.toString())
        return result
    }

    /** 在顶层等号处切分 `name = default`；无等号时 right 为 null。 */
    private fun splitAssignment(source: String): Pair<String, String?> {
        var depth = 0
        var inString = false
        var quote = '\u0000'
        var i = 0
        while (i < source.length) {
            val c = source[i]
            if (inString) {
                if (c == '\\') {
                    i += 2
                    continue
                }
                if (c == quote) inString = false
                i++
                continue
            }
            if (c == '"' || c == '\'' || c == '`') {
                inString = true
                quote = c
            } else if (c == '(' || c == '[' || c == '{') {
                depth++
            } else if (c == ')' || c == ']' || c == '}') {
                depth--
            } else if (c == '=' && depth == 0) {
                return source.substring(0, i) to source.substring(i + 1)
            }
            i++
        }
        return source to null
    }

    /** 把 ESM `export { a as b }` / `export default` / 行首 `export` 改写为普通脚本可执行的赋值。 */
    private fun transformModuleExports(input: String): String {
        var text = EXPORT_LIST_REGEX.replace(input) { match ->
            match.groupValues[1].split(',').mapNotNull { rawPart ->
                val part = rawPart.trim()
                if (part.isEmpty()) return@mapNotNull null
                val pieces = part.split(AS_KEYWORD_REGEX).map { it.trim() }
                val original = pieces.getOrNull(0).orEmpty()
                val exported = pieces.getOrNull(1) ?: original
                if (original.isEmpty() || exported.isEmpty() || exported == "default") return@mapNotNull null
                if (exported.startsWith("\"") || exported.startsWith("'")) return@mapNotNull null
                "$exported=$original;"
            }.joinToString("")
        }
        text = EXPORT_DEFAULT_REGEX.replace(text, "var __esModuleDefault=")
        text = EXPORT_LINE_REGEX.replace(text, "$1")
        return text
    }

    private fun resolveModuleUrl(baseUrl: String, spec: String): String {
        val trimmed = spec.trim()
        if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) return trimmed
        return runCatching {
            if (trimmed.startsWith("//")) {
                val scheme = java.net.URI(baseUrl).scheme ?: "https"
                "$scheme:$trimmed"
            } else {
                java.net.URI(baseUrl).resolve(trimmed).toString()
            }
        }.getOrDefault(trimmed)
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

    /**
     * JS 站点本地代理（/proxy?do=js）：调用脚本全局函数 `proxy(params)`，
     * 返回 `[status, contentType, body]`（drpy2 的 proxyParse 契约）。
     */
    override fun proxy(params: Map<String, String>): Array<Any?>? {
        val currentScope = scope ?: run {
            if (!ensureLoaded()) return null
            scope
        } ?: return null
        return synchronized(currentScope) {
            val context = try {
                RhinoContext.enter()
            } catch (t: Throwable) {
                return@synchronized null
            }
            try {
                val fn = ScriptableObject.getProperty(currentScope, "proxy")
                if (fn !is Function) return@synchronized null
                val jsParams = context.newObject(currentScope)
                params.forEach { (key, value) -> jsParams.put(key, jsParams, value) }
                val result = fn.call(context, currentScope, currentScope, arrayOf(jsParams))
                convertProxyResult(context, currentScope, result)
            } catch (t: Throwable) {
                TLog.w(JsSpiderRuntime.TAG) { "js ${source.siteKey}.proxy 失败: ${t.message}" }
                null
            } finally {
                RhinoContext.exit()
            }
        }
    }

    /** 把 JS `proxy` 返回值转成宿主代理契约 Object[]{status, contentType, body}。 */
    private fun convertProxyResult(
        context: org.mozilla.javascript.Context,
        currentScope: Scriptable,
        rawResult: Any?,
    ): Array<Any?>? {
        val unwrapped = if (rawResult is Wrapper) rawResult.unwrap() else rawResult
        val values: List<Any?> = when (unwrapped) {
            null -> return null
            is org.mozilla.javascript.NativeArray -> {
                val length = org.mozilla.javascript.Context.toNumber(
                    ScriptableObject.getProperty(unwrapped, "length"),
                ).toInt()
                (0 until length).map { unwrapped.get(it, unwrapped) }
            }
            is Array<*> -> unwrapped.toList()
            is CharSequence -> {
                // 兼容脚本返回 JSON 字符串数组形态。
                val text = unwrapped.toString().trim()
                val array = runCatching {
                    WebTvConfig.json.parseToJsonElement(text) as? kotlinx.serialization.json.JsonArray
                }.getOrNull() ?: return null
                array.map { element ->
                    (element as? kotlinx.serialization.json.JsonPrimitive)?.content ?: element.toString()
                }
            }
            else -> return null
        }
        if (values.size < 3) return null
        val status = when (val raw = unwrapJsValue(values[0])) {
            is Number -> raw.toInt()
            else -> raw?.toString()?.trim()?.toIntOrNull() ?: 200
        }
        val contentType = unwrapJsValue(values[1])?.toString()?.takeIf { it.isNotBlank() } ?: "text/plain"
        val bodyRaw = unwrapJsValue(values[2])
        val body: Any? = when (bodyRaw) {
            null -> ""
            is CharSequence -> bodyRaw.toString()
            is Number, is Boolean -> bodyRaw.toString()
            is Scriptable -> NativeJSON.stringify(context, currentScope, bodyRaw, null, null)?.toString().orEmpty()
            else -> bodyRaw.toString()
        }
        return arrayOf<Any?>(status, contentType, body)
    }

    private fun unwrapJsValue(value: Any?): Any? = if (value is Wrapper) value.unwrap() else value

    override fun destroy() {
        scope = null
        JsSpiderRuntime.remove(source.api, source.ext)
    }

    private companion object {
        const val MAX_MODULE_DEPTH = 5
        val NAMED_IMPORT_REGEX = Regex("""import\s+(?:[A-Za-z_$][\w$]*\s*,\s*)?\{([^}]*)\}\s*from\s*["']([^"']+)["']\s*;?""")
        val DEFAULT_IMPORT_REGEX = Regex("""import\s+([A-Za-z_$][\w$]*)\s+from\s+["']([^"']+)["']\s*;?""")
        val SIDE_IMPORT_REGEX = Regex("""import\s+["']([^"']+)["']\s*;?""")
        val EXPORT_LIST_REGEX = Regex("""export\s*\{([^}]*)\}\s*;?""")
        val EXPORT_DEFAULT_REGEX = Regex("""\bexport\s+default\s+""")
        val EXPORT_LINE_REGEX = Regex("""(?m)^(\s*)export\s+""")
        val AS_KEYWORD_REGEX = Regex("""\s+as\s+""")
        val CONST_LET_REGEX = Regex("""\b(?:const|let)\b""")
        // 字符串字面量占位符：\u0001<序号>\u0001（脚本正文不会出现 \u0001）。
        val LITERAL_PLACEHOLDER_REGEX = Regex("\u0001(\\d+)\u0001")
        val SHORTHAND_METHOD_REGEX = Regex("""(?m)^(\s*)([A-Za-z_$][\w$]*)\s*\(([^)]*)\)\s*\{\s*\n""")
        val RESERVED_METHOD_NAMES = setOf(
            "if", "for", "while", "switch", "catch", "with", "function",
            "return", "else", "do", "try", "finally", "eval",
        )
        val FUNC_HEAD_REGEX = Regex("""function\s+([A-Za-z_$][\w$]*)\s*\(([^)]*)\)\s*\{""")
        val OBJECT_DESTRUCTURE_REGEX = Regex("""\b(const|let|var)\s*\{([^{};]+)\}\s*=\s*([^;\n]+);""")
        val ARRAY_DESTRUCTURE_REGEX = Regex("""\b(const|let|var)\s*\[([^\[\];]+)\]\s*=\s*([^;\n]+);""")
        val FOR_OF_HEAD_REGEX = Regex("""^\s*(?:const|let|var)\s+([A-Za-z_$][\w$]*)\s+of\s+([\s\S]+)""")
        val FOR_IN_HEAD_REGEX = Regex("""for\s*\(\s*(?:const|let)\s+""")
    }
}

/** 站点级请求头（source.header JSON）作为 req 的默认头；`ua` 别名归一成 `User-Agent`。 */
internal fun parseSpiderSiteHeader(headerJson: String): Map<String, String> {
    if (headerJson.isBlank()) return emptyMap()
    return runCatching {
        val obj = JSONObject(headerJson)
        val map = LinkedHashMap<String, String>()
        obj.keys().forEach { key ->
            val value = obj.opt(key)?.toString()?.trim().orEmpty()
            val k = key.trim()
            if (k.isEmpty() || value.isEmpty()) return@forEach
            val normalized = if (k.equals("ua", ignoreCase = true)) "User-Agent" else k
            if (map.keys.none { it.equals(normalized, ignoreCase = true) }) map[normalized] = value
        }
        map
    }.getOrDefault(emptyMap())
}

/**
 * JS 沙箱类访问边界：**白名单**策略。
 *
 * 脚本（第三方来源，可能不可信）只能访问下方 [allow] 明确列出的无害基础 Java 类，
 * 其余一律拒绝——包括网络、文件、进程、反射、类加载、Android 系统组件、加密/安全库等。
 * 这样脚本无法绕过宿主注入的 req/pdfh 等助手直接访问本机能力或外泄数据。
 *
 * 网络/解析等一切外部能力统一经宿主注入的 [JsEnv] 助手提供，脚本自身不需要碰 java.*。
 * 白名单仅放行纯 JS 生态（MacCMS/drpy2）可能直接引用的字符串/数值/集合/日期/正则类。
 * 时间戳统一用 JS 内建 `Date.now()`，因此不放行 `java.lang.System`（其 exit/getenv 危险）。
 */
private object JsClassShutter : ClassShutter {
    override fun visibleToScripts(fullClassName: String): Boolean = jsClassGateVisible(fullClassName)
}

/**
 * JS 沙箱类访问门禁：白名单 + 黑名单兜底（顶层函数便于单元测试锁定判定行为）。
 * 见 [JsClassShutter]。危险面（网络/文件/进程/反射/类加载/系统/Android）即使未来放宽白名单也必拦。
 */
internal fun jsClassGateVisible(className: String): Boolean {

    /** 白名单：脚本可直接访问的无害基础 Java 类（精确类或其子包/子类）。 */
    val allow = listOf(
        "java.lang.Object",
        "java.lang.String",
        "java.lang.CharSequence",
        "java.lang.Number",
        "java.lang.Boolean",
        "java.lang.Byte",
        "java.lang.Short",
        "java.lang.Integer",
        "java.lang.Long",
        "java.lang.Float",
        "java.lang.Double",
        "java.lang.Character",
        "java.lang.Math",
        "java.lang.StringBuilder",
        "java.lang.StringBuffer",
        "java.util.Date",
        "java.util.Calendar",
        "java.util.Collection",
        "java.util.List",
        "java.util.ArrayList",
        "java.util.LinkedList",
        "java.util.Set",
        "java.util.HashSet",
        "java.util.LinkedHashSet",
        "java.util.Map",
        "java.util.HashMap",
        "java.util.LinkedHashMap",
        "java.util.Iterator",
        "java.util.regex.Pattern",
        "java.util.regex.Matcher",
    )

    /** 高风险类前缀：即使未来往 [allow] 放宽也一律阻断（网络/文件/进程/反射/类加载/系统/Android）。 */
    val deny = listOf(
        "java.lang.Runtime",
        "java.lang.Process",
        "java.lang.ProcessBuilder",
        "java.lang.System",
        "java.lang.Class",
        "java.lang.ClassLoader",
        "java.lang.reflect.",
        "java.lang.Thread",
        "java.lang.ThreadGroup",
        "java.net.",
        "java.io.",
        "java.nio.",
        "java.util.concurrent.",
        "java.util.jar.",
        "java.util.zip.",
        "java.util.UUID",
        "javax.",
        "java.security.",
        "java.rmi.",
        "java.sql.",
        "java.beans.",
        "dalvik.",
        "android.",
        "kotlin.",
        "sun.",
        "com.",
        "org.",
        "groovy.",
        "scala.",
    )

    // 内部类按外层类判断，避免误放行/误拦截内部类。
    val base = className.substringBefore('$')
    if (deny.any { base == it || base.startsWith(it) }) return false
    return allow.any { base == it || base.startsWith("$it.") }
}

/** req 助手的返回：属性 + json() 方法（Rhino 按 bean 规则直接访问）。 */
class JsResp internal constructor(
    val content: String,
    val code: Int,
    val headers: Map<String, String>,
    val cookies: String,
) {
    val ok: Boolean get() = code in 200..299
    val status: Int get() = code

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
    private val localPrefs = appContext.getSharedPreferences("tvbox_js_local_prefs", Context.MODE_PRIVATE)
    private val keyPrefix = "${source.siteKey.take(64)}:"

    // ── 网络助手 ──────────────────────────────────────────────────────────

    fun req(url: String, options: Any? = null): JsResp {
        val opts = jsMapAny(options)
        val headers = LinkedHashMap<String, String>()
        defaultHeaders.forEach { (k, v) -> headers[k] = v }
        jsMap(opts["headers"]).forEach { (k, v) -> headers[k] = v }
        val method = opts["method"]?.toString()?.uppercase()?.takeIf { it == "POST" } ?: "GET"
        val builder = okhttp3.Request.Builder().url(url.trim())
        headers.forEach { (k, v) -> builder.header(k, v) }
        if (method == "POST") {
            val rawBody = opts["body"] ?: opts["data"]
            val body = when (rawBody) {
                null -> ""
                is Map<*, *> -> rawBody.entries.joinToString("&") { (k, v) -> "${k}=${v ?: ""}" }
                else -> jsValueText(rawBody)
            }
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

    /** drpy2 的 request(url, opts) 直接返回响应文本（区别于 req 返回响应对象）。 */
    fun request(url: String, options: Any? = null): String =
        runCatching { req(url, options).content }.getOrDefault("")

    fun get(url: String, headers: Any? = null): JsResp =
        req(url, mapOf("headers" to headers))

    fun post(url: String, body: String, headers: Any? = null): JsResp =
        req(url, mapOf("method" to "POST", "body" to body, "headers" to headers))

    // ── 规则 KV（drpy2 的 local.get/set/delete 命名空间助手）────────────────

    private fun localKey(namespace: String?, key: String?): String =
        "${namespace.orEmpty()}::${key.orEmpty()}"

    fun localGet(namespace: String?, key: String?): String? {
        val prefKey = localKey(namespace, key)
        return if (localPrefs.contains(prefKey)) localPrefs.getString(prefKey, null) else null
    }

    fun localSet(namespace: String?, key: String?, value: Any?) {
        localPrefs.edit().putString(localKey(namespace, key), value?.toString().orEmpty()).apply()
    }

    fun localDelete(namespace: String?, key: String?) {
        localPrefs.edit().remove(localKey(namespace, key)).apply()
    }

    // ── HTML 规则助手（FongMi 生态口径子集）──────────────────────────────

    fun pdfh(html: String, rule: String): String {
        val parts = rule.split("&&").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return ""
        val last = parts.last()
        val attrName: String? = when {
            last.contains('@') -> last.substringAfterLast('@').trim().ifBlank { null }
            last.isAttributeKeyword() && parts.size > 1 -> last
            else -> null
        }
        val selectorParts: List<String> = when {
            last.isExtractKeyword() -> parts.dropLast(1).ifEmpty { listOf("body") }
            last.contains('@') -> {
                // a@href 形态：@ 前仍是选择器，@ 后是属性名。
                val selector = last.substringBeforeLast('@').trim()
                parts.dropLast(1) + listOf(selector.ifEmpty { "a" })
            }
            attrName != null -> parts.dropLast(1)
            else -> parts
        }
        val element = selectFirst(html, selectorParts) ?: return ""
        if (attrName != null) return element.attr(attrName).ifBlank { element.text() }.trim()
        return when {
            last.equals("Text", true) || last.equals("text", true) -> element.text()
            last.equals("textNodes", true) -> element.wholeText()
            last.equals("Html", true) || last.equals("html", true) -> element.html()
            last.equals("outerHtml", true) -> element.outerHtml()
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

    fun getProxyUrl(encodeUrl: String? = null): String = SpiderProxyServer.jsProxyUrl()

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

    private fun jsMap(value: Any?): Map<String, String> =
        jsMapAny(value).mapValues { (_, v) -> jsValueText(v) }

    private fun jsValueText(value: Any?): String = when (val unwrapped = unwrapJs(value)) {
        null -> ""
        is Map<*, *> -> unwrapped.entries.joinToString("&") { (k, v) -> "${k}=${unwrapJs(v) ?: ""}" }
        is Scriptable -> jsMapAny(unwrapped).entries.joinToString("&") { (k, v) -> "$k=${v ?: ""}" }
        else -> unwrapped.toString()
    }

    private fun unwrapJs(value: Any?): Any? = if (value is Wrapper) value.unwrap() else value

    /** JS 对象/Map → 字符串键 Map；保留嵌套 Map（headers 等），兼容 Rhino NativeObject(Scriptable)。 */
    private fun jsMapAny(value: Any?): Map<String, Any?> {
        val unwrapped = unwrapJs(value)
        return when (unwrapped) {
            null -> emptyMap()
            is Map<*, *> -> unwrapped.entries.associate { (k, v) ->
                k.toString() to unwrapJs(v)
            }
            is Scriptable -> {
                val result = LinkedHashMap<String, Any?>()
                val ids = unwrapped.ids
                if (ids != null) {
                    for (id in ids) {
                        val key = id.toString()
                        val raw = unwrapped.get(key, unwrapped)
                        if (raw == null || raw == Scriptable.NOT_FOUND) continue
                        result[key] = unwrapJs(raw)
                    }
                }
                result
            }
            else -> emptyMap()
        }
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

    /** drpy2 规则里 `a&&href` / `img&&src` 这类末段是属性名而非选择器。 */
    private fun String.isAttributeKeyword(): Boolean = when (lowercase()) {
        "href", "src", "value", "title", "alt", "data-src", "data-original" -> true
        else -> startsWith("data-") || startsWith("on")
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
var request = function(url, options) { return env.request(url, options); };
var get = function(url, headers) { return env.get(url, headers); };
var post = function(url, body, headers) { return env.post(url, body, headers); };
var fetch = function(url, options) { return env.req(url, options); };
var pdfh = function(html, rule) { return env.pdfh(html, rule); };
var pdfa = function(html, rule) { return env.pdfa(html, rule); };
var pd = function(html, rule, baseUrl) { return env.pd(html, rule, baseUrl); };
var pd2 = function(html, rule, baseUrl) { return env.pd(html, rule, baseUrl); };
var setItem = function(key, value) { return env.setItem(key, value); };
var getItem = function(key, defaultValue) {
    var v = env.getItem(key);
    return (v === null || v === undefined || v === "") ? (defaultValue === undefined ? "" : defaultValue) : v;
};
var clearItem = function(key) { return env.clearItem(key); };
var local = {
    get: function(namespace, key) { return env.localGet(namespace, key); },
    set: function(namespace, key, value) { return env.localSet(namespace, key, value); },
    delete: function(namespace, key) { return env.localDelete(namespace, key); }
};
var md5 = function(text) { return env.md5(text); };
var base64Encode = function(text) { return env.base64Encode(text); };
var base64Decode = function(text) { return env.base64Decode(text); };
var aesEncrypt = function(text, key, iv) { return env.aesEncrypt(text, key, iv); };
var aesDecrypt = function(text, key, iv) { return env.aesDecrypt(text, key, iv); };
var joinUrl = function(base, relative) { return env.joinUrl(base, relative); };
var getProxyUrl = function(encodeUrl) { return env.getProxyUrl(encodeUrl); };
var getProxy = function(encodeUrl) { return env.getProxyUrl(encodeUrl); };
var log = function(message) { env.log(message); };
var print = function(message) { env.log(message); };
var getVar = function(key) { return env.getItem(key); };
var setVar = function(key, value) { return env.setItem(key, value); };
function __tvboxFmt(v) {
    try { if (v !== null && typeof v === 'object') return JSON.stringify(v); } catch (e) {}
    return String(v);
}
var console = {
    log: function() { var a = []; for (var i = 0; i < arguments.length; i++) a.push(__tvboxFmt(arguments[i])); env.log(a.join(' ')); },
    info: function() { var a = []; for (var i = 0; i < arguments.length; i++) a.push(__tvboxFmt(arguments[i])); env.log(a.join(' ')); },
    debug: function() { var a = []; for (var i = 0; i < arguments.length; i++) a.push(__tvboxFmt(arguments[i])); env.log(a.join(' ')); },
    warn: function() { var a = []; for (var i = 0; i < arguments.length; i++) a.push(__tvboxFmt(arguments[i])); env.log(a.join(' ')); },
    error: function() { var a = []; for (var i = 0; i < arguments.length; i++) a.push(__tvboxFmt(arguments[i])); env.log(a.join(' ')); }
};
var siteKey = env.source.siteKey;
"""
