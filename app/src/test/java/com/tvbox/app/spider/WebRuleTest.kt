package com.tvbox.app.spider

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** config.json rules 段解析与嗅探规则匹配纯逻辑单测（不触碰 Android / WebView）。 */
class WebRuleTest {

    private fun parseObj(raw: String): JsonObject = WebTvConfig.json.parseToJsonElement(raw).jsonObject

    @Test
    fun `规则解析 - 字段提取与空规则丢弃`() {
        val rules = parseWebRules(
            listOf(
                parseObj(
                    """{"name":"bdys","hosts":["bytetos.com","byteimg.com"],"regex":["/tos-cn"],"exclude":[".m3u8"],"script":["c1()"],"click":["c2()"]}""",
                ),
                parseObj("""{"name":"空规则"}"""),
            ),
        )
        assertEquals(1, rules.size)
        val rule = rules.first()
        assertEquals("bdys", rule.name)
        assertEquals(listOf("bytetos.com", "byteimg.com"), rule.hosts)
        assertEquals(listOf("/tos-cn"), rule.regex)
        assertEquals(listOf(".m3u8"), rule.exclude)
        assertEquals(listOf("c1()"), rule.script)
        assertEquals(listOf("c2()"), rule.click)
    }

    @Test
    fun `规则命中 - 主机名与 url 查询参数主机名都参与匹配`() {
        val set = WebRuleSet(
            parseWebRules(
                listOf(
                    parseObj("""{"name":"腾讯嗅探","hosts":["v.qq.com"],"regex":["item_id="]}"""),
                ),
            ),
        )
        assertEquals("腾讯嗅探", set.find("https://v.qq.com/x/page/abc.html")?.name)
        // 解析代理页把真实播放页放在 ?url= 参数里：FongMi 口径同样要命中规则。
        assertEquals("腾讯嗅探", set.find("https://jx.example/?url=https%3A%2F%2Fv.qq.com%2Fx")?.name)
        assertNull(set.find("https://other.example/x"))
        assertNull(set.find("magnet:?xt=urn:btih:abc"))
    }

    @Test
    fun `规则判定 - exclude 优先于 regex，regex 支持包含与正则`() {
        val set = WebRuleSet(
            parseWebRules(
                listOf(
                    parseObj(
                        """{"name":"bdys","hosts":["bytetos.com"],"regex":["/tos-cn","item_id=\\d+"],"exclude":[".m3u8"]}""",
                    ),
                ),
            ),
        )
        assertEquals(RuleVideoDecision.EXCLUDE, set.videoDecision("https://bytetos.com/a.m3u8"))
        assertEquals(RuleVideoDecision.MATCH, set.videoDecision("https://bytetos.com/tos-cn/abc"))
        assertEquals(RuleVideoDecision.MATCH, set.videoDecision("https://bytetos.com/play?item_id=12345"))
        assertEquals(RuleVideoDecision.NONE, set.videoDecision("https://bytetos.com/cover.jpg"))
        assertEquals(RuleVideoDecision.NONE, set.videoDecision("https://other.example/tos-cn/abc"))
    }

    @Test
    fun `规则脚本 - script 是 JS 脚本，click 是选择器`() {
        val set = WebRuleSet(
            parseWebRules(
                listOf(
                    parseObj("""{"name":"夜市","hosts":["yeslivetv.com"],"script":["s1()"],"click":[".play-btn"]}"""),
                ),
            ),
        )
        assertEquals(listOf("s1()"), set.scriptsFor("https://yeslivetv.com/watch/1"))
        assertEquals(listOf(".play-btn"), set.clickSelectorsFor("https://yeslivetv.com/watch/1"))
        assertTrue(set.scriptsFor("https://other.example/").isEmpty())
        assertTrue(set.clickSelectorsFor("https://other.example/").isEmpty())
    }
}
