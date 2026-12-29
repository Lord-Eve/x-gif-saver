package io.github.lordeve.xgifsaver.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 样本取自两个接口的真实返回，只留了用到的部分。 */
class PostMediaTest {
    private fun sample(name: String) = javaClass.getResource("/$name.json")!!.readText()

    @Test
    fun gifHasOneMp4() {
        val clip = PostMedia.fromFx("1", sample("fx_gif")).clips.single()
        assertTrue(clip.isGif)
        assertEquals("https://video.twimg.com/tweet_video/HZgOPv5aUAAS6fw.mp4", clip.bestUrl)
        assertEquals(clip.bestUrl, clip.smallUrl)
    }

    @Test
    fun videoKeepsBestForSavingAndSmallForGif() {
        val post = PostMedia.fromFx("1", sample("fx_video"))
        val clip = post.clips.single()
        assertEquals("someone", post.author)
        assertFalse(clip.isGif)
        assertEquals(20273L, clip.durationMs)
        assertTrue(clip.bestUrl, "/1080x1920/" in clip.bestUrl)
        assertTrue(clip.smallUrl, "/480x852/" in clip.smallUrl)
    }

    @Test
    fun fallsBackToQuotedPost() {
        assertEquals(1, PostMedia.fromFx("1", sample("fx_quote")).clips.size)
    }

    @Test
    fun photosAreSkipped() {
        val clips = PostMedia.fromVx("1", sample("vx_video_and_photo")).clips
        assertEquals(1, clips.size)
        assertEquals(20273L, clips[0].durationMs)
    }

    @Test
    fun postWithoutMedia() {
        assertTrue(PostMedia.fromFx("1", """{"tweet":{"author":{"screen_name":"a"}}}""").clips.isEmpty())
        assertTrue(PostMedia.fromVx("1", """{"user_screen_name":"a","media_extended":[]}""").clips.isEmpty())
    }
}
