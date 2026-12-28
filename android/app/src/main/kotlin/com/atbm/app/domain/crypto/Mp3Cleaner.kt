package com.atbm.app.domain.crypto

import java.io.ByteArrayOutputStream

/**
 * Làm sạch MP3 không cần nén lại: chỉ chép các khung âm thanh MPEG hợp lệ nối tiếp nhau, mọi thứ khác
 * (thẻ ID3v1/ID3v2/APE chứa tên người ghi, thiết bị, ngày giờ, ảnh bìa…) bị bỏ.
 * Nhanh và không giảm chất lượng, khác với giải mã + nén AAC (ghi âm 10 phút mất hơn 1 phút).
 */
object Mp3Cleaner {
    private val BITRATES = arrayOf(
        intArrayOf(32, 64, 96, 128, 160, 192, 224, 256, 288, 320, 352, 384, 416, 448), // MPEG1 L1
        intArrayOf(32, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384),    // MPEG1 L2
        intArrayOf(32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320),     // MPEG1 L3
        intArrayOf(32, 48, 56, 64, 80, 96, 112, 128, 144, 160, 176, 192, 224, 256),    // MPEG2/2.5 L1
        intArrayOf(8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)          // MPEG2/2.5 L2, L3
    )
    private val RATES = arrayOf(intArrayOf(44100, 48000, 32000), intArrayOf(22050, 24000, 16000), intArrayOf(11025, 12000, 8000))

    /** Độ dài khung bắt đầu tại [p], hoặc 0 nếu không phải đầu khung hợp lệ. */
    internal fun frameLength(b: ByteArray, p: Int): Int {
        if (p + 4 > b.size || b[p].toInt() and 0xFF != 0xFF || b[p + 1].toInt() and 0xE0 != 0xE0) return 0
        val version = (b[p + 1].toInt() shr 3) and 3   // 0 = 2.5, 1 = dự trữ, 2 = MPEG2, 3 = MPEG1
        val layer = (b[p + 1].toInt() shr 1) and 3     // 1 = L3, 2 = L2, 3 = L1, 0 = dự trữ
        val brIdx = (b[p + 2].toInt() shr 4) and 0xF
        val srIdx = (b[p + 2].toInt() shr 2) and 3
        if (version == 1 || layer == 0 || brIdx == 0 || brIdx == 15 || srIdx == 3) return 0
        val pad = (b[p + 2].toInt() shr 1) and 1
        val v1 = version == 3
        val table = when {
            v1 -> 3 - layer                  // L1 -> 0, L2 -> 1, L3 -> 2
            layer == 3 -> 3
            else -> 4
        }
        val br = BITRATES[table][brIdx - 1] * 1000
        val sr = RATES[if (v1) 0 else if (version == 2) 1 else 2][srIdx]
        return when {
            layer == 3 -> (12 * br / sr + pad) * 4
            layer == 1 && !v1 -> 72 * br / sr + pad
            else -> 144 * br / sr + pad
        }
    }

    /** Trả về MP3 chỉ gồm các khung âm thanh, hoặc null nếu không tìm thấy khung nào. */
    fun clean(data: ByteArray): ByteArray? {
        val out = ByteArrayOutputStream(data.size)
        var p = 0
        // Bỏ qua thẻ ID3v2 đầu tệp theo kích thước khai báo (ảnh bìa bên trong có thể giống đầu khung)
        while (p + 10 <= data.size && data[p] == 'I'.code.toByte() && data[p + 1] == 'D'.code.toByte() && data[p + 2] == '3'.code.toByte()) {
            val size = (6..9).fold(0) { acc, k -> (acc shl 7) or (data[p + k].toInt() and 0x7F) }
            p += 10 + size + if (data[p + 5].toInt() and 0x10 != 0) 10 else 0
        }
        var frames = 0
        var lastEnd = -1
        while (p + 4 <= data.size) {
            val len = frameLength(data, p)
            // Ngoài chuỗi khung liền nhau thì đòi hỏi khung kế tiếp cũng hợp lệ: tránh nhận nhầm byte rác
            val trusted = p == lastEnd || p + len == data.size || frameLength(data, p + len) > 0
            if (len > 4 && p + len <= data.size && trusted) {
                out.write(data, p, len)
                frames++
                p += len
                lastEnd = p
            } else {
                p++
            }
        }
        return if (frames > 0) out.toByteArray() else null
    }
}
