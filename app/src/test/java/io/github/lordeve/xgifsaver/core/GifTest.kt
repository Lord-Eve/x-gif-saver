package io.github.lordeve.xgifsaver.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class GifTest {
    private class Generated(
        override val width: Int,
        override val height: Int,
        count: Int,
        stepMs: Double,
        val paint: (frame: Int, x: Int, y: Int) -> Int,
    ) : FrameSource {
        override val timesMs = List(count) { it * stepMs }
        override val durationMs = count * stepMs
        override fun read(index: Int, into: IntArray) {
            for (y in 0 until height) for (x in 0 until width) into[y * width + x] = paint(index, x, y)
        }
    }

    private fun write(source: FrameSource, tolerance: Int): TinyGifReader {
        val px = IntArray(source.width * source.height)
        val palette = Palette.Builder().also { b ->
            for (i in source.timesMs.indices) {
                source.read(i, px)
                b.add(px, px.size)
            }
        }.build()
        val writer = GifWriter(source.width, source.height, palette, tolerance)
        for (i in source.timesMs.indices) {
            source.read(i, px)
            writer.add(px, 5)
        }
        return TinyGifReader(writer.finish())
    }

    @Test
    fun flatColorsSurviveExactly() {
        val colors = intArrayOf(0x000000, 0xFFFFFF, 0xFF0000, 0x00FF00, 0x1234AB)
        val source = Generated(37, 23, 6, 50.0) { f, x, y -> colors[(x / 5 + y / 4 + f) % colors.size] }
        val gif = write(source, 0)
        assertTrue(gif.loops)
        assertEquals(6, gif.frames.size)
        val px = IntArray(37 * 23)
        for (i in 0 until 6) {
            source.read(i, px)
            assertArrayEquals("第 $i 帧", px, gif.frames[i].pixels)
        }
    }

    /** 噪点画面会反复写满 4096 项编码表，正好覆盖清表和位宽变化。 */
    @Test
    fun noiseDecodesWithoutCorruption() {
        for (seed in 1..20) {
            val random = Random(seed)
            val w = random.nextInt(1, 200)
            val h = random.nextInt(1, 120)
            val shades = random.nextInt(1, 256)
            val noise = IntArray(w * h * 3) { random.nextInt(shades) * 0x010101 }
            val source = Generated(w, h, 3, 50.0) { f, x, y -> noise[(f * h + y) * w + x] }
            val gif = write(source, 0)
            val px = IntArray(w * h)
            source.read(2, px)
            val shown = gif.frames.last().pixels
            // 调色和抖动合起来最多偏十几级；编码一旦错位，误差会有上百。
            val worst = px.indices.maxOf { abs((px[it] and 255) - (shown[it] and 255)) }
            assertTrue("种子 $seed，误差 $worst", worst <= 16)
        }
    }

    @Test
    fun stillFramesOnlyExtendTheDelay() {
        val gif = write(Generated(20, 20, 8, 50.0) { f, _, _ -> if (f < 5) 0x102030 else 0xF0E0D0 }, 4)
        assertEquals(listOf(25, 15), gif.frames.map { it.delayCs })
    }

    @Test
    fun unchangedPixelsStayWithinTolerance() {
        val source = Generated(64, 48, 20, 50.0) { f, x, y ->
            val v = (128 + 60 * sin((x + y + f) / 15.0)).toInt()
            (v shl 16) or (v shl 8) or v
        }
        val gif = write(source, 6)
        val px = IntArray(64 * 48)
        source.read(19, px)
        val shown = gif.frames.last().pixels
        for (i in px.indices) assertTrue(abs((px[i] and 255) - (shown[i] and 255)) <= 6 + 8)
    }

    @Test
    fun keepsPlaybackSpeed() {
        val times = List(75) { it * 2340.0 / 75 }
        for (fps in listOf(7.0, 12.5, 16.0, 25.0)) {
            val picked = GifMaker.pick(times, fps).map { times[it] }
            val delays = GifMaker.delays(picked, 2340.0)
            assertEquals(234, delays.sum())
            assertTrue("帧率 ${picked.size / 2.34} 应不超过 $fps", picked.size / 2.34 <= fps + 1)
            assertTrue("帧率 ${picked.size / 2.34} 应接近 $fps", picked.size / 2.34 >= fps * 0.85)
        }
    }

    @Test
    fun slowClipsKeepEveryFrame() {
        val times = List(8) { it * 100.0 }
        assertEquals(8, GifMaker.pick(times, 16.0).size)
    }

    @Test
    fun shrinksUntilItFits() {
        val random = Random(7)
        val noise = IntArray(640 * 360) { random.nextInt(0x1000000) }
        val source = Generated(640, 360, 60, 40.0) { f, x, y -> noise[(y * 640 + x + f * 977) % noise.size] }
        for (preset in SizePreset.entries) {
            val gif = GifMaker.make(source, preset)
            assertTrue("$preset ${gif.bytes.size}", gif.bytes.size <= preset.maxBytes)
            val read = TinyGifReader(gif.bytes)
            assertEquals(gif.width, read.width)
            assertEquals(240, read.frames.sumOf { it.delayCs })
        }
    }

    @Test
    fun scalingKeepsShapeAndNeverEnlarges() {
        assertEquals(360 to 163, Scaling.fit(1280, 578, 360))
        assertEquals(320 to 254, Scaling.fit(320, 254, 480))
        assertEquals(1 to 360, Scaling.fit(1, 4000, 360))
    }
}
