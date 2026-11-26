package com.atbm.app.domain.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.ByteArrayOutputStream

class Mp4ScrubberTest {

    private fun box(type: String, body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        val size = body.size + 8
        out.write(byteArrayOf((size ushr 24).toByte(), (size ushr 16).toByte(), (size ushr 8).toByte(), size.toByte()))
        out.write(type.toByteArray(Charsets.ISO_8859_1))
        out.write(body)
        return out.toByteArray()
    }

    /** Hộp có version/flags + creation/modification time (version 0: 4 byte mỗi trường). */
    private fun timed(type: String, tail: Int = 12): ByteArray =
        box(type, byteArrayOf(0, 0, 0, 0) + byteArrayOf(0x5F, 0x11, 0x22, 0x33) + byteArrayOf(0x5F, 0x44, 0x55, 0x66) + ByteArray(tail) { 7 })

    @Test
    fun zeroesTimestampsAndNeutralizesMetadataWithoutChangingSize() {
        val udta = box("udta", "com.android.version=17".toByteArray())
        val trak = box("trak", timed("tkhd") + box("mdia", timed("mdhd")))
        val mdat = box("mdat", ByteArray(32) { 9 })
        val file = box("ftyp", "mp42".toByteArray()) + box("moov", timed("mvhd") + trak + udta) + mdat
        val original = file.copyOf()

        val out = Mp4Scrubber.scrub(file)

        assertEquals(original.size, out.size)
        val text = String(out, Charsets.ISO_8859_1)
        assertFalse(text.contains("com.android.version"))
        assertFalse(text.contains("udta"))
        for (t in listOf("mvhd", "tkhd", "mdhd")) {
            val i = text.indexOf(t) + 4   // bắt đầu body
            assertArrayEquals("$t chưa xóa thời gian", ByteArray(8), out.copyOfRange(i + 4, i + 12))
        }
        // Dữ liệu hình/tiếng (mdat) giữ nguyên
        assertArrayEquals(mdat, out.copyOfRange(out.size - mdat.size, out.size))
    }

    @Test
    fun malformedInputIsLeftUntouched() {
        val bad = byteArrayOf(0, 0, 0, 100) + "moov".toByteArray() + ByteArray(10)
        assertArrayEquals(bad.copyOf(), Mp4Scrubber.scrub(bad))
    }
}
