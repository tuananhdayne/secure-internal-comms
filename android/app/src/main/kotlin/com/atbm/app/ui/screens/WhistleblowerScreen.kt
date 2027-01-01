package com.atbm.app.ui.screens

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atbm.app.domain.submission.SelectedEvidenceFile
import com.atbm.app.domain.submission.executeFullWhistleblowerFlow
import com.atbm.app.domain.submission.keepsHiddenInfo
import com.atbm.app.ui.components.AppMessages
import com.atbm.app.ui.components.DisplayText
import com.atbm.app.ui.theme.*
import kotlinx.coroutines.launch
import java.util.Locale


private fun queryUriFileInfo(context: Context, uri: Uri): Pair<String, Long> {
    var name = "evidence_${System.currentTimeMillis()}"
    var size = 0L
    try {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (cursor.moveToFirst()) {
                if (nameIdx != -1) name = cursor.getString(nameIdx) ?: name
                if (sizeIdx != -1) size = cursor.getLong(sizeIdx)
            }
        }
    } catch (_: Exception) {}
    return Pair(name, size)
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB")
    val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt().coerceIn(0, units.size - 1)
    val formatted = String.format(Locale.US, "%.1f", bytes / Math.pow(1024.0, digitGroups.toDouble()))
    return "$formatted ${units[digitGroups]}"
}

/** Lưu danh sách tệp đã chọn (chỉ địa chỉ tệp và thông tin hiển thị, không lưu nội dung tệp). */
private val EvidenceListSaver = listSaver<List<SelectedEvidenceFile>, String>(
    save = { list -> list.flatMap { listOf(it.uri.toString(), it.name, it.size.toString(), it.mimeType, it.typeLabel) } },
    restore = { flat ->
        flat.chunked(5).map { (uri, name, size, mime, label) ->
            SelectedEvidenceFile(Uri.parse(uri), name, size.toLongOrNull() ?: 0L, mime, label)
        }
    }
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhistleblowerScreen(
    token: String,
    onNavigateBack: () -> Unit,
    onSubmissionSuccess: (caseToken: String) -> Unit,
    bottomBar: @Composable () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // rememberSaveable: giữ bản đang soạn khi hệ thống dựng lại màn hình (vd. đóng app lúc đang chọn ảnh)
    var currentStep by rememberSaveable { mutableStateOf(1) }
    var category by rememberSaveable { mutableStateOf("Tham nhũng tài chính") }
    var customCategory by rememberSaveable { mutableStateOf("") }
    var title by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var attachedFiles by rememberSaveable(stateSaver = EvidenceListSaver) {
        mutableStateOf<List<SelectedEvidenceFile>>(emptyList())
    }

    val effectiveCategory = if (category == "Khác") {
        if (customCategory.isNotBlank()) "Khác: ${customCategory.trim()}".take(45) else "Khác"
    } else {
        category
    }

    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isProcessing by remember { mutableStateOf(false) }

    val onFilesPicked: (List<Uri>) -> Unit = { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            val newItems = uris.map { uri ->
                val (name, size) = queryUriFileInfo(context, uri)
                val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
                val label = when {
                    mime.startsWith("image/") -> "Ảnh"
                    mime.startsWith("video/") -> "Video"
                    mime.startsWith("audio/") -> "Ghi âm"
                    mime.contains("pdf") -> "PDF"
                    else -> "Tài liệu"
                }
                SelectedEvidenceFile(uri, name, size, mime, label)
            }
            val currentUris = attachedFiles.map { it.uri }.toSet()
            val filtered = newItems.filter { it.uri !in currentUris }
            attachedFiles = attachedFiles + filtered
        }
    }
    // Ghi âm / tài liệu: trình chọn tệp của hệ thống
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents(),
        onResult = onFilesPicked
    )
    // Ảnh/Video: trình chọn ảnh của Android (chọn được cả ảnh lẫn video, không cần quyền đọc bộ nhớ)
    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(),
        onResult = onFilesPicked
    )

    // Đang gửi (có bước chờ ngẫu nhiên ~1 phút): chặn nút Back hệ thống để không hủy giữa chừng
    androidx.activity.compose.BackHandler(enabled = isProcessing) {}

    Scaffold(
        // Đang gửi thì ẩn thanh điều hướng: chuyển tab giữa chừng sẽ hủy việc gửi.
        bottomBar = { if (!isProcessing) bottomBar() },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Gửi tố giác ẩn danh",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                },
                navigationIcon = {
                    // Bước 1 là một tab chính (có thanh điều hướng) -> không cần mũi tên; bước 2-3 mới cần "quay lại bước trước".
                    if (currentStep > 1) IconButton(onClick = {
                        if (isProcessing) return@IconButton  // đang gửi: rời màn hình sẽ hủy việc gửi
                        if (currentStep > 1) { currentStep -= 1; statusMessage = null } else onNavigateBack()
                    }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Quay lại", tint = TextPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = CardDark)
            )
        },
        containerColor = BgDark
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // Thanh tiến trình Step
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                StepIndicator(step = 1, title = "Nội dung", active = currentStep >= 1)
                StepIndicator(step = 2, title = "Xem lại", active = currentStep >= 2)
                StepIndicator(step = 3, title = "Gửi đi", active = currentStep >= 3)
            }

            Spacer(modifier = Modifier.height(20.dp))

            if (statusMessage != null) {
                Surface(
                    color = AccentCyan.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = statusMessage ?: "",
                        color = AccentCyan,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            // GIAO DIỆN BƯỚC 1: NHẬP THÔNG TIN
            if (currentStep == 1) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = CardDark),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Bạn muốn tố giác về vấn đề gì?", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        Spacer(modifier = Modifier.height(6.dp))
                        listOf("Tham nhũng tài chính", "Quấy rối công sở", "Vi phạm an toàn thông tin", "Gian lận đấu thầu", "Khác").forEach { cat ->
                            // Cả dòng (chữ + nút) đều chọn được, đúng vai trò "radio" cho trình đọc màn hình
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .selectable(
                                        selected = (category == cat),
                                        onClick = { category = cat },
                                        role = androidx.compose.ui.semantics.Role.RadioButton
                                    )
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 4.dp)
                            ) {
                                RadioButton(
                                    selected = (category == cat),
                                    onClick = null,
                                    colors = RadioButtonDefaults.colors(selectedColor = AccentCyan)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(cat, fontSize = 14.sp, color = TextPrimary)
                            }
                        }

                        if (category == "Khác") {
                            Spacer(modifier = Modifier.height(4.dp))
                            OutlinedTextField(
                                value = customCategory,
                                onValueChange = { customCategory = it },
                                label = { Text("Vấn đề khác (không bắt buộc)") },
                                placeholder = { Text("Ví dụ: Bắt nạt nơi làm việc, an toàn lao động...") },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary
                                )
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text("Tiêu đề ngắn gọn") },
                            placeholder = { Text("VD: Chi khống tiền công tác phí quý 3") },
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            )
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedTextField(
                            value = description,
                            onValueChange = { description = it },
                            label = { Text("Mô tả chi tiết") },
                            placeholder = { Text("Sự việc gì, xảy ra khi nào, ở đâu, ai liên quan…") },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 4,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            )
                        )

                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            "Đính kèm bằng chứng (không bắt buộc)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "Ảnh, video, ghi âm hoặc tài liệu. Thông tin vị trí, thiết bị và tên tệp trong ảnh, video, ghi âm sẽ được tự động xóa trước khi gửi.",
                            fontSize = 11.sp,
                            color = TextSecondary,
                            lineHeight = 16.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    mediaPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                    )
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentCyan)
                            ) {
                                Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Ảnh/Video", fontSize = 11.sp)
                            }
                            OutlinedButton(
                                onClick = { filePickerLauncher.launch("audio/*") },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentGreen)
                            ) {
                                Icon(Icons.Outlined.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Ghi âm", fontSize = 11.sp)
                            }
                            OutlinedButton(
                                onClick = { filePickerLauncher.launch("*/*") },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentAmber)
                            ) {
                                Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Tài liệu", fontSize = 11.sp)
                            }
                        }

                        if (attachedFiles.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                "Đã chọn ${attachedFiles.size} tệp",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = AccentCyan
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                attachedFiles.forEach { fileItem ->
                                    Surface(
                                        color = BgDark,
                                        shape = RoundedCornerShape(8.dp),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, BorderDark),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(
                                                    when (fileItem.typeLabel) {
                                                        "Ảnh", "Video" -> Icons.Outlined.Image
                                                        "Ghi âm" -> Icons.Outlined.Mic
                                                        else -> Icons.Outlined.Description
                                                    },
                                                    contentDescription = fileItem.typeLabel,
                                                    tint = AccentCyan,
                                                    modifier = Modifier.padding(end = 8.dp).size(18.dp)
                                                )
                                                Column {
                                                    Text(
                                                        text = fileItem.name,
                                                        fontSize = 12.sp,
                                                        color = TextPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = "${fileItem.typeLabel} • ${formatFileSize(fileItem.size)}",
                                                        fontSize = 10.sp,
                                                        color = TextSecondary
                                                    )
                                                    if (fileItem.keepsHiddenInfo()) {
                                                        Text(
                                                            text = "Tệp này được gửi nguyên bản và có thể còn tên người soạn, ngày tạo. Nên xuất lại hoặc chụp ảnh tài liệu nếu lo ngại.",
                                                            fontSize = 10.sp,
                                                            color = Color(0xFFF59E0B),
                                                            lineHeight = 13.sp
                                                        )
                                                    }
                                                }
                                            }
                                            IconButton(
                                                onClick = { attachedFiles = attachedFiles.filter { it.uri != fileItem.uri } },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(Icons.Outlined.Close, contentDescription = "Bỏ tệp này", tint = Color(0xFFEF4444), modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Button(
                            onClick = {
                                if (title.isNotBlank() && description.isNotBlank()) {
                                    statusMessage = null
                                    currentStep = 2
                                } else {
                                    statusMessage = "Vui lòng nhập tiêu đề và mô tả chi tiết trước khi tiếp tục."
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentBlue, contentColor = Color.White)
                        ) {
                            Text("Tiếp tục", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // GIAO DIỆN BƯỚC 2: XEM LẠI
            if (currentStep == 2) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = CardDark),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Kiểm tra lại nội dung", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        Spacer(modifier = Modifier.height(12.dp))
                        ReviewRow("Vấn đề", effectiveCategory)
                        ReviewRow("Tiêu đề", title)
                        ReviewRow("Mô tả", description, maxLines = 4)
                        ReviewRow("Tệp đính kèm", if (attachedFiles.isEmpty()) "Không có" else "${attachedFiles.size} tệp")

                        Spacer(modifier = Modifier.height(12.dp))
                        HorizontalDivider(color = BorderDark)
                        Spacer(modifier = Modifier.height(12.dp))

                        Text("Thông tin của bạn được bảo vệ thế nào?", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        Spacer(modifier = Modifier.height(8.dp))
                        PrivacyPoint(Icons.Outlined.VisibilityOff, "Không ai biết bạn là người gửi — kể cả Ban Thanh tra và Quản trị viên.")
                        PrivacyPoint(Icons.Outlined.Lock, "Nội dung được khóa ngay trên điện thoại, chỉ Ban Thanh tra mở được.")
                        PrivacyPoint(Icons.Outlined.LocationOff, "Vị trí, thông tin thiết bị và tên tệp gốc của ảnh, video, ghi âm được xóa trước khi gửi.")

                        Spacer(modifier = Modifier.height(20.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { currentStep = 1 },
                                modifier = Modifier.weight(1f)
                            ) { Text("Sửa lại") }
                            Button(
                                onClick = { currentStep = 3 },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = AccentBlue, contentColor = Color.White)
                            ) {
                                Text("Tiếp tục", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            // GIAO DIỆN BƯỚC 3: GỬI (ký mù + nộp ẩn danh chạy ngầm)
            if (currentStep == 3) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = CardDark),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(if (isProcessing) "Đang gửi…" else "Sẵn sàng gửi", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Ứng dụng sẽ xác nhận bạn là nhân viên hợp lệ rồi gửi tố giác đi dưới dạng ẩn danh. " +
                                "Hệ thống chỉ biết có một nhân viên đã gửi, không biết đó là ai.\n\n" +
                                "Sau khi xác nhận (vài giây), hồ sơ tự gửi đi trong khoảng 1 phút, thời điểm được làm lệch ngẫu nhiên để bảo vệ danh tính. " +
                                "Bạn không cần ở lại màn hình này.\n\n" +
                                "Mỗi tuần bạn được gửi tối đa 5 tố giác. Theo dõi tiến độ trong mục \"Hồ sơ\" ở thanh dưới cùng.",
                            fontSize = 13.sp,
                            color = TextSecondary,
                            lineHeight = 19.sp
                        )

                        Spacer(modifier = Modifier.height(20.dp))

                        Button(
                            onClick = {
                                scope.launch {
                                    isProcessing = true     
                                    // gọi hàm và truyền tham số 
                                    executeFullWhistleblowerFlow(  
                                        context = context,
                                        token = token,  // jwt 
                                        category = effectiveCategory,  // loại sai phạm 
                                        title = title,  // tiêu đề 
                                        description = description,   // nội dung 
                                        attachedFiles = attachedFiles, // ảnh , tệp đi kèm 
                                        onStatus = { statusMessage = it },  
                                        onQueued = { caseToken ->
                                            isProcessing = false
                                            AppMessages.success("Đã xác nhận. Hồ sơ sẽ tự gửi trong khoảng 1 phút, bạn có thể dùng ứng dụng bình thường.")
                                            onSubmissionSuccess(caseToken)
                                        }
                                    )
                                    isProcessing = false
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentGreen, contentColor = Color.White),
                            enabled = !isProcessing
                        ) {
                            if (isProcessing) {
                                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(24.dp))
                            } else {
                                Text("Gửi tố giác", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewRow(label: String, value: String, maxLines: Int = 2) {
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Text(label, fontSize = 11.sp, color = TextSecondary)
        Text(value, fontSize = 13.sp, color = TextPrimary, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PrivacyPoint(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(vertical = 4.dp)) {
        Icon(icon, contentDescription = null, tint = AccentGreen, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(10.dp))
        Text(text, fontSize = 12.sp, color = TextSecondary, lineHeight = 17.sp)
    }
}

@Composable
fun StepIndicator(step: Int, title: String, active: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(
            color = if (active) AccentCyan else BorderDark,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.size(24.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = "$step",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (active) Color.White else TextSecondary
                )
            }
        }
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = title,
            fontSize = 11.sp,
            color = if (active) TextPrimary else TextSecondary,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
        )
    }
}
