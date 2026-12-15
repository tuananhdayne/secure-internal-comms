package com.atbm.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atbm.app.data.api.AckStatus
import com.atbm.app.data.api.AttachmentItem
import com.atbm.app.data.api.CommentItem
import com.atbm.app.data.api.CreateCommentRequest
import com.atbm.app.data.api.CreatePostRequest
import com.atbm.app.data.api.NetworkClient
import com.atbm.app.data.api.PostItem
import com.atbm.app.data.api.PostReasonRequest
import com.atbm.app.domain.notification.CaseNotificationManager
import com.atbm.app.ui.components.AppMessages
import com.atbm.app.ui.components.DisplayText
import com.atbm.app.ui.components.DynamicWatermarkBox
import com.atbm.app.ui.components.fileName
import com.atbm.app.ui.components.readUploadPart
import com.atbm.app.ui.components.rememberAttachmentSaver
import com.atbm.app.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Vai trò được API cho phép ghim bài. */
private val PIN_ROLES = setOf("BOARD_DIRECTOR", "SYSTEM_ADMIN")

private const val CHAT_UNREAD_REFRESH_MS = 10_000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewsfeedScreen(
    token: String,
    employeeCode: String,
    role: String,
    onNavigateToWhistleblower: () -> Unit,
    onNavigateToVault: () -> Unit,
    onNavigateToChat: () -> Unit,
    onChangePassword: () -> Unit,
    onLogout: () -> Unit
) {
    val context = LocalContext.current
    val bearer = "Bearer $token"
    var posts by remember { mutableStateOf<List<PostItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var unreadVaultCount by remember { mutableStateOf(0) }
    var commentDrafts by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    var postPendingDelete by remember { mutableStateOf<PostItem?>(null) }
    var postPendingReport by remember { mutableStateOf<PostItem?>(null) }
    var reportReason by remember { mutableStateOf("") }
    var departments by remember { mutableStateOf<List<String>>(emptyList()) }
    var ackStatus by remember { mutableStateOf<AckStatus?>(null) }
    val saveAttachment = rememberAttachmentSaver(token)
    val scope = rememberCoroutineScope()

    suspend fun loadPosts() {
        try {
            val response = NetworkClient.identifiedApi.getPosts(bearer)
            if (response.isSuccessful) {
                posts = response.body().orEmpty()
                errorMessage = null
            } else {
                errorMessage = "Không thể tải bảng tin: ${response.code()}"
            }
        } catch (e: Exception) {
            errorMessage = DisplayText.networkError(e)
        } finally {
            isLoading = false
        }
    }

    fun submitComment(postId: Int) {
        val content = commentDrafts[postId].orEmpty().trim()
        if (content.isEmpty()) return
        scope.launch {
            try {
                val response = NetworkClient.identifiedApi.addComment(bearer, postId, CreateCommentRequest(content))
                if (response.isSuccessful) {
                    commentDrafts = commentDrafts - postId
                    loadPosts()
                    AppMessages.success("Đã gửi bình luận.")
                } else {
                    errorMessage = "Không gửi được bình luận: ${response.code()}"
                }
            } catch (e: Exception) {
                errorMessage = DisplayText.networkError(e)
            }
        }
    }

    fun submitPost(request: CreatePostRequest, files: List<Uri>, onPosted: () -> Unit) {
        scope.launch {
            try {
                val response = NetworkClient.identifiedApi.createPost(bearer, request)
                val created = response.body()
                if (response.isSuccessful && created != null) {
                    var failed = 0
                    for (uri in files) {
                        val part = readUploadPart(context, uri)
                        if (part == null || !NetworkClient.commsApi.uploadPostFile(bearer, created.id, part).isSuccessful) failed++
                    }
                    onPosted()
                    loadPosts()
                    if (failed > 0) AppMessages.error("Đã đăng bài nhưng $failed tệp không tải lên được (sai loại hoặc quá 10 MB).")
                    else AppMessages.success(if (request.isAnonymous) "Đã đăng bài ẩn danh." else "Đã đăng bài.")
                } else {
                    errorMessage = "Không đăng được bài: ${response.code()}"
                }
            } catch (e: Exception) {
                errorMessage = DisplayText.networkError(e)
            }
        }
    }

    fun deletePost(postId: Int) {
        scope.launch {
            try {
                val response = NetworkClient.identifiedApi.deletePost(bearer, postId)
                if (response.isSuccessful) {
                    loadPosts()
                    AppMessages.success("Đã xóa bài viết.")
                } else errorMessage = "Không xóa được bài: ${response.code()}"
            } catch (e: Exception) {
                errorMessage = DisplayText.networkError(e)
            }
        }
    }

    postPendingDelete?.let { post ->
        AlertDialog(
            onDismissRequest = { postPendingDelete = null },
            title = { Text("Xóa bài viết?", fontSize = 16.sp) },
            text = { Text("\"${post.title}\" và các bình luận sẽ bị xóa, không khôi phục được.") },
            confirmButton = {
                Button(onClick = {
                    postPendingDelete = null
                    deletePost(post.id)
                }) { Text("Xóa") }
            },
            dismissButton = { TextButton(onClick = { postPendingDelete = null }) { Text("Hủy") } }
        )
    }

    fun reportPost(postId: Int, reason: String) {
        scope.launch {
            try {
                val response = NetworkClient.identifiedApi.reportPost(bearer, postId, PostReasonRequest(reason))
                if (response.isSuccessful) AppMessages.success("Đã gửi báo cáo. Cảm ơn bạn đã phản ánh.")
                else errorMessage = "Không báo cáo được: ${response.code()}"
            } catch (e: Exception) {
                errorMessage = DisplayText.networkError(e)
            }
        }
    }

    postPendingReport?.let { post ->
        AlertDialog(
            onDismissRequest = { postPendingReport = null },
            title = { Text("Báo cáo bài viết", fontSize = 16.sp) },
            text = {
                OutlinedTextField(
                    value = reportReason,
                    onValueChange = { reportReason = it },
                    label = { Text("Lý do (tối thiểu 5 ký tự)") }
                )
            },
            confirmButton = {
                Button(enabled = reportReason.trim().length >= 5, onClick = {
                    reportPost(post.id, reportReason.trim())
                    postPendingReport = null
                    reportReason = ""
                }) { Text("Gửi") }
            },
            dismissButton = { TextButton(onClick = { postPendingReport = null }) { Text("Hủy") } }
        )
    }

    fun acknowledge(postId: Int) {
        scope.launch {
            try {
                if (NetworkClient.commsApi.acknowledge(bearer, postId).isSuccessful) {
                    loadPosts()
                    AppMessages.success("Đã xác nhận đã đọc.")
                } else errorMessage = "Không xác nhận được, vui lòng thử lại."
            } catch (e: Exception) {
                errorMessage = DisplayText.networkError(e)
            }
        }
    }

    fun showAckStatus(postId: Int) {
        scope.launch {
            try {
                ackStatus = NetworkClient.commsApi.getAckStatus(bearer, postId).body()
            } catch (e: Exception) {
                errorMessage = DisplayText.networkError(e)
            }
        }
    }

    ackStatus?.let { status ->
        AlertDialog(
            onDismissRequest = { ackStatus = null },
            title = { Text("Đã đọc ${status.acknowledged.size}/${status.acknowledged.size + status.pending.size}", fontSize = 16.sp) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(status.acknowledged) { Text("✅ $it", fontSize = 13.sp) }
                    items(status.pending) { Text("⏳ $it", fontSize = 13.sp, color = TextSecondary) }
                }
            },
            confirmButton = { TextButton(onClick = { ackStatus = null }) { Text("Đóng") } }
        )
    }

    LaunchedEffect(Unit) {
        loadPosts()
        try {
            val profileDepartment = NetworkClient.commsApi.getProfile(bearer).body()?.department
            val all = NetworkClient.commsApi.getDepartments(bearer).body().orEmpty()
            // Người không có quyền ghim chỉ chọn được phòng của mình.
            departments = if (role in PIN_ROLES) all else listOfNotNull(profileDepartment)
        } catch (_: Exception) {}
        try {
            unreadVaultCount = CaseNotificationManager.checkCaseUpdates(context)
        } catch (_: Exception) {}
    }

    // Số tin nhắn chưa đọc trên tab "Trò chuyện" (cập nhật định kỳ khi đang ở Bảng tin).
    var unreadChatCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            try {
                NetworkClient.chatApi.getUnreadCount(bearer).body()?.let { unreadChatCount = it.count }
            } catch (_: Exception) {}
            delay(CHAT_UNREAD_REFRESH_MS)
        }
    }

    DynamicWatermarkBox(
        employeeCode = employeeCode,
        fullName = "Nhân viên $employeeCode"
    ) {
        Scaffold(
            containerColor = BgDark,
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("Truyền thông nội bộ", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                            Text("$employeeCode · ${DisplayText.role(role)}", fontSize = 11.sp, color = TextSecondary)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = CardDark),
                    actions = {
                        TextButton(onClick = onChangePassword) { Text("Mật khẩu") }
                        TextButton(onClick = onLogout) { Text("Đăng xuất", color = AccentRed) }
                    }
                )
            },
            bottomBar = {
                NavigationBar(containerColor = CardDark) {
                    MainTab("📰", "Bảng tin", selected = true, onClick = { scope.launch { loadPosts() } })
                    MainTab("💬", "Trò chuyện", selected = false, onClick = onNavigateToChat, badge = unreadChatCount)
                    MainTab("🛡️", "Góp ý", selected = false, onClick = onNavigateToWhistleblower)
                    val vaultLabel = if (unreadVaultCount > 0) "Hồ sơ ($unreadVaultCount)" else "Hồ sơ"
                    MainTab("🗄️", vaultLabel, selected = false, onClick = onNavigateToVault)
                }
            }
        ) { padding ->
            if (isLoading) {
                Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
                return@Scaffold
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                errorMessage?.let { message ->
                    item {
                        Text(message, color = AccentRed, fontSize = 13.sp)
                        TextButton(onClick = { scope.launch { loadPosts() } }) { Text("Thử lại") }
                    }
                }
                if (unreadVaultCount > 0) {
                    item {
                        // Thẻ thông tin trung tính (không đỏ như báo lỗi, không nói rõ "góp ý được phản hồi"
                        // để người đứng cạnh nhìn màn hình không biết chủ máy đã gửi gì).
                        Surface(
                            color = MineBubble,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().clickable(onClick = onNavigateToVault)
                        ) {
                            Text(
                                "🔔 Có $unreadVaultCount cập nhật mới trong mục Hồ sơ. Nhấn để xem.",
                                color = AccentBlue,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
                item { PostComposer(canPin = role in PIN_ROLES, departments = departments, onSubmit = ::submitPost) }
                items(posts, key = { it.id }) { post ->
                    PostCard(
                        post = post,
                        commentDraft = commentDrafts[post.id].orEmpty(),
                        onCommentDraftChange = { commentDrafts = commentDrafts + (post.id to it) },
                        onSubmitComment = { submitComment(post.id) },
                        onDelete = { postPendingDelete = post },
                        onReport = { postPendingReport = post },
                        canSeeReaders = post.isMine || role in PIN_ROLES,
                        onSaveAttachment = saveAttachment,
                        onAcknowledge = { acknowledge(post.id) },
                        onShowReaders = { showAckStatus(post.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun RowScope.MainTab(icon: String, label: String, selected: Boolean, onClick: () -> Unit, badge: Int = 0) {
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        icon = {
            BadgedBox(badge = {
                if (badge > 0) Badge(containerColor = AccentRed) { Text(if (badge > 99) "99+" else "$badge") }
            }) { Text(icon, fontSize = 18.sp) }
        },
        label = { Text(label, fontSize = 11.sp) }
    )
}

@Composable
private fun Avatar(name: String, size: Int = 40, color: Color = AccentBlue) {
    Box(
        modifier = Modifier.size(size.dp).background(color, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        val initial = name.trim().split(" ").last().take(1)
        Text(initial, color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size / 2.4).sp)
    }
}

@Composable
private fun PostComposer(
    canPin: Boolean,
    departments: List<String>,
    onSubmit: (CreatePostRequest, List<Uri>, () -> Unit) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var isPinned by remember { mutableStateOf(false) }
    var isAnonymous by remember { mutableStateOf(false) }
    var requiresAck by remember { mutableStateOf(false) }
    var selectedDepartments by remember { mutableStateOf<Set<String>>(emptySet()) }
    var files by remember { mutableStateOf<List<Uri>>(emptyList()) }
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        files = (files + uris).distinct().take(5)
    }

    Card(colors = CardDefaults.cardColors(containerColor = CardDark)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                placeholder = { Text("Tiêu đề bài viết") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = content,
                onValueChange = { content = it },
                placeholder = { Text("Bạn muốn chia sẻ điều gì?") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth()
            )
            if (!isAnonymous) {
                Text("Gửi tới (không chọn = toàn công ty)", fontSize = 12.sp, color = TextSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    departments.forEach { department ->
                        FilterChip(
                            selected = department in selectedDepartments,
                            onClick = {
                                selectedDepartments = if (department in selectedDepartments) selectedDepartments - department
                                else selectedDepartments + department
                            },
                            label = { Text(department, fontSize = 12.sp) }
                        )
                    }
                }
                TextButton(onClick = { picker.launch("*/*") }) { Text("📎 Đính kèm tệp (PDF, ảnh, Office, TXT)") }
                files.forEach { uri ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(fileName(context, uri), fontSize = 12.sp, color = TextPrimary, modifier = Modifier.weight(1f))
                        TextButton(onClick = { files = files - uri }) { Text("Bỏ") }
                    }
                }
                if (canPin) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = requiresAck, onCheckedChange = { requiresAck = it })
                        Text("Yêu cầu xác nhận đã đọc", fontSize = 13.sp, color = TextPrimary)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = isAnonymous, onCheckedChange = { isAnonymous = it })
                Text("  Đăng ẩn danh", fontSize = 13.sp, color = TextPrimary)
            }
            if (isAnonymous) {
                Text(
                    "Mọi người không thấy tên bạn. Bạn sẽ không tự xóa được bài này. " +
                        "Nếu vi phạm, lãnh đạo và thanh tra cùng đồng ý có thể mở danh tính.",
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (canPin && !isAnonymous) {
                    Checkbox(checked = isPinned, onCheckedChange = { isPinned = it })
                    Text("Ghim lên đầu", fontSize = 13.sp, color = TextPrimary)
                }
                Spacer(modifier = Modifier.weight(1f))
                Button(
                    enabled = title.isNotBlank() && content.isNotBlank(),
                    onClick = {
                        val request = CreatePostRequest(
                            title = title.trim(),
                            content = content.trim(),
                            isPinned = isPinned && !isAnonymous,
                            isAnonymous = isAnonymous,
                            audienceDepartments = if (isAnonymous) emptyList() else selectedDepartments.toList(),
                            requiresAck = requiresAck && !isAnonymous
                        )
                        onSubmit(request, if (isAnonymous) emptyList() else files) {
                            title = ""
                            content = ""
                            isPinned = false
                            isAnonymous = false
                            requiresAck = false
                            selectedDepartments = emptySet()
                            files = emptyList()
                        }
                    }
                ) { Text("Đăng bài") }
            }
        }
    }
}

@Composable
private fun PostCard(
    post: PostItem,
    commentDraft: String,
    onCommentDraftChange: (String) -> Unit,
    onSubmitComment: () -> Unit,
    onDelete: () -> Unit,
    onReport: () -> Unit,
    canSeeReaders: Boolean,
    onSaveAttachment: (AttachmentItem) -> Unit,
    onAcknowledge: () -> Unit,
    onShowReaders: () -> Unit
) {
    val authorName = post.authorName ?: "Hệ thống"
    val comments = post.comments.orEmpty()

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = CardDark),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(authorName)
                Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(authorName, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
                    Text(DisplayText.serverDateTime(post.createdAt), fontSize = 11.sp, color = TextSecondary)
                }
                if (post.isPinned) {
                    Text("📌 Đã ghim", color = AccentAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                if (post.canDelete) {
                    TextButton(onClick = onDelete) { Text("Xóa", color = AccentRed, fontSize = 12.sp) }
                }
                TextButton(onClick = onReport) { Text("Báo cáo", color = TextSecondary, fontSize = 12.sp) }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(post.title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            Spacer(modifier = Modifier.height(4.dp))
            Text(post.content, fontSize = 14.sp, color = TextPrimary)
            val audience = post.audienceDepartments.orEmpty()
            if (audience.isNotEmpty()) {
                Text("Gửi tới: ${audience.joinToString()}", fontSize = 12.sp, color = TextSecondary)
            }
            post.attachments.orEmpty().forEach { attachment ->
                TextButton(onClick = { onSaveAttachment(attachment) }) { Text("📎 ${attachment.filename}", fontSize = 13.sp) }
            }
            if (post.requiresAck) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (post.isMine) Text("Yêu cầu xác nhận đã đọc", fontSize = 12.sp, color = AccentAmber)
                    else if (post.acknowledged) Text("✅ Bạn đã xác nhận đọc", fontSize = 12.sp, color = AccentGreen)
                    else Button(onClick = onAcknowledge) { Text("Tôi đã đọc") }
                    if (canSeeReaders) TextButton(onClick = onShowReaders) { Text("Ai đã đọc?") }
                }
            }

            HorizontalDivider(color = BorderDark, modifier = Modifier.padding(vertical = 10.dp))
            Text("${comments.size} bình luận", fontSize = 12.sp, color = TextSecondary, fontWeight = FontWeight.Bold)
            comments.forEach { CommentRow(it) }

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                OutlinedTextField(
                    value = commentDraft,
                    onValueChange = onCommentDraftChange,
                    placeholder = { Text("Viết bình luận...", fontSize = 13.sp) },
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.weight(1f)
                )
                TextButton(enabled = commentDraft.isNotBlank(), onClick = onSubmitComment) { Text("Gửi") }
            }
        }
    }
}

@Composable
private fun CommentRow(comment: CommentItem) {
    Row(modifier = Modifier.padding(top = 8.dp)) {
        Avatar(comment.authorName, size = 28, color = TextSecondary)
        Column(
            modifier = Modifier
                .padding(start = 8.dp)
                .background(BgDark, RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(comment.authorName, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            Text(comment.content, fontSize = 13.sp, color = TextPrimary)
        }
    }
}
