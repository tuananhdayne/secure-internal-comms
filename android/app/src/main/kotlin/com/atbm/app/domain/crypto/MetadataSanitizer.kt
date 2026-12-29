package com.atbm.app.domain.crypto

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

/**
 * Metadata Sanitizer Module (Client Android).
 * 
 * NGUYÊN TẮC BẢO VỆ ẨN DANH:
 * Khi người tố cáo chụp ảnh hiện trường sai phạm, file ảnh gốc thường chứa
 * thẻ EXIF nguy hiểm: Tọa độ định vị GPS (vĩ độ, kinh độ), số serial thiết bị,
 * hãng máy, thời gian chụp chính xác.
 * 
 * Module này giải mã ảnh thành dữ liệu pixel thô (raw bitmap matrix)
 * rồi nén lại thành luồng byte JPEG/PNG hoàn toàn mới, loại bỏ 100% EXIF & GPS
 * trước khi tính mã băm H và gửi lên máy chủ.
 */
object MetadataSanitizer {

    data class SanitizedResult(
        val cleanBytes: ByteArray,
        val sha256Hash: String,
        val width: Int,
        val height: Int
    )

    /**
     * Tẩy sạch toàn bộ siêu dữ liệu ảnh và trả về byte stream sạch kèm mã băm SHA256.
     */
    fun sanitizeImage(imageBytes: ByteArray, quality: Int = 92): SanitizedResult {
        // 1. Giải mã thành Raw Bitmap (chỉ giữ lại điểm ảnh pixel, bỏ toàn bộ EXIF).
        //    Ảnh quá lớn được thu nhỏ khi giải mã: 48 MP ARGB ≈ 190 MB, máy RAM thấp sẽ hết bộ nhớ.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, bounds)
        var sample = 1
        while (bounds.outWidth.toLong() * bounds.outHeight / (sample.toLong() * sample) > MAX_PIXELS) sample *= 2
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inSampleSize = sample
        }
        val decoded = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, options)
            ?: throw IllegalArgumentException("Không thể giải mã định dạng ảnh này.")
        // Ảnh dọc thường lưu điểm ảnh nằm ngang + thẻ xoay EXIF; thẻ bị xóa nên phải xoay điểm ảnh thật
        val oriented = applyOrientation(decoded, imageBytes)
        // JPEG không có độ trong suốt: phần trong suốt (logo, ảnh chụp màn hình PNG) sẽ thành đen -> lót nền trắng
        val bitmap = if (!oriented.hasAlpha()) oriented else
            Bitmap.createBitmap(oriented.width, oriented.height, Bitmap.Config.ARGB_8888).also {
                Canvas(it).apply { drawColor(Color.WHITE); drawBitmap(oriented, 0f, 0f, null) }
                oriented.recycle()
            }

        // 2. Nén lại thành luồng JPEG mới không kèm thẻ EXIF
        val outputStream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, outputStream)
        val cleanBytes = outputStream.toByteArray()

        val width = bitmap.width
        val height = bitmap.height
        bitmap.recycle()

        // 3. Tính mã băm toàn vẹn SHA-256
        val md = MessageDigest.getInstance("SHA-256")
        val hashBytes = md.digest(cleanBytes)
        val sha256Hex = hashBytes.joinToString("") { "%02x".format(it) }

        return SanitizedResult(
            cleanBytes = cleanBytes,
            sha256Hash = sha256Hex,
            width = width,
            height = height
        )
    }

    private const val MAX_PIXELS = 16_000_000L

    private fun applyOrientation(src: Bitmap, imageBytes: ByteArray): Bitmap {
        val orientation = try {
            ExifInterface(ByteArrayInputStream(imageBytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
            else -> return src
        }
        val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        if (out !== src) src.recycle()
        return out
    }

    /**
     * Tính mã băm SHA-256 của file bất kỳ (PDF, âm thanh, v.v.).
     */
    fun computeSha256(data: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        val hashBytes = md.digest(data)
        return hashBytes.joinToString("") { "%02x".format(it) }
    }
}
