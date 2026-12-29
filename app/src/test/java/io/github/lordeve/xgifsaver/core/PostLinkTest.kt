package io.github.lordeve.xgifsaver.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PostLinkTest {
    @Test
    fun findsPostIdInSharedText() {
        val id = "2133037459391004932"
        for (text in listOf(
            "https://x.com/someone/status/$id?s=20&t=abc",
            "看这个 https://twitter.com/someone/status/$id",
            "https://mobile.twitter.com/someone/statuses/$id/photo/1",
            "https://x.com/i/status/$id",
            "https://x.com/i/web/status/$id",
            "HTTPS://X.com/Someone/Status/$id。",
        )) assertEquals(text, id, PostLink.postId(text))
    }

    @Test
    fun ignoresOtherLinks() {
        for (text in listOf("", "你好", "https://x.com/someone", "https://x.com/search?q=/status/1", "status/123")) {
            assertNull(text, PostLink.postId(text))
        }
    }

    @Test
    fun shortLinkIsUpgradedToHttps() {
        assertEquals("https://t.co/AbC123", PostLink.shortLink("看 http://t.co/AbC123 哈哈"))
        assertNull(PostLink.shortLink("https://x.com/a/status/1"))
    }
}
