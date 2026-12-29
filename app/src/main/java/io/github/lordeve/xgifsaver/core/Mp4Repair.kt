package io.github.lordeve.xgifsaver.core

import java.io.File
import java.io.RandomAccessFile

/**
 * 修正 X 动图 MP4 的一处格式错误。
 *
 * X 给动图写的 ctts 表（帧的显示顺序）把“版本 1”写到了标志位上：头四个字节是 00 00 00 01，
 * 规范里应是 01 00 00 00。安卓自带的读取器遇到它会判定文件损坏，整段视频打不开，
 * 相册和本应用的解码都会受影响。改回来只动这四个字节，画面数据不变。
 */
object Mp4Repair {
    private val CONTAINERS = setOf("moov", "trak", "mdia", "minf", "stbl")
    private const val VERSION_1 = 0x01000000

    /** 返回改了几处；文件不完整或不是 MP4 时什么都不做。 */
    fun repair(file: File): Int = RandomAccessFile(file, "rw").use { walk(it, 0, it.length()) }

    private fun walk(f: RandomAccessFile, from: Long, to: Long): Int {
        var fixed = 0
        var at = from
        while (to - at >= 8) {
            f.seek(at)
            var size = f.readInt().toLong() and 0xFFFFFFFFL
            val type = ByteArray(4).also(f::readFully).toString(Charsets.ISO_8859_1)
            var header = 8
            if (size == 1L && to - at >= 16) {
                size = f.readLong()
                header = 16
            } else if (size == 0L) {
                size = to - at
            }
            if (size < header || size > to - at) return fixed
            if (type in CONTAINERS) {
                fixed += walk(f, at + header, at + size)
            } else if (type == "ctts" && size >= header + 4) {
                f.seek(at + header)
                if (f.readInt() == 1) {
                    f.seek(at + header)
                    f.writeInt(VERSION_1)
                    fixed++
                }
            }
            at += size
        }
        return fixed
    }
}
