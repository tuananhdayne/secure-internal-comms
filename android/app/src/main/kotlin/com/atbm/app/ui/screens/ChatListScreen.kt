package com.atbm.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atbm.app.data.api.ConversationItem
import com.atbm.app.data.api.CreateConversationRequest
import com.atbm.app.data.api.DirectoryUser
import com.atbm.app.data.api.NetworkClient
import com.atbm.app.ui.components.AppMessages
import com.atbm.app.ui.components.AvatarKind
import com.atbm.app.ui.components.DisplayText
import com.atbm.app.ui.components.PersonAvatar
import com.atbm.app.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val CHAT_LIST_REFRESH_MS = 5000L

private enum class ChatFilter(val label: String) { ALL("Tất cả"), UNREAD("Chưa đọc"), GROUPS("Nhóm") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatListScreen(
    token: String,
    role: String,
    onOpenConversation: (ConversationItem) -> Unit,
    onOpenModeration: () -> Unit,
    onNavigateBack: () -> Unit,
    bottomBar: @Composable () -> Unit = {},
    moderationPendingCount: Int = 0,
    moderationHasDot: Boolean = false,
) {
    var conversations by remember { mutableStateOf<List<ConversationItem>?>(null) }
    var users by remember { mutableStateOf<List<DirectoryUser>>(emptyList()) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(ChatFilter.ALL) }
    val scope = rememberCoroutineScope()
    val bearer = "Bearer $token"

    LaunchedEffect(Unit) {
        try {
            users = NetworkClient.chatApi.getUsers(bearer).body().orEmpty()
        } catch (_: Exception) {}
        // Tải lại định kỳ để thấy tin mới (số tin chưa đọc, thứ tự theo tin mới nhất).
        while (true) {
            try {
                val response = NetworkClient.chatApi.getConversations(bearer)
                if (response.isSuccessful) {
                    conversations = response.body().orEmpty()
                    errorMessage = null
                } else errorMessage = "Không tải được danh sách (mã ${response.code()})."
            } catch (_: Exception) {
                errorMessage = "Mất kết nối máy chủ. Đang thử lại…"
            }
            delay(CHAT_LIST_REFRESH_MS)
        }
    }

    val all = conversations.orEmpty()
    val unreadTotal = all.count { it.unreadCount > 0 }
    val visible = all.filter { c ->
        (query.isBlank() || c.name.contains(query.trim(), ignoreCase = true)) &&
            when (filter) {
                ChatFilter.ALL -> true
                ChatFilter.UNREAD -> c.unreadCount > 0
                ChatFilter.GROUPS -> c.type == "GROUP"
            }
    }

    Scaffold(
        containerColor = CardDark,
        bottomBar = bottomBar,
        topBar = {
            TopAppBar(
                title = { Text("Trò chuyện", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary) },
                actions = {
                    if (ModerationTracker.canModerate(role)) {
                        TextButton(onClick = onOpenModeration) {
                            BadgedBox(badge = {
                                when {
                                    moderationPendingCount > 0 -> Badge(containerColor = AccentRed) {
                                        Text(if (moderationPendingCount > 99) "99+" else "$moderationPendingCount")
                                    }
                                    moderationHasDot -> Badge(containerColor = AccentRed)
                                }
                            }) {
                                Icon(Icons.Outlined.GppMaybe, null, tint = AccentAmber, modifier = Modifier.size(20.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("Kiểm duyệt", color = AccentAmber)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = CardDark)
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showCreateDialog = true },
                containerColor = AccentBlue,
                contentColor = Color.White,
                icon = { Icon(Icons.Outlined.EditNote, null) },
                text = { Text("Tin nhắn mới") }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            SearchField(query, onChange = { query = it }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ChatFilter.entries.forEach { f ->
                    val label = if (f == ChatFilter.UNREAD && unreadTotal > 0) "${f.label} · $unreadTotal" else f.label
                    FilterChip(
                        selected = filter == f,
                        onClick = { filter = f },
                        label = { Text(label, fontSize = 13.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AccentBlue.copy(alpha = 0.12f),
                            selectedLabelColor = AccentBlue
                        )
                    )
                }
            }
            errorMessage?.let {
                Text(it, color = AccentAmber, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            when {
                conversations == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 2.dp)
                }
                visible.isEmpty() -> EmptyChats(
                    filtered = all.isNotEmpty(),
                    onNew = { showCreateDialog = true }
                )
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                    items(visible, key = { it.id }) { conversation ->
                        ConversationRow(conversation, onClick = { onOpenConversation(conversation) })
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        MemberPickerDialog(
            title = "Tin nhắn mới",
            users = users,
            askGroupName = true,
            onDismiss = { showCreateDialog = false },
            onConfirm = { groupName, memberIds ->
                showCreateDialog = false
                scope.launch {
                    // Chọn một người và không đặt tên nhóm thì là trò chuyện riêng.
                    val isDirect = memberIds.size == 1 && groupName.isBlank()
                    val request = CreateConversationRequest(
                        type = if (isDirect) "DIRECT" else "GROUP",
                        name = groupName.ifBlank { null },
                        memberIds = memberIds
                    )
                    try {
                        val response = NetworkClient.chatApi.createConversation(bearer, request)
                        val created = response.body()
                        if (response.isSuccessful && created != null) {
                            if (!isDirect) AppMessages.success("Đã tạo nhóm “${groupName.trim()}”.")
                            onOpenConversation(created)
                        } else AppMessages.error("Không tạo được. Chọn nhiều người thì cần đặt tên nhóm.")
                    } catch (_: Exception) {
                        AppMessages.error("Mất kết nối máy chủ.")
                    }
                }
            }
        )
    }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    TextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        placeholder = { Text("Tìm theo tên người hoặc nhóm", color = TextSecondary, fontSize = 14.sp) },
        leadingIcon = { Icon(Icons.Outlined.Search, null, tint = TextSecondary) },
        trailingIcon = {
            if (value.isNotEmpty()) IconButton(onClick = { onChange("") }) {
                Icon(Icons.Outlined.Close, contentDescription = "Xóa tìm kiếm", tint = TextSecondary)
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(24.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color(0xFFF1F5F9),
            unfocusedContainerColor = Color(0xFFF1F5F9),
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        )
    )
}

@Composable
private fun ConversationRow(conversation: ConversationItem, onClick: () -> Unit) {
    val unread = conversation.unreadCount > 0
    val isGroup = conversation.type == "GROUP"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PersonAvatar(conversation.name, size = 50.dp, kind = if (isGroup) AvatarKind.GROUP else AvatarKind.PERSON)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    buildAnnotatedString {
                        append(conversation.name)
                        if (isGroup) withStyle(SpanStyle(color = TextSecondary, fontWeight = FontWeight.Normal, fontSize = 13.sp)) {
                            append("  ${conversation.members.size} người")
                        }
                    },
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = if (unread) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                conversation.lastMessageAt?.let {
                    Text(
                        DisplayText.serverShortTime(it),
                        color = if (unread) AccentBlue else TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    conversation.lastMessagePreview ?: subtitleFor(conversation),
                    color = if (unread) TextPrimary else TextSecondary,
                    fontWeight = if (unread) FontWeight.Medium else FontWeight.Normal,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (unread) {
                    Spacer(Modifier.width(8.dp))
                    Badge(containerColor = AccentBlue, contentColor = Color.White) {
                        Text(if (conversation.unreadCount > 99) "99+" else "${conversation.unreadCount}", fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

private fun subtitleFor(conversation: ConversationItem): String =
    if (conversation.type == "GROUP") "Chưa có tin nhắn · ${conversation.members.size} thành viên"
    else conversation.members.firstOrNull { it.fullName == conversation.name }?.department ?: "Chưa có tin nhắn"

@Composable
private fun EmptyChats(filtered: Boolean, onNew: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Outlined.Forum, null, tint = BorderDark, modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(12.dp))
        Text(
            if (filtered) "Không có cuộc trò chuyện phù hợp" else "Chưa có cuộc trò chuyện nào",
            color = TextPrimary, fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            if (filtered) "Thử đổi bộ lọc hoặc từ khóa tìm kiếm."
            else "Nhắn riêng cho đồng nghiệp hoặc lập nhóm theo dự án.",
            color = TextSecondary, fontSize = 14.sp
        )
        if (!filtered) {
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = onNew) { Text("Bắt đầu trò chuyện") }
        }
    }
}

/**
 * Chọn người để nhắn riêng / lập nhóm / thêm vào nhóm: có ô tìm, avatar, người đã chọn hiện ở trên.
 * Chọn 1 người + không đặt tên -> trò chuyện riêng; chọn nhiều người -> cần tên nhóm.
 */
@Composable
fun MemberPickerDialog(
    title: String,
    users: List<DirectoryUser>,
    askGroupName: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (groupName: String, memberIds: List<Int>) -> Unit
) {
    var groupName by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var search by remember { mutableStateOf("") }
    val needsName = askGroupName && selectedIds.size > 1 && groupName.isBlank()
    val matches = users.filter {
        search.isBlank() || it.fullName.contains(search.trim(), true) ||
            it.employeeCode.contains(search.trim(), true) || it.department.contains(search.trim(), true)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardDark,
        title = { Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                if (askGroupName && selectedIds.size > 1) {
                    OutlinedTextField(
                        value = groupName,
                        onValueChange = { groupName = it },
                        label = { Text("Tên nhóm") },
                        placeholder = { Text("Ví dụ: Dự án kho Bắc Ninh") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                }
                SearchField(search, onChange = { search = it })
                Spacer(Modifier.height(6.dp))
                Text(
                    when {
                        selectedIds.isEmpty() -> "Chọn một người để nhắn riêng, nhiều người để lập nhóm."
                        selectedIds.size == 1 && askGroupName -> "Trò chuyện riêng với 1 người."
                        else -> "Đã chọn ${selectedIds.size} người."
                    },
                    color = TextSecondary, fontSize = 12.sp
                )
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(matches, key = { it.id }) { user ->
                        val checked = user.id in selectedIds
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedIds = if (checked) selectedIds - user.id else selectedIds + user.id }
                                .padding(vertical = 8.dp)
                        ) {
                            PersonAvatar(user.fullName, size = 38.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(user.fullName, fontSize = 15.sp, color = TextPrimary, fontWeight = FontWeight.Medium)
                                Text("${user.employeeCode} · ${user.department}", fontSize = 12.sp, color = TextSecondary,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (checked) Icon(Icons.Outlined.Check, contentDescription = "Đã chọn", tint = AccentBlue)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = selectedIds.isNotEmpty() && !needsName,
                onClick = { onConfirm(groupName.trim(), selectedIds.toList()) }
            ) {
                Text(
                    when {
                        !askGroupName -> "Thêm"
                        selectedIds.size > 1 -> "Tạo nhóm"
                        else -> "Nhắn tin"
                    }
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } }
    )
}
