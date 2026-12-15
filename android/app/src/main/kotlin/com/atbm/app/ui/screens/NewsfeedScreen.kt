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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.TheaterComedy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.atbm.app.ui.components.AvatarKind
import com.atbm.app.ui.components.PersonAvatar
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
    onLogout: () -> Unit,
    onVaultUpdates: (Int) -> Unit = {},
    bottomBar: @Composable () -> Unit = {}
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
    var composerOpen by remember { mutableStateOf(false) }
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
                    items(status.acknowledged) { name ->
                        Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.TaskAlt, null, tint = AccentGreen, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(name, fontSize = 14.sp)
                        }
                    }
                    items(status.pending) { name ->
                        Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Schedule, null, tint = TextSecondary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(name, fontSize = 14.sp, color = TextSecondary)
                        }
                    }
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
            onVaultUpdates(unreadVaultCount)
        } catch (_: Exception) {}
    }

    DynamicWatermarkBox(
        employeeCode = employeeCode,
        fullName = "Nhân viên $employeeCode"
    ) {
        Scaffold(
            containerColor = FeedBackground,
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("Bảng tin", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                            Text("$employeeCode · ${DisplayText.role(role)}", fontSize = 12.sp, color = TextSecondary)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = CardDark),
                    actions = {
                        AccountMenu(employeeCode = employeeCode, onChangePassword = onChangePassword, onLogout = onLogout)
                    }
                )
            },
            bottomBar = bottomBar
        ) { padding ->
            if (isLoading) {
                Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.align(Alignment.Center))
                }
                return@Scaffold
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                errorMessage?.let { message ->
                    item {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                                .background(AccentRed.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(message, color = AccentRed, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = { scope.launch { loadPosts() } }) { Text("Thử lại") }
                        }
                    }
                }
                if (unreadVaultCount > 0) {
                    item {
                        // Thẻ thông tin trung tính (không đỏ như báo lỗi, không nói rõ "góp ý được phản hồi"
                        // để người đứng cạnh nhìn màn hình không biết chủ máy đã gửi gì).
                        Surface(
                            color = MineBubble,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).clickable(onClick = onNavigateToVault)
                        ) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.NotificationsActive, null, tint = AccentBlue, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    "Có $unreadVaultCount cập nhật mới trong mục Hồ sơ",
                                    color = AccentBlue, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = AccentBlue)
                            }
                        }
                    }
                }
                item {
                    if (composerOpen) {
                        PostComposer(
                            canPin = role in PIN_ROLES,
                            departments = departments,
                            onCancel = { composerOpen = false },
                            onSubmit = { request, files, done ->
                                submitPost(request, files) { done(); composerOpen = false }
                            }
                        )
                    } else {
                        ComposerPrompt(employeeCode = employeeCode, onClick = { composerOpen = true })
                    }
                }
                if (posts.isEmpty() && errorMessage == null) {
                    item {
                        Column(
                            Modifier.fillMaxWidth().padding(40.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Outlined.Newspaper, null, tint = BorderDark, modifier = Modifier.size(56.dp))
                            Spacer(Modifier.height(8.dp))
                            Text("Chưa có bài viết nào", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                            Text("Thông báo của công ty và phòng ban sẽ hiện ở đây.", color = TextSecondary, fontSize = 13.sp)
                        }
                    }
                }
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

private val FeedBackground = Color(0xFFF1F4F8)

/** Tên hiển thị của bài/bình luận ẩn danh (trùng `ANONYMOUS_NAME` phía máy chủ). */
private const val ANONYMOUS_AUTHOR = "Ẩn danh"

@Composable
private fun AccountMenu(employeeCode: String, onChangePassword: () -> Unit, onLogout: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            PersonAvatar(employeeCode, size = 34.dp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = CardDark) {
            DropdownMenuItem(
                text = { Text("Đổi mật khẩu") },
                leadingIcon = { Icon(Icons.Outlined.Key, null) },
                onClick = { open = false; onChangePassword() }
            )
            DropdownMenuItem(
                text = { Text("Đăng xuất", color = AccentRed) },
                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Logout, null, tint = AccentRed) },
                onClick = { open = false; onLogout() }
            )
        }
    }
}

enum class MainTabId { FEED, CHAT, REPORT, VAULT }

/**
 * Thanh điều hướng chính. Huy hiệu "Hồ sơ" chỉ là một chấm (không số) cho trung tính:
 * người đứng cạnh không biết chủ máy có bao nhiêu hồ sơ tố giác.
 */
@Composable
fun MainNavigationBar(
    current: MainTabId,
    unreadChat: Int,
    vaultHasUpdate: Boolean,
    onFeed: () -> Unit,
    onChat: () -> Unit,
    onReport: () -> Unit,
    onVault: () -> Unit,
    chatHasDot: Boolean = false,
) {
    NavigationBar(containerColor = CardDark, tonalElevation = 0.dp) {
        MainTab(Icons.Outlined.Newspaper, Icons.Filled.Newspaper, "Bảng tin", current == MainTabId.FEED, onFeed)
        MainTab(Icons.Outlined.Forum, Icons.Filled.Forum, "Trò chuyện", current == MainTabId.CHAT, onChat, badge = unreadChat, dot = chatHasDot)
        MainTab(Icons.Outlined.Shield, Icons.Filled.Shield, "Góp ý", current == MainTabId.REPORT, onReport)
        MainTab(Icons.Outlined.Inventory2, Icons.Filled.Inventory2, "Hồ sơ", current == MainTabId.VAULT, onVault, dot = vaultHasUpdate)
    }
}

@Composable
private fun RowScope.MainTab(
    icon: ImageVector, selectedIcon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit,
    badge: Int = 0, dot: Boolean = false,
) {
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        icon = {
            BadgedBox(badge = {
                when {
                    badge > 0 -> Badge(containerColor = AccentRed) { Text(if (badge > 99) "99+" else "$badge") }
                    dot -> Badge(containerColor = AccentRed)
                }
            }) { Icon(if (selected) selectedIcon else icon, contentDescription = null) }
        },
        label = { Text(label, fontSize = 12.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) },
        colors = NavigationBarItemDefaults.colors(
            selectedIconColor = AccentBlue,
            selectedTextColor = AccentBlue,
            indicatorColor = AccentBlue.copy(alpha = 0.10f),
            unselectedIconColor = TextSecondary,
            unselectedTextColor = TextSecondary
        )
    )
}

@Composable
private fun ComposerPrompt(employeeCode: String, onClick: () -> Unit) {
    Surface(
        color = CardDark,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        onClick = onClick
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            PersonAvatar(employeeCode, size = 38.dp)
            Spacer(Modifier.width(12.dp))
            Surface(color = Color(0xFFF1F5F9), shape = RoundedCornerShape(20.dp), modifier = Modifier.weight(1f)) {
                Text(
                    "Chia sẻ thông báo hoặc ý kiến…",
                    color = TextSecondary, fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)
                )
            }
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Outlined.AttachFile, null, tint = TextSecondary)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PostComposer(
    canPin: Boolean,
    departments: List<String>,
    onCancel: () -> Unit,
    onSubmit: (CreatePostRequest, List<Uri>, () -> Unit) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var isPinned by remember { mutableStateOf(false) }
    var isAnonymous by remember { mutableStateOf(false) }
    var requiresAck by remember { mutableStateOf(false) }
    var selectedDepartments by remember { mutableStateOf<Set<String>>(emptySet()) }
    var files by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var submitting by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        files = (files + uris).distinct().take(5)
    }
    val fieldColors = TextFieldDefaults.colors(
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
    )

    Surface(color = CardDark, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Column(modifier = Modifier.padding(vertical = 8.dp)) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Bài viết mới", fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = TextPrimary, modifier = Modifier.weight(1f))
                IconButton(onClick = onCancel) { Icon(Icons.Outlined.Close, contentDescription = "Đóng", tint = TextSecondary) }
            }
            TextField(
                value = title,
                onValueChange = { title = it },
                placeholder = { Text("Tiêu đề", fontWeight = FontWeight.SemiBold) },
                textStyle = LocalTextStyle.current.copy(fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
                singleLine = true,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
            TextField(
                value = content,
                onValueChange = { content = it },
                placeholder = { Text("Nội dung bạn muốn chia sẻ…") },
                minLines = 4,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
            if (files.isNotEmpty() && !isAnonymous) {
                FlowRow(
                    Modifier.padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    files.forEach { uri ->
                        InputChip(
                            selected = false,
                            onClick = { files = files - uri },
                            label = { Text(fileName(context, uri), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = { Icon(Icons.Outlined.Description, null, modifier = Modifier.size(16.dp)) },
                            trailingIcon = { Icon(Icons.Outlined.Close, contentDescription = "Bỏ tệp", modifier = Modifier.size(16.dp)) }
                        )
                    }
                }
            }
            HorizontalDivider(color = BorderDark, modifier = Modifier.padding(vertical = 6.dp))
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!isAnonymous && departments.isNotEmpty()) {
                    Text(
                        if (selectedDepartments.isEmpty()) "Người nhận: toàn công ty" else "Người nhận: ${selectedDepartments.size} phòng ban",
                        fontSize = 12.sp, color = TextSecondary, fontWeight = FontWeight.Medium
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                }
                OptionRow(
                    icon = Icons.Outlined.TheaterComedy,
                    label = "Đăng ẩn danh",
                    checked = isAnonymous,
                    onChange = { isAnonymous = it }
                )
                if (isAnonymous) {
                    Text(
                        "Mọi người không thấy tên bạn và bạn sẽ không tự xóa được bài này. " +
                            "Chỉ khi bài vi phạm, Ban Giám đốc và Ban Thanh tra cùng đồng ý mới mở được danh tính. Bài ẩn danh không kèm tệp.",
                        fontSize = 12.sp, color = AccentAmber, lineHeight = 16.sp
                    )
                }
                if (canPin && !isAnonymous) {
                    OptionRow(Icons.Outlined.PushPin, "Ghim lên đầu bảng tin", isPinned) { isPinned = it }
                    OptionRow(Icons.Outlined.TaskAlt, "Yêu cầu xác nhận đã đọc", requiresAck) { requiresAck = it }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!isAnonymous) {
                    TextButton(onClick = { picker.launch("*/*") }) {
                        Icon(Icons.Outlined.AttachFile, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Đính kèm")
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                Button(
                    enabled = title.isNotBlank() && content.isNotBlank() && !submitting,
                    onClick = {
                        submitting = true
                        val request = CreatePostRequest(
                            title = title.trim(),
                            content = content.trim(),
                            isPinned = isPinned && !isAnonymous,
                            isAnonymous = isAnonymous,
                            audienceDepartments = if (isAnonymous) emptyList() else selectedDepartments.toList(),
                            requiresAck = requiresAck && !isAnonymous
                        )
                        onSubmit(request, if (isAnonymous) emptyList() else files) {
                            submitting = false
                            title = ""
                            content = ""
                            isPinned = false
                            isAnonymous = false
                            requiresAck = false
                            selectedDepartments = emptySet()
                            files = emptyList()
                        }
                    },
                    modifier = Modifier.padding(end = 8.dp)
                ) { Text(if (isAnonymous) "Đăng ẩn danh" else "Đăng bài") }
            }
        }
    }
}

@Composable
private fun OptionRow(icon: ImageVector, label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = if (checked) AccentBlue else TextSecondary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, fontSize = 14.sp, color = TextPrimary, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Bài dài hơn số dòng này thì thu gọn, có nút "Xem thêm". */
private const val COLLAPSED_LINES = 6

/** Số bình luận mới nhất hiện sẵn; muốn xem hết thì bấm "Xem tất cả". */
private const val PREVIEW_COMMENTS = 2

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
    val anonymous = authorName == ANONYMOUS_AUTHOR
    val comments = post.comments.orEmpty()
    var expanded by remember { mutableStateOf(false) }
    var overflowing by remember { mutableStateOf(false) }
    var showAllComments by remember { mutableStateOf(false) }
    var commenting by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }

    Surface(color = CardDark, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Column(modifier = Modifier.padding(top = 14.dp, bottom = 4.dp)) {
            if (post.isPinned) {
                Row(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.PushPin, null, tint = AccentAmber, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Đã ghim", color = AccentAmber, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                PersonAvatar(authorName, size = 42.dp, kind = if (anonymous) AvatarKind.ANONYMOUS else AvatarKind.PERSON)
                Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(authorName, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = TextPrimary)
                    val audience = post.audienceDepartments.orEmpty()
                    Text(
                        DisplayText.serverDateTime(post.createdAt) +
                            (if (audience.isEmpty()) " · Toàn công ty" else " · ${audience.joinToString()}"),
                        fontSize = 12.sp, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "Tùy chọn bài viết", tint = TextSecondary)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = CardDark) {
                        if (!post.isMine) DropdownMenuItem(
                            text = { Text("Báo cáo bài viết") },
                            leadingIcon = { Icon(Icons.Outlined.Flag, null) },
                            onClick = { menuOpen = false; onReport() }
                        )
                        if (post.canDelete) DropdownMenuItem(
                            text = { Text("Xóa bài viết", color = AccentRed) },
                            leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null, tint = AccentRed) },
                            onClick = { menuOpen = false; onDelete() }
                        )
                        if (post.isMine && !post.canDelete) DropdownMenuItem(
                            text = { Text("Không có thao tác", color = TextSecondary) },
                            enabled = false,
                            onClick = {}
                        )
                    }
                }
            }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(post.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary, lineHeight = 23.sp)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    post.content, fontSize = 15.sp, color = TextPrimary, lineHeight = 22.sp,
                    maxLines = if (expanded) Int.MAX_VALUE else COLLAPSED_LINES,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { if (!expanded) overflowing = it.hasVisualOverflow }
                )
                if (overflowing || expanded) {
                    Text(
                        if (expanded) "Thu gọn" else "Xem thêm",
                        color = AccentBlue, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 4.dp).clickable { expanded = !expanded }
                    )
                }
                post.attachments.orEmpty().forEach { attachment ->
                    Row(
                        Modifier.padding(top = 8.dp).fillMaxWidth()
                            .background(Color(0xFFF1F5F9), RoundedCornerShape(10.dp))
                            .clickable { onSaveAttachment(attachment) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.Description, null, tint = AccentBlue, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(attachment.filename, fontSize = 14.sp, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(DisplayText.fileSize(attachment.size), fontSize = 12.sp, color = TextSecondary)
                        }
                        Icon(Icons.Outlined.Download, contentDescription = "Tải về", tint = TextSecondary)
                    }
                }
                if (post.requiresAck) {
                    Row(
                        Modifier.padding(top = 10.dp).fillMaxWidth()
                            .background(AccentAmber.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
                            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        when {
                            post.isMine -> Text("Bài này yêu cầu xác nhận đã đọc", fontSize = 13.sp, color = AccentAmber, modifier = Modifier.weight(1f))
                            post.acknowledged -> {
                                Icon(Icons.Outlined.TaskAlt, null, tint = AccentGreen, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Bạn đã xác nhận đọc", fontSize = 13.sp, color = AccentGreen, modifier = Modifier.weight(1f))
                            }
                            else -> {
                                Text("Vui lòng xác nhận bạn đã đọc", fontSize = 13.sp, color = AccentAmber, modifier = Modifier.weight(1f))
                                FilledTonalButton(onClick = onAcknowledge) { Text("Tôi đã đọc") }
                            }
                        }
                        if (canSeeReaders) TextButton(onClick = onShowReaders) { Text("Ai đã đọc?") }
                    }
                }
            }
            HorizontalDivider(color = BorderDark, modifier = Modifier.padding(horizontal = 16.dp))
            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { commenting = !commenting }) {
                    Icon(Icons.Outlined.ChatBubbleOutline, null, tint = TextSecondary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (comments.isEmpty()) "Bình luận" else "${comments.size} bình luận", color = TextSecondary)
                }
            }
            if (comments.isNotEmpty()) {
                val shown = if (showAllComments) comments else comments.takeLast(PREVIEW_COMMENTS)
                Column(Modifier.padding(horizontal = 16.dp)) {
                    if (comments.size > shown.size) {
                        Text(
                            "Xem tất cả ${comments.size} bình luận",
                            color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.clickable { showAllComments = true }.padding(vertical = 4.dp)
                        )
                    }
                    shown.forEach { CommentRow(it) }
                }
            }
            if (commenting || commentDraft.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
                ) {
                    TextField(
                        value = commentDraft,
                        onValueChange = onCommentDraftChange,
                        placeholder = { Text("Viết bình luận…", fontSize = 14.sp) },
                        shape = RoundedCornerShape(22.dp),
                        maxLines = 4,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color(0xFFF1F5F9),
                            unfocusedContainerColor = Color(0xFFF1F5F9),
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(enabled = commentDraft.isNotBlank(), onClick = onSubmitComment) {
                        Icon(
                            Icons.AutoMirrored.Outlined.Send, contentDescription = "Gửi bình luận",
                            tint = if (commentDraft.isNotBlank()) AccentBlue else BorderDark
                        )
                    }
                }
            } else if (comments.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun CommentRow(comment: CommentItem) {
    val anonymous = comment.authorName == ANONYMOUS_AUTHOR
    Row(modifier = Modifier.padding(vertical = 4.dp)) {
        PersonAvatar(comment.authorName, size = 30.dp, kind = if (anonymous) AvatarKind.ANONYMOUS else AvatarKind.PERSON)
        Column(Modifier.padding(start = 8.dp)) {
            Column(
                modifier = Modifier
                    .background(Color(0xFFF1F5F9), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Text(comment.authorName, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Text(comment.content, fontSize = 14.sp, color = TextPrimary, lineHeight = 20.sp)
            }
            Text(
                DisplayText.serverDateTime(comment.createdAt),
                fontSize = 11.sp, color = TextSecondary, modifier = Modifier.padding(start = 12.dp, top = 2.dp)
            )
        }
    }
}
