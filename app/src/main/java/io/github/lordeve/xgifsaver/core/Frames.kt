package io.github.lordeve.xgifsaver.core

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 一串解码好的画面，像素为 0xRRGGBB。 */
interface FrameSource {
    val width: Int
    val height: Int

    /** 每帧开始显示的时间（毫秒），从 0 开始递增。 */
    val timesMs: List<Double>
    val durationMs: Double
    fun read(index: Int, into: IntArray)
}

/** 把画面放在缓存文件里，避免长动图占满内存。 */
class FrameFile(private val file: File, override val width: Int, override val height: Int) : FrameSource, Closeable {
    private val raf = RandomAccessFile(file, "rw").apply { setLength(0) }
    private val bytes = ByteArray(width * height * 3)
    private val times = ArrayList<Double>()
    override val timesMs: List<Double> get() = times
    override var durationMs = 0.0

    fun add(timeMs: Double, pixels: IntArray) {
        var o = 0
        for (i in 0 until width * height) {
            val p = pixels[i]
            bytes[o++] = (p shr 16).toByte()
            bytes[o++] = (p shr 8).toByte()
            bytes[o++] = p.toByte()
        }
        raf.seek(times.size.toLong() * bytes.size)
        raf.write(bytes)
        times += timeMs
    }

    override fun read(index: Int, into: IntArray) {
        raf.seek(index.toLong() * bytes.size)
        raf.readFully(bytes)
        var o = 0
        for (i in 0 until width * height) {
            into[i] = ((bytes[o].toInt() and 255) shl 16) or
                ((bytes[o + 1].toInt() and 255) shl 8) or (bytes[o + 2].toInt() and 255)
            o += 3
        }
    }

    override fun close() {
        raf.close()
        file.delete()
    }
}

/** 按帧率上限挑帧：从时间轴上等距取，保留原来的播放速度。 */
class FramePicker(maxFps: Double) {
    private val stepMs = 1000.0 / maxFps
    private var next = 0.0

    fun take(timeMs: Double): Boolean {
        // 容差取 1 毫秒，免得时间戳的舍入让相邻帧被误丢。
        if (timeMs + 1.0 < next) return false
        next = max(next + stepMs, timeMs + stepMs / 2)
        return true
    }
}

object Scaling {
    /** 等比缩到长边不超过 maxSide，不放大。 */
    fun fit(width: Int, height: Int, maxSide: Int): Pair<Int, Int> {
        val s = min(1.0, maxSide.toDouble() / max(width, height))
        return max(1, (width * s).roundToInt()) to max(1, (height * s).roundToInt())
    }

    /** 区域平均缩小；尺寸相同时直接复制。 */
    fun shrink(src: IntArray, sw: Int, sh: Int, dst: IntArray, dw: Int, dh: Int) {
        if (sw == dw && sh == dh) {
            src.copyInto(dst, 0, 0, sw * sh)
            return
        }
        for (y in 0 until dh) {
            val y0 = y * sh / dh
            val y1 = max(y0 + 1, (y + 1) * sh / dh)
            for (x in 0 until dw) {
                val x0 = x * sw / dw
                val x1 = max(x0 + 1, (x + 1) * sw / dw)
                var r = 0
                var g = 0
                var b = 0
                for (yy in y0 until y1) {
                    var i = yy * sw + x0
                    for (xx in x0 until x1) {
                        val p = src[i++]
                        r += p shr 16 and 255
                        g += p shr 8 and 255
                        b += p and 255
                    }
                }
                val n = (y1 - y0) * (x1 - x0)
                dst[y * dw + x] = ((r + n / 2) / n shl 16) or ((g + n / 2) / n shl 8) or ((b + n / 2) / n)
            }
        }
    }
}
