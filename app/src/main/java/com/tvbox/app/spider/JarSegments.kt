package com.tvbox.app.spider

/**
 * jar 声明串的段落解析（参考 webtv/FongMi BaseLoader.parseJar 的多段语义）。
 *
 * 生态里 jar 字段支持三种形态：
 * - 裸 URL：`https://x/y.jar`
 * - 带 hash：`https://x/y.jar;md5;abc` 或 `;sha256;abc`
 * - 多段：`https://a.jar;md5;h1;https://b.jar;sha256;h2`
 *   （FongMi 会把多段全部加载，站点类查找时跨 loader 回落——见 JarLoader.loaderFor）
 *
 * URL 本身不含 `;`，hash 也不含 `;`，因此按 `;` 切分后三元一组即可无损解析；
 * 遇到不带 hash 的裸 URL 段则该段 hashType/hash 为空（由加载方决定是否拒绝）。
 */
internal data class JarSegment(val url: String, val hashType: String, val hash: String)

internal object JarSegments {

    private const val TYPE_MD5 = "md5"
    private const val TYPE_SHA256 = "sha256"

    /**
     * @JvmName 显式指定 JVM 名称：internal 函数默认会被 Kotlin 按模块名重整字节码名，
     * Java 侧（JarLoader.java）将无法按 `parse` 调用。
     */
    @JvmName("parse")
    fun parse(raw: String): List<JarSegment> {
        val text = raw.trim()
        if (text.isEmpty()) return emptyList()
        val tokens = text.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        val segments = mutableListOf<JarSegment>()
        var index = 0
        while (index < tokens.size) {
            val url = tokens[index]
            val type = tokens.getOrNull(index + 1)?.lowercase().orEmpty()
            if ((type == TYPE_MD5 || type == TYPE_SHA256) && index + 2 < tokens.size) {
                segments += JarSegment(url = url, hashType = type, hash = tokens[index + 2])
                index += 3
            } else {
                segments += JarSegment(url = url, hashType = "", hash = "")
                index += 1
            }
        }
        return segments
    }
}
