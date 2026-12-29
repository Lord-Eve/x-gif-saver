package io.github.lordeve.xgifsaver.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer

class Mp4RepairTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun box(type: String, vararg parts: ByteArray): ByteArray {
        val body = parts.fold(ByteArray(0)) { a, b -> a + b }
        return ByteBuffer.allocate(8).putInt(body.size + 8).put(type.toByteArray()).array() + body
    }

    private fun ints(vararg v: Int) = ByteBuffer.allocate(v.size * 4).apply { v.forEach(::putInt) }.array()

    private fun movie(cttsHeader: Int): ByteArray {
        val table = box("stbl", box("stts", ints(0, 1, 2, 8)), box("ctts", ints(cttsHeader, 1, 2, 16)))
        // mdat 里故意放一段长得像 ctts 的数据，不能被误改。
        return box("ftyp", ints(1)) + box("moov", box("mvhd", ints(0)), box("trak", box("mdia", box("minf", table)))) +
            box("mdat", box("ctts", ints(1, 1, 2, 16)))
    }

    private fun repaired(bytes: ByteArray): Pair<Int, ByteArray> {
        val file = folder.newFile().apply { writeBytes(bytes) }
        return Mp4Repair.repair(file) to file.readBytes()
    }

    @Test
    fun fixesOnlyTheBrokenHeader() {
        val (count, bytes) = repaired(movie(1))
        assertEquals(1, count)
        assertArrayEquals(movie(0x01000000), bytes)
    }

    @Test
    fun leavesGoodFilesAlone() {
        for (header in listOf(0, 0x01000000)) {
            val (count, bytes) = repaired(movie(header))
            assertEquals(0, count)
            assertArrayEquals(movie(header), bytes)
        }
    }

    @Test
    fun survivesTruncatedOrForeignData() {
        val whole = movie(1)
        for (n in whole.indices) repaired(whole.copyOf(n))
        assertEquals(0, repaired("不是视频，只是一段文字".toByteArray()).first)
        assertEquals(0, repaired(ByteArray(0)).first)
    }
}
