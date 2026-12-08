package com.atbm.app.ui.components

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.atbm.app.data.api.AttachmentItem
import com.atbm.app.data.api.NetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

const val MAX_ATTACHMENT_BYTES = 10 * 1024 * 1024
private const val ANY_FILE = "application/octet-stream"

fun fileName(context: Context, uri: Uri): String {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) return cursor.getString(0) ?: "tep"
    }
    return "tep"
}

/** Đọc tệp đã chọn thành phần multipart. Trả null nếu không đọc được hoặc quá 10 MB. */
suspend fun readUploadPart(context: Context, uri: Uri): MultipartBody.Part? = withContext(Dispatchers.IO) {
    val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
        val buffer = ByteArray(64 * 1024)
        val output = java.io.ByteArrayOutputStream()
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            output.write(buffer, 0, read)
            if (output.size() > MAX_ATTACHMENT_BYTES) return@withContext null
        }
        output.toByteArray()
    } ?: return@withContext null
    val type = context.contentResolver.getType(uri) ?: ANY_FILE
    MultipartBody.Part.createFormData("file", fileName(context, uri), bytes.toRequestBody(type.toMediaTypeOrNull()))
}

/**
 * Trả về hàm tải tệp: người dùng tự chọn nơi lưu, app ghi thẳng vào đó
 * và không giữ bản sao nào trong cache.
 */
@Composable
fun rememberAttachmentSaver(token: String): (AttachmentItem) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<AttachmentItem?>(null) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ANY_FILE)) { target ->
        val attachment = pending
        pending = null
        if (target == null || attachment == null) return@rememberLauncherForActivityResult
        scope.launch {
            val message = try {
                withContext(Dispatchers.IO) {
                    val response = NetworkClient.commsApi.downloadFile("Bearer $token", attachment.id)
                    val body = response.body()
                    if (!response.isSuccessful || body == null) "Không tải được tệp."
                    else {
                        context.contentResolver.openOutputStream(target)?.use { out ->
                            body.byteStream().use { it.copyTo(out) }
                        }
                        "Đã lưu tệp."
                    }
                }
            } catch (e: Exception) {
                DisplayText.networkError(e)
            }
            if (message == "Đã lưu tệp.") AppMessages.success(message) else AppMessages.error(message)
        }
    }

    return { attachment ->
        pending = attachment
        launcher.launch(attachment.filename)
    }
}
