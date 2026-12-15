package com.atbm.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atbm.app.data.api.ConversationItem
import com.atbm.app.data.api.CreateConversationRequest
import com.atbm.app.data.api.DirectoryUser
import com.atbm.app.data.api.NetworkClient
import com.atbm.app.ui.components.AppMessages
import com.atbm.app.ui.theme.*
import com.atbm.app.ui.components.DisplayText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val CHAT_LIST_REFRESH_MS = 5000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatListScreen(
    token: String,
    role: String,
    onOpenConversation: (ConversationItem) -> Unit,
    onOpenModeration: () -> Unit,
    onNavigateBack: () -> Unit
) {
    var conversations by remember { mutableStateOf<List<ConversationItem>>(emptyList()) }
    var users by remember { mutableStateOf<List<DirectoryUser>>(emptyList()) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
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
                } else errorMessage = "Không tải được danh sách (HTTP ${response.code()})"
            } catch (e: Exception) {
                errorMessage = "Lỗi kết nối: ${e.localizedMessage}"
            }
            delay(CHAT_LIST_REFRESH_MS)
        }
    }

    Scaffold(
        containerColor = BgDark,
        topBar = {
            TopAppBar(
                title = { Text("Trò chuyện", fontSize = 18.sp, color = TextPrimary) },
                navigationIcon = { IconButton(onClick = onNavigateBack) { Text("←", color = TextPrimary) } },
                actions = {
                    if (role == "BOARD_DIRECTOR" || role == "COMPLIANCE_OFFICER") {
                        TextButton(onClick = onOpenModeration) { Text("Kiểm duyệt", color = AccentAmber) }
                    }
                    TextButton(onClick = { showCreateDialog = true }) { Text("+ Mới", color = AccentCyan) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = CardDark)
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            errorMessage?.let { item { Text(it, color = AccentRed, fontSize = 13.sp) } }
            items(conversations) { conversation ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable { onOpenConversation(conversation) },
                    colors = CardDefaults.cardColors(containerColor = CardDark)
                ) {
                    val hasUnread = conversation.unreadCount > 0
                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                conversation.name,
                                color = TextPrimary,
                                fontWeight = if (hasUnread) FontWeight.ExtraBold else FontWeight.Bold
                            )
                            Text(
                                if (hasUnread) "${conversation.unreadCount} tin nhắn mới"
                                else if (conversation.type == "GROUP") "Nhóm • ${conversation.members.size} thành viên"
                                else "Trò chuyện riêng • " + conversation.members
                                    .firstOrNull { it.fullName == conversation.name }?.department.orEmpty(),
                                color = if (hasUnread) AccentBlue else TextSecondary,
                                fontWeight = if (hasUnread) FontWeight.SemiBold else FontWeight.Normal,
                                fontSize = 12.sp
                            )
                        }
                        conversation.lastMessageAt?.let {
                            Text(
                                DisplayText.serverShortTime(it),
                                color = if (hasUnread) AccentBlue else TextSecondary,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(start = 8.dp)
                            )
                        }
                        if (hasUnread) {
                            Badge(
                                containerColor = AccentRed,
                                modifier = Modifier.padding(start = 8.dp)
                            ) { Text(if (conversation.unreadCount > 99) "99+" else "${conversation.unreadCount}") }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        MemberPickerDialog(
            title = "Cuộc trò chuyện mới",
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
                        }
                        else errorMessage = "Không tạo được. Nhóm cần có tên."
                    } catch (e: Exception) {
                        errorMessage = "Lỗi kết nối: ${e.localizedMessage}"
                    }
                }
            }
        )
    }
}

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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontSize = 16.sp) },
        text = {
            Column {
                if (askGroupName) {
                    OutlinedTextField(
                        value = groupName,
                        onValueChange = { groupName = it },
                        label = { Text("Tên nhóm (bỏ trống nếu nhắn riêng)") },
                        singleLine = true
                    )
                }
                LazyColumn(modifier = Modifier.heightIn(max = 280.dp)) {
                    items(users) { user ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = user.id in selectedIds,
                                onCheckedChange = { checked ->
                                    selectedIds = if (checked) selectedIds + user.id else selectedIds - user.id
                                }
                            )
                            Column {
                                Text("${user.fullName} (${user.employeeCode})", fontSize = 13.sp)
                                Text(user.department, fontSize = 11.sp, color = TextSecondary)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(enabled = selectedIds.isNotEmpty(), onClick = { onConfirm(groupName.trim(), selectedIds.toList()) }) {
                Text("Xác nhận")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } }
    )
}
