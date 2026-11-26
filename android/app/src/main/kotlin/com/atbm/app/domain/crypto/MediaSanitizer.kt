package com.atbm.app.domain.crypto

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer

/**
 * Làm sạch tệp ghi âm / video trước khi gửi tố giác.
 *
 * Video điện thoại thường mang tọa độ GPS (hộp ©xyz), tên máy, thời điểm quay và các luồng phụ.
 * Ở đây chỉ CHÉP LẠI các luồng âm thanh/hình ảnh sang một tệp MP4 mới (không giải mã lại nên
 * nhanh và không giảm chất lượng); mọi siêu dữ liệu và luồng phụ khác bị bỏ.
 *
 * Định dạng không đóng gói lại được (vd. MP3 trên một số máy) -> trả false; luồng gửi sẽ từ chối
 * tệp đó thay vì gửi bản gốc còn thông tin nhận dạng.
 */
object MediaSanitizer {

    /** Chép các luồng audio/video của [uri] sang [out] (MP4). true nếu thành công. */
    fun remuxToMp4(context: Context, uri: Uri, out: File): Boolean {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var started = false
        return try {
            extractor.setDataSource(context, uri, null)
            muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val trackMap = HashMap<Int, Int>()
            var maxSample = 1 shl 20
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (!mime.startsWith("audio/") && !mime.startsWith("video/")) continue // bỏ luồng metadata / phụ đề
                if (mime.startsWith("video/") && format.containsKey(MediaFormat.KEY_ROTATION)) {
                    muxer.setOrientationHint(format.getInteger(MediaFormat.KEY_ROTATION)) // giữ đúng chiều xoay
                }
                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    maxSample = maxOf(maxSample, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                }
                extractor.selectTrack(i)
                trackMap[i] = muxer.addTrack(format)
            }
            if (trackMap.isEmpty()) return false
            muxer.start()
            started = true
            val buffer = ByteBuffer.allocate(maxSample)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val track = extractor.sampleTrackIndex
                if (track < 0) break
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val dst = trackMap[track]
                if (dst != null) {
                    info.set(
                        0, size, extractor.sampleTime,
                        if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    )
                    muxer.writeSampleData(dst, buffer, info)
                }
                extractor.advance()
            }
            muxer.stop()
            started = false
            out.length() > 0
        } catch (_: Exception) {
            false
        } finally {
            try {
                if (started) muxer?.stop()
            } catch (_: Exception) {
            }
            try {
                muxer?.release()
            } catch (_: Exception) {
            }
            extractor.release()
        }
    }
}
