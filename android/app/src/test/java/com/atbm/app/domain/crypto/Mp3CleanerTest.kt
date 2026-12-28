package com.atbm.app.domain.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Mp3CleanerTest {
    /** Khung MPEG1 Layer III 128 kbps 44,1 kHz không đệm: dài 417 byte. */
    private fun frame(fill: Int): ByteArray = ByteArray(417) { fill.toByte() }.also {
        it[0] = 0xFF.toByte(); it[1] = 0xFB.toByte(); it[2] = 0x90.toByte(); it[3] = 0x64
    }

    private fun id3v2(text: String): ByteArray {
        val body = text.toByteArray()
        val n = body.size
        val header = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 4, 0, 0,
            ((n shr 21) and 0x7F).toByte(), ((n shr 14) and 0x7F).toByte(), ((n shr 7) and 0x7F).toByte(), (n and 0x7F).toByte())
        return header + body
    }

    @Test
    fun frameLengthMatchesSpec() {
        assertEquals(417, Mp3Cleaner.frameLength(frame(0), 0))
    }

    @Test
    fun stripsId3v2Id3v1AndApeKeepingAllFrames() {
        val frames = frame(1) + frame(2) + frame(3)
        // Ảnh bìa giả trong ID3v2 chứa byte giống đầu khung: không được chép ra
        val fixedTag = id3v2("TPE1 SECRET_AUTHOR GPS " + String(frame(9).copyOf(20), Charsets.ISO_8859_1))
        val ape = "APETAGEX".toByteArray() + ByteArray(24) + "SECRET_DEVICE".toByteArray()
        val id3v1 = "TAG".toByteArray() + "SECRET_TITLE".toByteArray() + ByteArray(113)
        val input = fixedTag + frames + ape + id3v1
        assertArrayEquals(frames, Mp3Cleaner.clean(input))
    }

    @Test
    fun notMp3ReturnsNull() {
        assertNull(Mp3Cleaner.clean("khong phai am thanh".toByteArray()))
        assertNull(Mp3Cleaner.clean(ByteArray(0)))
    }
}
