package com.atbm.app

import android.graphics.BitmapFactory
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.atbm.app.domain.submission.EvidenceTooLargeException
import com.atbm.app.domain.submission.SelectedEvidenceFile
import com.atbm.app.domain.submission.prepareEvidence
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Chạy bộ làm sạch trên mọi tệp trong filesDir/san (adb push + run-as cp trước khi chạy).
 * Mỗi tệp phải làm sạch được và bản sạch phải đọc lại được. Tiền tố tên tệp đổi điều kiện:
 * - reject_*   : phải bị từ chối (không làm sạch được thì không được trả bản hỏng)
 * - toolarge_* : phải báo quá dung lượng (EvidenceTooLargeException)
 * - octet_*    : trình chọn tệp báo application/octet-stream -> vẫn phải làm sạch như video/ghi âm
 * - portrait_* : ảnh có thẻ xoay EXIF -> bản sạch phải đứng (cao > rộng)
 * - alpha_*    : ảnh có nền trong suốt -> bản sạch (JPEG) phải có nền trắng, không đen
 * - long_*     : ghi âm bitrate thấp -> bản nén lại không được phình quá 1,5 lần
 */
@RunWith(AndroidJUnit4::class)
class EvidenceSanitizeTest {
    @Test
    fun sanitizeAllSamples() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(ctx.filesDir, "san")
        val files = dir.listFiles()?.sortedBy { it.name }.orEmpty()
        assertTrue("không có tệp mẫu trong $dir", files.isNotEmpty())
        val failed = mutableListOf<String>()
        for ((i, f) in files.withIndex()) {
            val ext = f.extension.lowercase()
            val mime = if (f.name.startsWith("octet_")) "application/octet-stream"
                else MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: ""
            val item = SelectedEvidenceFile(Uri.fromFile(f), f.name, f.length(), mime, "")
            val t0 = System.currentTimeMillis()
            var tooLarge = false
            val temps = mutableListOf<File>()
            val result = try {
                prepareEvidence(ctx, item, i + 1, temps)
            } catch (_: EvidenceTooLargeException) {
                tooLarge = true; null
            } catch (t: Throwable) {
                Log.e(TAG, "THROW ${f.name}", t); null
            } finally {
                temps.forEach { it.delete() }
            }
            val ms = System.currentTimeMillis() - t0
            val readable = result != null && result.let { _ -> when {
                result.mimeType.startsWith("image/") -> BitmapFactory.decodeByteArray(result.bytes, 0, result.bytes.size) != null
                result.mimeType.startsWith("video/") || result.mimeType.startsWith("audio/") -> {
                    val tmp = File(ctx.cacheDir, "check.${result.name.substringAfterLast('.')}").apply { writeBytes(result.bytes) }
                    val ex = MediaExtractor()
                    try {
                        ex.setDataSource(tmp.path)
                        // Thời lượng phải giữ nguyên (±0,3 s): bắt lỗi tiếng bị chậm/nhanh do sai tần số lấy mẫu
                        val outUs = (0 until ex.trackCount).maxOf { ex.getTrackFormat(it).durationUs() }
                        val inUs = durationOf(f)
                        if (inUs > 0 && outUs > 0 && kotlin.math.abs(outUs - inUs) > 300_000) {
                            Log.e(TAG, "duration ${f.name}: in=$inUs out=$outUs"); return@let false
                        }
                        // Luồng hình phải có kích thước thật (luồng hỏng thì width = 0 / thiếu)
                        ex.trackCount > 0 && (0 until ex.trackCount).map { ex.getTrackFormat(it) }.all { t ->
                            !t.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/") ||
                                (t.containsKey(MediaFormat.KEY_WIDTH) && t.getInteger(MediaFormat.KEY_WIDTH) > 0)
                        }
                    } catch (_: Exception) { false } finally { ex.release(); tmp.delete() }
                }
                else -> true
            } }
            // Lưu bản sạch để kiểm tra siêu dữ liệu từ máy tính (run-as cat files/san_out/...)
            result?.let { File(ctx.filesDir, "san_out").apply { mkdirs() }.resolve("${f.nameWithoutExtension}__${it.name}").writeBytes(it.bytes) }
            val pass = when {
                f.name.startsWith("reject_") -> result == null && !tooLarge
                f.name.startsWith("toolarge_") -> tooLarge
                f.name.startsWith("octet_") -> readable && !result!!.mimeType.startsWith("application/")
                f.name.startsWith("portrait_") -> readable && BitmapFactory.decodeByteArray(result!!.bytes, 0, result.bytes.size).let { it.height > it.width }
                f.name.startsWith("alpha_") -> readable && BitmapFactory.decodeByteArray(result!!.bytes, 0, result.bytes.size).getPixel(0, 0).let {
                    android.graphics.Color.red(it) > 240 && android.graphics.Color.green(it) > 240 && android.graphics.Color.blue(it) > 240
                }
                f.name.startsWith("long_") -> readable && result!!.bytes.size <= f.length() * 3 / 2
                else -> readable
            }
            val status = if (pass) "OK" else "FAIL"
            if (!pass) failed += f.name
            Log.i(TAG, "$status ${f.name} mime=$mime in=${f.length()} out=${result?.bytes?.size} -> ${result?.mimeType} ${ms}ms")
        }
        Log.i(TAG, "DONE failed=$failed")
        assertTrue("không làm sạch được: $failed", failed.isEmpty())
    }

    private fun MediaFormat.durationUs(): Long = if (containsKey(MediaFormat.KEY_DURATION)) getLong(MediaFormat.KEY_DURATION) else 0L

    private fun durationOf(f: File): Long = try {
        MediaExtractor().run { try { setDataSource(f.path); (0 until trackCount).maxOf { getTrackFormat(it).durationUs() } } finally { release() } }
    } catch (_: Exception) { 0L }

    private companion object { const val TAG = "SANTEST" }
}
