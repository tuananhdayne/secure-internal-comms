package com.atbm.app.domain.submission

import android.content.Context
import android.net.Uri
import com.atbm.app.data.api.BlindSignRequest
import com.atbm.app.data.api.NetworkClient
import com.atbm.app.data.db.SecureVaultDatabase
import com.atbm.app.domain.crypto.EciesHelper
import com.atbm.app.domain.crypto.MetadataSanitizer
import com.atbm.app.domain.crypto.RsaBlindClient
import com.atbm.app.ui.components.DisplayText
import com.atbm.app.domain.crypto.MediaSanitizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.math.BigInteger
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * Luồng gửi tố giác ẩn danh (mật mã + mạng), tách khỏi màn hình giao diện.
 * Đặc tả giao thức: docs/protocol.md. Phải khớp từng byte với server (app/api/v1/anonymous.py).
 */

data class SelectedEvidenceFile(
    val uri: Uri,
    val name: String,
    val size: Long,
    val mimeType: String,
    val typeLabel: String
)

private const val SUBMIT_DELAY_MIN_MS = 20_000L
private const val SUBMIT_DELAY_JITTER_MS = 40_000

private class PreparedEvidence(val bytes: ByteArray, val mimeType: String, val name: String)

private val IMAGE_EXTS = listOf(".jpg", ".jpeg", ".png", ".webp", ".heic", ".heif")

/**
 * Làm sạch một tệp bằng chứng. null = không làm sạch được (luồng gửi sẽ dừng, không gửi bản gốc).
 * - Ảnh: giải mã điểm ảnh rồi nén lại JPEG mới (bỏ toàn bộ EXIF/GPS).
 * - Video / ghi âm: chép luồng sang MP4 mới (bỏ GPS, tên máy, luồng phụ) — MediaSanitizer.
 * - Tài liệu khác (PDF…): gửi nguyên văn; giao diện đã cảnh báo người dùng khi chọn tệp.
 */
private fun prepareEvidence(context: Context, item: SelectedEvidenceFile, ordinal: Int, tempFiles: MutableList<File>): PreparedEvidence? {
    val lowerName = item.name.lowercase()
    val isImage = item.mimeType.startsWith("image/") || IMAGE_EXTS.any { lowerName.endsWith(it) }
    val isVideo = item.mimeType.startsWith("video/")
    val isAudio = item.mimeType.startsWith("audio/")
    return when {
        isImage -> {
            val raw = context.contentResolver.openInputStream(item.uri)?.use { it.readBytes() } ?: return null
            val clean = try { MetadataSanitizer.sanitizeImage(raw) } catch (_: Exception) { return null }
            PreparedEvidence(clean.cleanBytes, "image/jpeg", "tep_$ordinal.jpg")
        }
        isVideo || isAudio -> {
            val out = File(context.cacheDir, "remux_${System.nanoTime()}.mp4")
            tempFiles += out
            if (!MediaSanitizer.remuxToMp4(context, item.uri, out)) return null
            // Xóa thời điểm đóng gói + metadata thiết bị mà MediaMuxer tự ghi (xem Mp4Scrubber)
            val clean = com.atbm.app.domain.crypto.Mp4Scrubber.scrub(out.readBytes())
            if (isVideo) PreparedEvidence(clean, "video/mp4", "tep_$ordinal.mp4")
            else PreparedEvidence(clean, "audio/mp4", "tep_$ordinal.m4a")
        }
        else -> {
            val raw = context.contentResolver.openInputStream(item.uri)?.use { it.readBytes() } ?: return null
            val ext = lowerName.substringAfterLast('.', "").takeIf { it.isNotEmpty() && it.length <= 5 && it.all(Char::isLetterOrDigit) }
            PreparedEvidence(raw, item.mimeType.ifBlank { "application/octet-stream" }, "tep_$ordinal" + (ext?.let { ".$it" } ?: ".bin"))
        }
    }
}

/** Tài liệu (không phải ảnh / video / ghi âm) được gửi nguyên văn, có thể còn tên tác giả, ngày tạo… */
fun SelectedEvidenceFile.keepsHiddenInfo(): Boolean {
    val lower = name.lowercase()
    return !(mimeType.startsWith("image/") || mimeType.startsWith("video/") || mimeType.startsWith("audio/") ||
        IMAGE_EXTS.any { lower.endsWith(it) })
}

/**
 * Thực thi toàn bộ quy trình mật mã toán học và nộp hồ sơ.
 */
suspend fun executeFullWhistleblowerFlow(
    context: Context,
    token: String,
    category: String,
    title: String,
    description: String,
    attachedFiles: List<SelectedEvidenceFile>,
    onStatus: (String) -> Unit,
    onSuccess: (String) -> Unit
) = withContext(Dispatchers.IO) {
    // Bản sao bằng chứng (đã làm sạch) ghi tạm vào cache để upload: PHẢI xóa sau khi gửi xong,
    // nếu không bằng chứng sẽ nằm lại trên máy người tố giác.
    val tempFiles = mutableListOf<File>()
    try {
        onStatus("Đang chuẩn bị… (1/4)")
        val keysResp = NetworkClient.identifiedApi.getOfficerPublicKeys("Bearer $token")
        if (!keysResp.isSuccessful || keysResp.body() == null) {
            onStatus(if (keysResp.code() == 401) "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại rồi gửi lại." else "Không thể kết nối tới hệ thống. Vui lòng thử lại sau.")
            return@withContext
        }
        val officerKeys = keysResp.body()!!
        val e = BigInteger(officerKeys.blindSignPub.e.removePrefix("0x"), 16)
        val n = BigInteger(officerKeys.blindSignPub.n.removePrefix("0x"), 16)
        val officerChatPubHex = officerKeys.chatPubHex

        onStatus("Đang bảo vệ nội dung… (2/4)")
        val caseKeyPair = EciesHelper.generateEcKeyPair()
        val casePubKeyHex = EciesHelper.exportPublicKeyToHex(caseKeyPair.public)
        val casePrivKeyHex = EciesHelper.exportPrivateKeyToHex(caseKeyPair.private)
        // Mã hồ sơ = bí mật duy nhất để người gửi theo dõi hồ sơ -> 128 bit ngẫu nhiên, không đoán được
        // (trước đây là CASE-<thời điểm ms>, có thể dò ra nếu biết khoảng thời gian gửi).
        val caseToken = "CASE-" + ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }

        // Mã hóa ECIES nội dung: title|||description theo format giải mã của Ban Thanh tra
        val fullPayload = "$title|||$description".toByteArray(Charsets.UTF_8)
        val encPayload = EciesHelper.eciesEncrypt(officerChatPubHex, fullPayload)
        val encTitleHex = encPayload.ciphertextHex.take(32)
        val encDescHex = encPayload.ciphertextHex

        // 3. Chuẩn bị các tệp bằng chứng và tính mã băm SHA-256
        onStatus("Đang xử lý tệp đính kèm… (2/4)")
        val evidenceParts = mutableListOf<MultipartBody.Part>()
        val fileHashes = mutableListOf<String>()

        if (attachedFiles.isEmpty()) {
            // Tệp giữ chỗ: KHÔNG chứa thời điểm (trước đây nhúng mili-giây vào tên + nội dung, làm lộ
            // lúc chuẩn bị gửi -> ghép được với thời điểm xin xác nhận dù đã làm lệch thời gian gửi).
            val dummyEvidence = ("ATBM_EVIDENCE_CLEAN_DATA_" + ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
                .joinToString("") { "%02x".format(it) }).toByteArray(Charsets.UTF_8)
            val fileSha256 = MetadataSanitizer.computeSha256(dummyEvidence)
            fileHashes.add(fileSha256)

            val tempFile = File(context.cacheDir, "evidence_${System.nanoTime()}.tmp").apply {
                writeBytes(dummyEvidence)
            }
            tempFiles += tempFile
            val binType = "application/octet-stream".toMediaTypeOrNull()
            evidenceParts.add(
                MultipartBody.Part.createFormData(
                    "files",
                    "evidence_0.bin",  // tên cố định; máy chủ nhận ra đây là tệp giữ chỗ
                    tempFile.asRequestBody(binType)
                )
            )
        } else {
            for ((index, fileItem) in attachedFiles.withIndex()) {
                val prepared = prepareEvidence(context, fileItem, index + 1, tempFiles)
                if (prepared == null) {
                    // Không gửi bản gốc còn thông tin nhận dạng (vị trí, tên máy, thời điểm chụp/quay…).
                    onStatus("Không thể làm sạch thông tin ẩn trong tệp \"${fileItem.name}\". " +
                        "Vui lòng bỏ tệp này hoặc chọn tệp khác (ảnh JPG/PNG, video MP4, ghi âm M4A).")
                    return@withContext
                }
                val tempFile = File(context.cacheDir, "ev_${index}_${System.nanoTime()}.bin").apply {
                    writeBytes(prepared.bytes)
                }
                tempFiles += tempFile
                fileHashes.add(MetadataSanitizer.computeSha256(prepared.bytes))
                evidenceParts.add(
                    MultipartBody.Part.createFormData(
                        "files",
                        prepared.name,  // tên trung tính "tep_1.jpg": tên gốc thường lộ ngày giờ / tên máy
                        tempFile.asRequestBody(prepared.mimeType.toMediaTypeOrNull())
                    )
                )
            }
        }

        onStatus("Đang xác nhận quyền gửi… (3/4)")
        // Thông điệp được ký mù theo RFC 9474 (xem docs/protocol.md)
        val message = RsaBlindClient.payloadMessage(
            category = category,
            encryptedTitle = encTitleHex,
            encryptedDescription = encDescHex,
            caseToken = caseToken,
            casePublicKeyHex = casePubKeyHex,
            evidenceFileHashes = fileHashes
        )

        val blinding = RsaBlindClient.blind(message, e, n)
        val mStarHex = "0x" + blinding.mStar.toString(16)  // luôn kèm 0x để server không hiểu nhầm là thập phân

        val blindResp = NetworkClient.identifiedApi.requestBlindSign(
            bearerToken = "Bearer $token",
            req = BlindSignRequest(blindedHash = mStarHex)
        )
        if (!blindResp.isSuccessful || blindResp.body() == null) {
            onStatus(when (blindResp.code()) {
                429, 403 -> "Bạn đã dùng hết số lượt gửi tố giác trong tuần này. Vui lòng thử lại vào tuần sau."
                401 -> "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại rồi gửi lại."
                else -> "Không thể xác nhận quyền gửi lúc này. Vui lòng thử lại sau."
            })
            return@withContext
        }
        val rawSig = blindResp.body()!!.blindSignature.removePrefix("0x").removePrefix("0X")
        val sStar = BigInteger(rawSig, 16)

        val s = try {
            RsaBlindClient.finalize(sStar, blinding, e, n)
        } catch (_: IllegalArgumentException) {
            onStatus("Không thể xác nhận quyền gửi lúc này. Vui lòng thử lại sau.")
            return@withContext
        }
        val sHex = "0x" + s.toString(16)

        // Giãn thời điểm gửi một khoảng ngẫu nhiên sau bước xác nhận (có đăng nhập): nếu gửi ngay,
        // ai quan sát được máy chủ / đường truyền có thể ghép "nhân viên X vừa xin xác nhận" với
        // "hồ sơ ẩn danh đến ngay sau đó". Bước gửi còn dùng kết nối riêng (NetworkClient.anonymousApi).

        // Đếm ngược từng giây để người dùng biết còn chờ bao lâu (trước đây chỉ có "(4/4)" suốt ~1 phút).
        var remainingMs = SUBMIT_DELAY_MIN_MS + java.security.SecureRandom().nextInt(SUBMIT_DELAY_JITTER_MS + 1)
        while (remainingMs > 0) {
            val seconds = (remainingMs + 999) / 1000
            onStatus("Đang gửi tố giác… còn khoảng $seconds giây\n" +
                "Để bảo vệ danh tính, thời điểm gửi được làm lệch ngẫu nhiên. Vui lòng giữ nguyên màn hình này.")
            val step = minOf(1000L, remainingMs)
            delay(step)
            remainingMs -= step
        }
        onStatus("Đang gửi tố giác…")

        // Lưu vào Secure Vault SQLCipher TRƯỚC khi gửi: mất kết nối giữa chừng vẫn còn mã hồ sơ để tra cứu.
        val vault = SecureVaultDatabase(context)
        val nowStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        vault.saveCase(
            item = SecureVaultDatabase.VaultCaseItem(
                caseToken = caseToken,
                category = category,
                title = title,
                description = description,
                casePrivateKeyHex = casePrivKeyHex,
                status = "SUBMITTED",
                createdAt = nowStr
            )
        )

        val textType = "text/plain".toMediaTypeOrNull()

        val submitResp = NetworkClient.anonymousApi.submitCase(
            category = category.toRequestBody(textType),
            encryptedTitle = encTitleHex.toRequestBody(textType),
            encryptedDescription = encDescHex.toRequestBody(textType),
            payloadEphemeralPub = encPayload.ephemeralPublicKeyHex.toRequestBody(textType),
            payloadIv = encPayload.ivHex.toRequestBody(textType),
            payloadAuthTag = encPayload.authTagHex.toRequestBody(textType),
            caseToken = caseToken.toRequestBody(textType),
            casePublicKey = casePubKeyHex.toRequestBody(textType),
            unblindedSignature = sHex.toRequestBody(textType),
            files = evidenceParts
        )

        if (submitResp.isSuccessful) {
            onStatus("Đã gửi tố giác thành công.")
            withContext(Dispatchers.Main) {
                onSuccess(caseToken)
            }
        } else {
            // Máy chủ đã từ chối -> hồ sơ không tồn tại, bỏ khỏi kho để không hiện "hồ sơ ma".
            vault.deleteCase(caseToken)
            onStatus("Gửi tố giác không thành công. Vui lòng thử lại.")
        }
    } catch (e: Exception) {
        onStatus(DisplayText.networkError(e))
    } finally {
        tempFiles.forEach { f ->
            try {
                if (f.exists()) {
                    f.writeBytes(ByteArray(f.length().toInt()))  // ghi đè trước khi xóa
                    f.delete()
                }
            } catch (_: Exception) {
                f.delete()
            }
        }
    }
}
