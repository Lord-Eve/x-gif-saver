package io.github.lordeve.xgifsaver.core

/** 只用于测试的 GIF 解码器，按规范独立实现，用来核对写出的文件。 */
class TinyGifReader(private val data: ByteArray) {
    class Frame(val pixels: IntArray, val delayCs: Int)

    var width = 0
    var height = 0
    var loops = false
    val frames = ArrayList<Frame>()
    private var pos = 0

    init {
        check(String(data, 0, 6, Charsets.US_ASCII) == "GIF89a")
        pos = 6
        width = u16()
        height = u16()
        val flags = u8()
        pos += 2
        val colors = IntArray(2 shl (flags and 7)) { (u8() shl 16) or (u8() shl 8) or u8() }
        val canvas = IntArray(width * height) { -1 }
        var delay = 0
        var clear = -1
        while (true) when (val tag = u8()) {
            0x3B -> break
            0x21 -> {
                val label = u8()
                val body = blocks()
                if (label == 0xF9) {
                    delay = (body[1].toInt() and 255) or (body[2].toInt() and 255 shl 8)
                    clear = if (body[0].toInt() and 1 == 1) body[3].toInt() and 255 else -1
                }
                if (label == 0xFF && String(body, 0, 11, Charsets.US_ASCII) == "NETSCAPE2.0") loops = true
            }
            0x2C -> {
                val x = u16()
                val y = u16()
                val w = u16()
                val h = u16()
                check(u8() == 0 && x + w <= width && y + h <= height)
                val bits = u8()
                val px = unpack(blocks(), bits)
                check(px.size == w * h) { "像素数不对：${px.size}，应为 ${w * h}" }
                for (i in px.indices) if (px[i] != clear) canvas[(y + i / w) * width + x + i % w] = colors[px[i]]
                frames += Frame(canvas.clone(), delay)
            }
            else -> error("未知标记 $tag")
        }
        check(pos == data.size)
    }

    private fun u8() = data[pos++].toInt() and 255
    private fun u16() = u8() or (u8() shl 8)

    private fun blocks(): ByteArray {
        var all = ByteArray(0)
        while (true) {
            val n = u8()
            if (n == 0) return all
            all += data.copyOfRange(pos, pos + n)
            pos += n
        }
    }

    private fun unpack(bytes: ByteArray, bits: Int): List<Int> {
        val clear = 1 shl bits
        val out = ArrayList<Int>()
        val table = ArrayList<List<Int>>()
        fun reset() {
            table.clear()
            for (i in 0 until clear + 2) table += if (i < clear) listOf(i) else emptyList()
        }
        reset()
        var width = bits + 1
        var bit = 0
        var last: List<Int>? = null
        while (true) {
            var code = 0
            for (i in 0 until width) {
                code = code or ((bytes[bit shr 3].toInt() shr (bit and 7) and 1) shl i)
                bit++
            }
            if (code == clear) {
                reset()
                width = bits + 1
                last = null
                continue
            }
            if (code == clear + 1) return out
            val prev = last
            val entry = if (code < table.size) table[code] else {
                check(code == table.size && prev != null) { "编码越界" }
                prev + prev[0]
            }
            out += entry
            if (prev != null && table.size < 4096) table += prev + entry[0]
            if (table.size == 1 shl width && width < 12) width++
            last = entry
        }
    }
}
