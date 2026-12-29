package io.github.lordeve.xgifsaver.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** 三档大小。数字是文件上限和初始画面长边。 */
enum class SizePreset(val maxBytes: Int, val maxSide: Int, val maxFps: Double, val tolerance: Int) {
    SMALL(1_000_000, 360, 16.0, 9),
    MEDIUM(3_000_000, 480, 20.0, 6),
    LARGE(8_000_000, 720, 25.0, 4),
}

class Gif(val bytes: ByteArray, val width: Int, val height: Int, val frames: Int)

class Cancelled : RuntimeException()

object GifMaker {
    private const val MAX_TRIES = 6
    private const val MIN_SIDE = 160
    private const val MIN_FPS = 7.0

    /** 反复缩小画面、降低帧率，直到文件不超过上限；实在压不下去就给出最小的那次。 */
    fun make(source: FrameSource, preset: SizePreset, progress: (Float) -> Unit = {}, cancelled: () -> Boolean = { false }): Gif {
        var (w, h) = Scaling.fit(source.width, source.height, preset.maxSide)
        var fps = preset.maxFps
        var tolerance = preset.tolerance
        var smallest: Gif? = null
        for (attempt in 1..MAX_TRIES) {
            val picked = pick(source.timesMs, fps)
            val last = attempt == MAX_TRIES
            val limit = if (last) Int.MAX_VALUE else preset.maxBytes
            val (gif, estimate) = encode(source, picked, w, h, tolerance, limit, cancelled) { progress(it) }
            if (gif != null) {
                if (gif.bytes.size <= preset.maxBytes) return gif
                if (smallest == null || gif.bytes.size < smallest.bytes.size) smallest = gif
            }
            if (last) break
            // 超出的部分由画面大小和帧率各担一半。
            val ratio = preset.maxBytes * 0.92 / estimate
            val realFps = min(fps, picked.size * 1000.0 / max(1.0, source.durationMs))
            val newFps = max(min(realFps, MIN_FPS), realFps * ratio.pow(0.5))
            val scale = sqrt(ratio / (newFps / realFps)).coerceIn(0.4, 0.95)
            val floor = min(1.0, MIN_SIDE.toDouble() / max(w, h))
            w = max(1, (w * max(scale, floor)).roundToInt())
            h = max(1, (h * max(scale, floor)).roundToInt())
            fps = newFps
            tolerance = min(tolerance + 1, 14)
        }
        return smallest!!
    }

    fun pick(times: List<Double>, fps: Double): List<Int> {
        val picker = FramePicker(fps)
        return times.indices.filter { picker.take(times[it]) }
    }

    /** 把时间点换算成百分之一秒的停留时长；按累计时间取整，总时长不会跑偏。 */
    fun delays(times: List<Double>, durationMs: Double): List<Int> =
        times.indices.map { i ->
            val end = if (i + 1 < times.size) times[i + 1] else max(durationMs, times[i] + 20)
            max(2, (end / 10).roundToInt() - (times[i] / 10).roundToInt())
        }

    private fun encode(
        source: FrameSource, picked: List<Int>, w: Int, h: Int, tolerance: Int, limit: Int,
        cancelled: () -> Boolean, progress: (Float) -> Unit,
    ): Pair<Gif?, Double> {
        val full = IntArray(source.width * source.height)
        val small = IntArray(w * h)
        fun load(i: Int) {
            if (cancelled()) throw Cancelled()
            source.read(i, full)
            Scaling.shrink(full, source.width, source.height, small, w, h)
        }

        val builder = Palette.Builder()
        val sampleStep = max(1, picked.size / 24)
        for (i in picked.indices step sampleStep) {
            load(picked[i])
            builder.add(small, w * h)
        }
        val writer = GifWriter(w, h, builder.build(), tolerance)
        val delays = delays(picked.map { source.timesMs[it] }, source.durationMs)
        for ((n, i) in picked.withIndex()) {
            load(i)
            writer.add(small, delays[n])
            progress((n + 1f) / picked.size)
            // 明显超标就不必写完，按进度估算总大小。
            if (writer.size > limit * 1.3 && n + 1 < picked.size) {
                return null to writer.size.toDouble() * picked.size / (n + 1)
            }
        }
        val bytes = writer.finish()
        return Gif(bytes, w, h, picked.size) to bytes.size.toDouble()
    }
}
