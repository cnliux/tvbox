package com.tvbox.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 回归：matches 需同时覆盖 CJK 拼音首字母与英文字母片名（PE-1，v1.0.69 审查修复）。 */
class PinyinInitialsMatcherTest {

    @Test
    fun `英文片名按字母本身匹配`() {
        assertTrue(PinyinInitialsMatcher.matches("Frozen", "frozen"))
        // 非首词字符（空格/罗马数字）同样按字母参与序列："frozenii".startsWith("frozen")。
        assertTrue(PinyinInitialsMatcher.matches("Frozen II", "frozen"))
        assertTrue(PinyinInitialsMatcher.matches("IT", "it"))
        assertFalse(PinyinInitialsMatcher.matches("Frozen", "frozo"))
        assertFalse(PinyinInitialsMatcher.matches("Hello World", "helloworldx"))
    }

    @Test
    fun `中文片名按拼音首字母匹配`() {
        // 「宝珠」→ bz，依赖内置 GB2312 首字母表（既有行为回归保护）。
        assertTrue(PinyinInitialsMatcher.matches("宝珠", "bz"))
        assertFalse(PinyinInitialsMatcher.matches("无关片名", "bz"))
    }

    @Test
    fun `非纯字母或长度超界不参与过滤`() {
        // 查询长度必须 2~12 且全部为 a-z。
        assertFalse(PinyinInitialsMatcher.matches("宝珠", "b"))
        assertFalse(PinyinInitialsMatcher.matches("宝珠", "宝珠"))
        assertFalse(PinyinInitialsMatcher.matches("Frozen", "frozen2"))
    }
}
