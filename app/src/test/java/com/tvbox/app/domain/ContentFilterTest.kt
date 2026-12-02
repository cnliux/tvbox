package com.tvbox.app.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentFilterTest {
    @Test
    fun blocksEthicsAndMovieCommentaryWithoutBlockingLetterX() {
        assertTrue(isBlockedContent("伦理片"))
        assertTrue(isBlockedContent("热门电影解说"))
        assertTrue(isBlockedContent(null, "电影解说", "正常片名"))
        assertFalse(isBlockedContent("Example Drama X", "动作片"))
        assertFalse(isBlockedContent("正常电影", null))
    }

    @Test
    fun caseInsensitiveMatching() {
        assertTrue(isBlockedContent("伦理"))
        assertTrue(isBlockedContent("伦理".uppercase()))
        assertTrue(isBlockedContent("电影解说".uppercase()))
    }

    @Test
    fun allNullFieldsAreSafe() {
        assertFalse(isBlockedContent(null, null, null))
    }

    @Test
    fun singleFieldOnly() {
        assertTrue(isBlockedContent("伦理道德讨论"))
        assertFalse(isBlockedContent("政治新闻"))
    }

    @Test
    fun substringMatchWorksButNotFullWordRequirement() {
        // contains 语义："色情伦理"包含"伦理"被拦截；这是保守过滤的预期行为。
        assertTrue(isBlockedContent("色情伦理"))
        // 完全不相关的词不被拦截。
        assertFalse(isBlockedContent("科幻大片"))
    }
}
