package io.github.lordeve.xgifsaver

import android.graphics.Rect
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import io.github.lordeve.xgifsaver.core.Cancelled
import io.github.lordeve.xgifsaver.core.FrameFile
import io.github.lordeve.xgifsaver.core.FramePicker
import io.github.lordeve.xgifsaver.core.Scaling
import java.io.File
import kotlin.math.max
import kotlin.math.min

/** 用系统解码器把 MP4 拆成一帧帧缩小后的画面。 */
class ClipDecoder(
    private val input: File,
    private val scratch: File,
    private val maxSide: Int,
    private val maxFps: Double,
    private val limitMs: Double,
    private val progress: (Float) -> Unit,
    private val cancelled: () -> Boolean,
) {
    fun decode(): FrameFile = try {
        decode(software = false)
    } catch (e: Cancelled) {
        throw e
    } catch (e: RuntimeException) {
        // 个别机型的硬件解码器不肯交出画面，换软件解码再试。
        decode(software = true)
    }

    private fun decode(software: Boolean): FrameFile {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var frames: FrameFile? = null
        var done = false
        try {
            extractor.setDataSource(input.path)
            val track = (0 until extractor.trackCount).first {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/")
            }
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val rotation = format.int(MediaFormat.KEY_ROTATION, 0)
            val totalMs = min(limitMs, max(1.0, format.getLong(MediaFormat.KEY_DURATION) / 1000.0))
            val picker = FramePicker(min(maxFps, MAX_FRAMES * 1000.0 / totalMs))

            // 自己处理旋转，免得不同解码器行为不一。
            format.setInteger(MediaFormat.KEY_ROTATION, 0)
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            val decoder = if (software) softwareDecoder(mime) else MediaCodec.createDecoderByType(mime)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var startUs = -1L
            var reader: YuvReader? = null
            var idleSince = System.nanoTime()
            while (true) {
                if (cancelled()) throw Cancelled()
                if (!inputDone) {
                    val slot = decoder.dequeueInputBuffer(5_000)
                    if (slot >= 0) {
                        val n = extractor.readSampleData(decoder.getInputBuffer(slot)!!, 0)
                        if (n < 0) {
                            decoder.queueInputBuffer(slot, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(slot, 0, n, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val slot = decoder.dequeueOutputBuffer(info, 5_000)
                if (slot < 0) {
                    check(System.nanoTime() - idleSince < STALL_NS) { "解码器没有反应" }
                    continue
                }
                idleSince = System.nanoTime()
                val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                var past = false
                if (info.size > 0) {
                    if (startUs < 0) startUs = info.presentationTimeUs
                    val ms = (info.presentationTimeUs - startUs) / 1000.0
                    past = ms >= totalMs && frames != null
                    if (!past && picker.take(ms)) {
                        val image = checkNotNull(decoder.getOutputImage(slot)) { "拿不到画面" }
                        val r = reader ?: YuvReader(image.cropRect, decoder.getOutputFormat(slot), rotation, maxSide)
                            .also { reader = it }
                        val store = frames ?: FrameFile(scratch, r.width, r.height).also { frames = it }
                        store.add(ms, r.read(image))
                        progress((ms / totalMs).toFloat().coerceIn(0f, 1f))
                    }
                }
                decoder.releaseOutputBuffer(slot, false)
                if (end || past) break
            }
            val result = checkNotNull(frames) { "视频里没有画面" }
            result.durationMs = totalMs
            done = true
            return result
        } finally {
            if (!done) frames?.close()
            codec?.release()
            extractor.release()
        }
    }

    private fun softwareDecoder(mime: String): MediaCodec {
        val name = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.firstOrNull {
            !it.isEncoder && it.isSoftwareOnly && mime in it.supportedTypes
        }?.name ?: throw IllegalStateException("没有可用的解码器")
        return MediaCodec.createByCodecName(name)
    }

    private companion object {
        const val MAX_FRAMES = 200
        const val STALL_NS = 10_000_000_000L
    }
}

private fun MediaFormat.int(key: String, default: Int) = if (containsKey(key)) getInteger(key) else default

/** 把解码器给的 YUV 画面缩小并转成 RGB。 */
private class YuvReader(private val crop: Rect, format: MediaFormat, private val rotation: Int, maxSide: Int) {
    private val size = Scaling.fit(crop.width(), crop.height(), maxSide)
    private val w = size.first
    private val h = size.second
    private val turned = rotation == 90 || rotation == 270
    val width = if (turned) h else w
    val height = if (turned) w else h

    private val planes = Array(3) { IntArray(w * h) }
    private val pixels = IntArray(w * h)
    private val rotated = if (rotation == 0) pixels else IntArray(w * h)
    private var raw = ByteArray(0)

    private val fullRange = format.int(MediaFormat.KEY_COLOR_RANGE, 0) == MediaFormat.COLOR_RANGE_FULL
    private val hd = when (format.int(MediaFormat.KEY_COLOR_STANDARD, 0)) {
        MediaFormat.COLOR_STANDARD_BT709 -> true
        MediaFormat.COLOR_STANDARD_BT601_PAL, MediaFormat.COLOR_STANDARD_BT601_NTSC -> false
        else -> min(crop.width(), crop.height()) >= 720
    }

    fun read(image: Image): IntArray {
        average(image.planes[0], 1, planes[0])
        average(image.planes[1], 2, planes[1])
        average(image.planes[2], 2, planes[2])
        // 系数放大 1024 倍，用整数算。
        val yk = if (fullRange) 1024 else 1192
        val ck = if (fullRange) 1.0 else 255.0 / 224
        val rv = ((if (hd) 1.5748 else 1.402) * ck * 1024).toInt()
        val gu = ((if (hd) 0.1873 else 0.3441) * ck * 1024).toInt()
        val gv = ((if (hd) 0.4681 else 0.7141) * ck * 1024).toInt()
        val bu = ((if (hd) 1.8556 else 1.772) * ck * 1024).toInt()
        val black = if (fullRange) 0 else 16
        for (i in pixels.indices) {
            val y = (planes[0][i] - black) * yk + 512
            val u = planes[1][i] - 128
            val v = planes[2][i] - 128
            pixels[i] = (clamp(y + rv * v) shl 16) or (clamp(y - gu * u - gv * v) shl 8) or clamp(y + bu * u)
        }
        if (rotation != 0) rotate()
        return rotated
    }

    private fun clamp(v: Int) = (v shr 10).coerceIn(0, 255)

    /** 目标像素取原图对应方块的平均值；色度平面本来就是一半大小，用 sub 表示。 */
    private fun average(plane: Image.Plane, sub: Int, out: IntArray) {
        val buffer = plane.buffer.duplicate()
        buffer.rewind()
        if (raw.size < buffer.remaining()) raw = ByteArray(buffer.remaining())
        buffer.get(raw, 0, buffer.remaining())
        val left = crop.left / sub
        val top = crop.top / sub
        val sw = (crop.width() + sub - 1) / sub
        val sh = (crop.height() + sub - 1) / sub
        val row = plane.rowStride
        val step = plane.pixelStride
        for (y in 0 until h) {
            val y0 = y * sh / h
            val y1 = max(y0 + 1, (y + 1) * sh / h)
            for (x in 0 until w) {
                val x0 = x * sw / w
                val x1 = max(x0 + 1, (x + 1) * sw / w)
                var sum = 0
                for (yy in y0 until y1) {
                    var i = (top + yy) * row + (left + x0) * step
                    for (xx in x0 until x1) {
                        sum += raw[i].toInt() and 255
                        i += step
                    }
                }
                val n = (y1 - y0) * (x1 - x0)
                out[y * w + x] = (sum + n / 2) / n
            }
        }
    }

    private fun rotate() {
        for (y in 0 until h) for (x in 0 until w) {
            val to = when (rotation) {
                90 -> x * h + (h - 1 - y)
                180 -> (h - 1 - y) * w + (w - 1 - x)
                else -> (w - 1 - x) * h + y
            }
            rotated[to] = pixels[y * w + x]
        }
    }
}
