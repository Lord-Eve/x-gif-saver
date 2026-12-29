package io.github.lordeve.xgifsaver.core

import java.io.ByteArrayOutputStream
import kotlin.math.abs

/**
 * 写出循环播放的 GIF。和上一帧几乎一样的像素写成透明，体积能小很多。
 *
 * @param tolerance 颜色变化不超过这个值就当作没变；越大文件越小、画面越糙。
 */
class GifWriter(
    private val width: Int,
    private val height: Int,
    private val palette: Palette,
    private val tolerance: Int,
) {
    private val out = ByteArrayOutputStream()
    private val transparent = palette.colors.size
    private val bits = maxOf(2, 32 - Integer.numberOfLeadingZeros(transparent))
    private val shown = IntArray(width * height)
    private val indices = ByteArray(width * height)
    private val lzw = Lzw(bits)

    private var first = true
    private var pending: ByteArray? = null
    private var pendingDelay = 0

    val size: Int get() = out.size() + (pending?.size ?: 0)

    init {
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        out.short(width)
        out.short(height)
        out.write(0xF0 or (bits - 1))
        out.write(0)
        out.write(0)
        for (i in 0 until (1 shl bits)) {
            val c = palette.colors.getOrElse(i) { 0 }
            out.write(c shr 16 and 255)
            out.write(c shr 8 and 255)
            out.write(c and 255)
        }
        out.write(byteArrayOf(0x21, 0xFF.toByte(), 11))
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(3, 1, 0, 0, 0))
    }

    /** delayCs 的单位是百分之一秒。 */
    fun add(pixels: IntArray, delayCs: Int) {
        var x0 = width
        var x1 = -1
        var y0 = height
        var y1 = -1
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val p = pixels[row + x]
                if (!first && close(p, shown[row + x])) {
                    indices[row + x] = transparent.toByte()
                    continue
                }
                shown[row + x] = p
                indices[row + x] = pick(p, x, y).toByte()
                if (x < x0) x0 = x
                if (x > x1) x1 = x
                if (y < y0) y0 = y
                if (y > y1) y1 = y
            }
        }
        if (x1 < 0) {
            // 画面没变：让上一帧多停一会儿就行。
            pendingDelay += delayCs
            return
        }
        flush()
        val image = ByteArrayOutputStream()
        image.write(0x2C)
        image.short(x0)
        image.short(y0)
        image.short(x1 - x0 + 1)
        image.short(y1 - y0 + 1)
        image.write(0)
        lzw.encode(indices, width, x0, y0, x1, y1, image)
        pending = image.toByteArray()
        pendingDelay = delayCs
        first = false
    }

    fun finish(): ByteArray {
        flush()
        out.write(0x3B)
        return out.toByteArray()
    }

    private fun flush() {
        val image = pending ?: return
        out.write(byteArrayOf(0x21, 0xF9.toByte(), 4, 0x05))
        out.short(pendingDelay.coerceIn(2, 65535))
        out.write(transparent)
        out.write(0)
        out.write(image)
        pending = null
    }

    private fun close(a: Int, b: Int) =
        abs((a shr 16 and 255) - (b shr 16 and 255)) <= tolerance &&
            abs((a shr 8 and 255) - (b shr 8 and 255)) <= tolerance &&
            abs((a and 255) - (b and 255)) <= tolerance

    /** 调色板里有足够接近的颜色就直接用，否则用固定花纹抖动，免得渐变出现色带。 */
    private fun pick(p: Int, x: Int, y: Int): Int {
        val r = p shr 16 and 255
        val g = p shr 8 and 255
        val b = p and 255
        val plain = palette.nearest(r, g, b)
        val c = palette.colors[plain]
        val off = maxOf(abs(r - (c shr 16 and 255)), abs(g - (c shr 8 and 255)), abs(b - (c and 255)))
        if (off <= 3) return plain
        val d = (BAYER[(y and 7) * 8 + (x and 7)] - 31) * minOf(off, 12) / 32
        return palette.nearest((r + d).coerceIn(0, 255), (g + d).coerceIn(0, 255), (b + d).coerceIn(0, 255))
    }

    private companion object {
        val BAYER = IntArray(64) { i ->
            val x = i and 7
            val y = i shr 3
            var v = 0
            for (bit in 0..2) {
                val xb = x shr bit and 1
                val yb = y shr bit and 1
                v = v or (((xb xor yb) shl 1 or yb) shl (2 * (2 - bit)))
            }
            v
        }

        fun ByteArrayOutputStream.short(v: Int) {
            write(v and 255)
            write(v shr 8 and 255)
        }
    }
}

/** GIF 用的变长 LZW 压缩。 */
internal class Lzw(private val minBits: Int) {
    private val keys = IntArray(SIZE)
    private val codes = IntArray(SIZE)
    private val block = ByteArray(255)
    private var blockLen = 0
    private var acc = 0
    private var accBits = 0

    fun encode(px: ByteArray, stride: Int, x0: Int, y0: Int, x1: Int, y1: Int, out: ByteArrayOutputStream) {
        val clear = 1 shl minBits
        out.write(minBits)
        blockLen = 0
        acc = 0
        accBits = 0
        var width = minBits + 1
        var next = clear + 2
        keys.fill(-1)
        put(clear, width, out)
        var prefix = -1
        for (y in y0..y1) for (i in y * stride + x0..y * stride + x1) {
            val c = px[i].toInt() and 255
            if (prefix < 0) {
                prefix = c
                continue
            }
            val key = (prefix shl 8) or c
            var h = (key * -1640531527) ushr (32 - SIZE_BITS)
            while (keys[h] != -1 && keys[h] != key) h = (h + 1) and (SIZE - 1)
            if (keys[h] == key) {
                prefix = codes[h]
                continue
            }
            put(prefix, width, out)
            prefix = c
            if (next < 4096) {
                if (next == 1 shl width) width++
                keys[h] = key
                codes[h] = next++
            } else {
                put(clear, width, out)
                keys.fill(-1)
                next = clear + 2
                width = minBits + 1
            }
        }
        put(prefix, width, out)
        // 解码端此时会再登记一个编码，位宽可能因此加一。
        if (next < 4096 && next == 1 shl width) width++
        put(clear + 1, width, out)
        while (accBits > 0) {
            byte(acc and 255, out)
            acc = acc ushr 8
            accBits -= 8
        }
        flushBlock(out)
        out.write(0)
    }

    private fun put(code: Int, width: Int, out: ByteArrayOutputStream) {
        acc = acc or (code shl accBits)
        accBits += width
        while (accBits >= 8) {
            byte(acc and 255, out)
            acc = acc ushr 8
            accBits -= 8
        }
    }

    private fun byte(b: Int, out: ByteArrayOutputStream) {
        block[blockLen++] = b.toByte()
        if (blockLen == 255) flushBlock(out)
    }

    private fun flushBlock(out: ByteArrayOutputStream) {
        if (blockLen == 0) return
        out.write(blockLen)
        out.write(block, 0, blockLen)
        blockLen = 0
    }

    private companion object {
        const val SIZE_BITS = 14
        const val SIZE = 1 shl SIZE_BITS
    }
}
