package com.atbm.app.domain.crypto

/**
 * Xóa dấu vết thời gian / thiết bị trong tệp MP4 do MediaMuxer tạo (sửa tại chỗ, không đổi kích thước).
 *
 * MediaMuxer luôn ghi creation_time = thời điểm đóng gói lại (tức lúc người dùng bấm gửi, ngay trước
 * bước xin xác nhận có đăng nhập) và hộp metadata "com.android.version". Giữ lại thì độ trễ ngẫu nhiên
 * trước khi gửi mất tác dụng. Ở đây:
 * - mvhd / tkhd / mdhd: ghi 0 vào creation_time và modification_time.
 * - udta / meta: đổi loại hộp thành "free" và ghi 0 toàn bộ nội dung (trình phát bỏ qua hộp free).
 * Không xóa hộp vì sẽ làm lệch vị trí dữ liệu (stco) nếu moov đứng trước mdat.
 */
object Mp4Scrubber {
    private val CONTAINERS = setOf("moov", "trak", "mdia", "edts", "minf")
    private val TIMED = setOf("mvhd", "tkhd", "mdhd")
    private val METADATA = setOf("udta", "meta")

    fun scrub(data: ByteArray): ByteArray {
        walk(data, 0, data.size)
        return data
    }

    private fun u32(b: ByteArray, p: Int): Long =
        ((b[p].toLong() and 0xFF) shl 24) or ((b[p + 1].toLong() and 0xFF) shl 16) or
            ((b[p + 2].toLong() and 0xFF) shl 8) or (b[p + 3].toLong() and 0xFF)

    private fun walk(b: ByteArray, start: Int, end: Int) {
        var pos = start
        while (pos + 8 <= end) {
            var size = u32(b, pos)
            var header = 8
            if (size == 1L) {
                if (pos + 16 > end) return
                size = (u32(b, pos + 8) shl 32) or u32(b, pos + 12)
                header = 16
            } else if (size == 0L) {
                size = (end - pos).toLong()
            }
            if (size < header || pos + size > end) return  // hỏng / không hiểu -> dừng, không sửa bừa
            val boxEnd = (pos + size).toInt()
            val type = String(b, pos + 4, 4, Charsets.ISO_8859_1)
            val body = pos + header
            when (type) {
                in CONTAINERS -> walk(b, body, boxEnd)
                in TIMED -> if (body < boxEnd) {
                    val len = if (b[body].toInt() == 1) 16 else 8  // version 1: 2×8 byte, version 0: 2×4 byte
                    if (body + 4 + len <= boxEnd) b.fill(0, body + 4, body + 4 + len)
                }
                in METADATA -> {
                    "free".toByteArray(Charsets.ISO_8859_1).copyInto(b, pos + 4)
                    b.fill(0, body, boxEnd)
                }
            }
            pos = boxEnd
        }
    }
}
