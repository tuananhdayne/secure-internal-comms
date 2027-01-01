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
// thời gian delay 
private const val SUBMIT_DELAY_MIN_MS = 20_000L
private const val SUBMIT_DELAY_JITTER_MS = 40_000

internal class PreparedEvidence(val bytes: ByteArray, val mimeType: String, val name: String)
// các loại file ảnh 
private val IMAGE_EXTS = listOf(".jpg", ".jpeg", ".png", ".webp", ".heic", ".heif")
// Nhận theo đuôi tệp: trình chọn tệp có thể báo application/octet-stream -> không được gửi nguyên bản
private val MEDIA_EXTS = listOf(
    ".mp4", ".m4v", ".mov", ".3gp", ".3g2", ".mkv", ".webm", ".avi",
    ".mp3", ".m4a", ".aac", ".ogg", ".oga", ".opus", ".amr", ".wav", ".flac"
)

/** Khớp MAX_EVIDENCE_FILE_MB của máy chủ: tệp lớn hơn bị từ chối SAU khi đã tốn lượt ký mù. */
internal const val MAX_EVIDENCE_BYTES = 50L * 1024 * 1024

internal class EvidenceTooLargeException : Exception()

// kiểm tra có phải ảnh không 
private fun SelectedEvidenceFile.isImage(): Boolean =
    mimeType.startsWith("image/") || IMAGE_EXTS.any { name.lowercase().endsWith(it) }
// có phải video không 
private fun SelectedEvidenceFile.isMedia(): Boolean =
    mimeType.startsWith("video/") || mimeType.startsWith("audio/") || MEDIA_EXTS.any { name.lowercase().endsWith(it) }

/**
 * Làm sạch một tệp bằng chứng. null = không làm sạch được (luồng gửi sẽ dừng, không gửi bản gốc).
 * Ném [EvidenceTooLargeException] nếu bản sạch vượt [MAX_EVIDENCE_BYTES].
 * - Ảnh: giải mã điểm ảnh rồi nén lại JPEG mới (bỏ toàn bộ EXIF/GPS).
 * - Video / ghi âm: ghi các luồng sang MP4/WebM mới, MP3 chỉ giữ khung âm thanh (bỏ GPS, tên máy, thẻ) — MediaSanitizer.
 * - Tài liệu khác (PDF…): gửi nguyên văn; giao diện đã cảnh báo người dùng khi chọn tệp.
 */

 // làm sạch file 
internal fun prepareEvidence(context: Context, item: SelectedEvidenceFile, ordinal: Int, tempFiles: MutableList<File>): PreparedEvidence? {
    val lowerName = item.name.lowercase()
    return when {
        item.isImage() -> {
            if (item.size > MAX_EVIDENCE_BYTES) throw EvidenceTooLargeException()
            val raw = context.contentResolver.openInputStream(item.uri)?.use { it.readBytes() } ?: return null
            // OutOfMemoryError là Error, không phải Exception: ảnh quá lớn không được làm sập ứng dụng
            val clean = try { MetadataSanitizer.sanitizeImage(raw) } catch (_: Throwable) { return null }
            PreparedEvidence(clean.cleanBytes, "image/jpeg", "tep_$ordinal.jpg")
        }
        item.isMedia() -> {
            // Chỉ WAV/FLAC nhỏ đi khi nén lại; MP3/MP4/WebM chỉ đóng gói lại nên giữ nguyên dung lượng:
            // quá giới hạn thì báo ngay, khỏi đọc cả tệp vào bộ nhớ (MP3 vài trăm MB từng báo "không làm sạch được")
            val shrinks = listOf(".wav", ".flac").any { lowerName.endsWith(it) } || item.mimeType.contains("wav") || item.mimeType.contains("flac")
            if (item.size > MAX_EVIDENCE_BYTES && !shrinks) throw EvidenceTooLargeException()
            val clean = MediaSanitizer.sanitize(context, item.uri, tempFiles) ?: return null
            if (clean.file.length() > MAX_EVIDENCE_BYTES) throw EvidenceTooLargeException() // trước readBytes: tránh hết bộ nhớ
            // MP4 do MediaMuxer ghi: xóa thời điểm đóng gói + metadata thiết bị nó tự thêm (xem Mp4Scrubber)
            val bytes = clean.file.readBytes().let { if (clean.isMp4) com.atbm.app.domain.crypto.Mp4Scrubber.scrub(it) else it }
            PreparedEvidence(bytes, clean.mimeType, "tep_$ordinal.${clean.ext}")
        }
        else -> {
            if (item.size > MAX_EVIDENCE_BYTES) throw EvidenceTooLargeException()
            val raw = context.contentResolver.openInputStream(item.uri)?.use { it.readBytes() } ?: return null
            val ext = lowerName.substringAfterLast('.', "").takeIf { it.isNotEmpty() && it.length <= 5 && it.all(Char::isLetterOrDigit) }
            PreparedEvidence(raw, item.mimeType.ifBlank { "application/octet-stream" }, "tep_$ordinal" + (ext?.let { ".$it" } ?: ".bin"))
        }
    }
}

/** Tài liệu (không phải ảnh / video / ghi âm) được gửi nguyên văn, có thể còn tên tác giả, ngày tạo… */
fun SelectedEvidenceFile.keepsHiddenInfo(): Boolean = !(isImage() || isMedia())


// SAU KHI BẤM GỬI 
/**
 * Thực thi toàn bộ quy trình mật mã toán học và nộp hồ sơ.
 *
 * Các bước nhanh (lấy khóa, mã hóa, làm sạch tệp, xin chữ ký mù) chạy khi người dùng còn ở màn hình
 * gửi; lỗi hiện ngay qua [onStatus]. Có chữ ký xong: lưu hồ sơ "Đang chờ gửi" vào kho, giao phần chờ
 * ngẫu nhiên + gửi ẩn danh cho [PendingSubmissions] (chạy ngầm) rồi gọi [onQueued].
 */
suspend fun executeFullWhistleblowerFlow(
    context: Context,
    token: String,
    category: String,
    title: String,
    description: String,
    attachedFiles: List<SelectedEvidenceFile>,
    onStatus: (String) -> Unit,
    onQueued: (String) -> Unit
) = withContext(Dispatchers.IO) {
    // Bản sao bằng chứng (đã làm sạch) ghi tạm vào cache để upload: PHẢI xóa sau khi gửi xong,
    // nếu không bằng chứng sẽ nằm lại trên máy người tố giác.
    val tempFiles = mutableListOf<File>()
    var handedOff = false  // true: tệp tạm đã giao cho PendingSubmissions, nó sẽ tự hủy sau khi gửi
    try {
        // Kho của người bấm Gửi, chốt ngay từ đầu: đăng xuất / đổi tài khoản trong lúc chờ gửi
        // thì kết quả vẫn ghi vào đúng kho này, không ghi nhầm sang kho tài khoản khác.
        val ownerId = com.atbm.app.data.db.VaultOwner.require()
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
                val prepared = try {
                    prepareEvidence(context, fileItem, index + 1, tempFiles)
                } catch (_: EvidenceTooLargeException) {
                    onStatus("Tệp \"${fileItem.name}\" lớn hơn ${MAX_EVIDENCE_BYTES / (1024 * 1024)} MB. " +
                        "Vui lòng cắt ngắn video/ghi âm hoặc chọn tệp nhỏ hơn.")
                    return@withContext
                }
                if (prepared == null) {
                    // Không gửi bản gốc còn thông tin nhận dạng (vị trí, tên máy, thời điểm chụp/quay…).
                    onStatus("Không thể làm sạch thông tin ẩn trong tệp \"${fileItem.name}\". " +
                        "Vui lòng bỏ tệp này hoặc chọn tệp khác (ảnh, video MP4/WebM, ghi âm MP3/M4A).")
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
        // Phần chờ này chạy ngầm (PendingSubmissions): người dùng không phải giữ màn hình.
        val delayMs = SUBMIT_DELAY_MIN_MS + java.security.SecureRandom().nextInt(SUBMIT_DELAY_JITTER_MS + 1)

        // Lưu vào Secure Vault SQLCipher TRƯỚC khi gửi: mất kết nối giữa chừng vẫn còn mã hồ sơ để tra cứu.
        val vault = SecureVaultDatabase(context, ownerId)
        val nowStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        vault.saveCase(
            item = SecureVaultDatabase.VaultCaseItem(
                caseToken = caseToken,
                category = category,
                title = title,
                description = description,
                casePrivateKeyHex = casePrivKeyHex,
                status = SecureVaultDatabase.STATUS_PENDING_SEND,
                createdAt = nowStr
            )
        )

        val textType = "text/plain".toMediaTypeOrNull()
        val appContext = context.applicationContext
        PendingSubmissions.start(
            caseToken = caseToken,
            ownerId = ownerId,
            files = tempFiles.toList(),
            delayMs = delayMs,
            send = {
                // anonymousApi: KHÔNG kèm token đăng nhập
                NetworkClient.anonymousApi.submitCase(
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
                ).isSuccessful
            },
            onDone = { outcome -> reportSendResult(appContext, ownerId, caseToken, outcome) }
        )
        handedOff = true
        withContext(Dispatchers.Main) {
            onQueued(caseToken)
        }
    } catch (e: Exception) {
        onStatus(DisplayText.networkError(e))
    } finally {
        if (!handedOff) tempFiles.forEach(::shredTempFile)
    }
}

/**
 * Ghi kết quả gửi ngầm vào kho của người gửi rồi báo ngắn.
 * - Kho đã bị xóa (xóa nhanh dữ liệu) -> không ghi gì: mở kho sẽ tạo lại tệp kho mới.
 * - Chỉ báo khi người gửi vẫn đang đăng nhập (người khác dùng máy không được biết có tố giác).
 * - App đang chạy nền: thông báo hệ thống TRUNG TÍNH (không "tố giác", không mã hồ sơ).
 */
private fun reportSendResult(context: Context, ownerId: String, caseToken: String, outcome: PendingSubmissions.Outcome) {
    val vault = SecureVaultDatabase(context, ownerId)
    if (!vault.exists()) return
    val sent = outcome == PendingSubmissions.Outcome.SENT
    vault.updateStatus(caseToken, if (sent) "SUBMITTED" else SecureVaultDatabase.STATUS_SEND_FAILED)
    if (com.atbm.app.data.db.VaultOwner.id != ownerId) return
    if (isAppInForeground()) {
        if (sent) com.atbm.app.ui.components.AppMessages.success("Hồ sơ đã được gửi. Theo dõi tiến độ trong mục Hồ sơ.")
        else com.atbm.app.ui.components.AppMessages.error("Chưa gửi được hồ sơ. Vui lòng kiểm tra kết nối rồi gửi lại.")
    } else {
        com.atbm.app.domain.notification.CaseNotificationManager.showNeutralNotification(context)
    }
}

private fun isAppInForeground(): Boolean {
    val info = android.app.ActivityManager.RunningAppProcessInfo()
    android.app.ActivityManager.getMyMemoryState(info)
    return info.importance <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
}
