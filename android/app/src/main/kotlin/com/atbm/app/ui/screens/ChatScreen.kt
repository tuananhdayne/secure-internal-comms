package com.atbm.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atbm.app.data.api.AddMembersRequest
import com.atbm.app.data.api.ChatMessageItem
import com.atbm.app.data.api.ConversationItem
import com.atbm.app.data.api.DirectoryUser
import com.atbm.app.data.api.NetworkClient
import com.atbm.app.data.api.ReasonRequest
import com.atbm.app.data.api.SendChatRequest
import com.atbm.app.ui.components.DynamicWatermarkBox
import com.atbm.app.ui.components.readUploadPart
import com.atbm.app.ui.components.rememberAttachmentSaver
import com.atbm.app.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val REFRESH_INTERVAL_MS = 3000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    token: String,
    employeeCode: String,
    conversation: ConversationItem,
    onNavigateBack: () -> Unit
) {
    val bearer = "Bearer $token"
    val isGroup = conversation.type == "GROUP"
    var messages by remember { mutableStateOf<List<ChatMessageItem>>(emptyList()) }
    var members by remember { mutableStateOf(conversation.members) }
    var draft by remember { mutableStateOf("") }
    var sendAnonymously by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var selectedMessage by remember { mutableStateOf<ChatMessageItem?>(null) }
    var candidates by remember { mutableStateOf<List<DirectoryUser>?>(null) }
    var refreshKey by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val saveAttachment = rememberAttachmentSaver(token)
    var showMembers by remember { mutableStateOf(false) }
    var isOwner by remember { mutableStateOf(conversation.isOwner) }

    fun runRequest(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: Exception) {
                statusMessage = "Lỗi kết nối: ${e.localizedMessage}"
            }
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runRequest {
            val part = readUploadPart(context, uri)
            if (part == null) {
                statusMessage = "Không đọc được tệp hoặc tệp quá 10 MB."
                return@runRequest
            }
            val response = NetworkClient.commsApi.sendChatFile(bearer, conversation.id, part)
            if (response.isSuccessful) refreshKey++
            else statusMessage = "Không gửi được tệp (chỉ nhận PDF, ảnh, Office, TXT)."
        }
    }

    LaunchedEffect(conversation.id, refreshKey) {
        while (true) {
            try {
                val response = NetworkClient.chatApi.getMessages(bearer, conversation.id)
                if (response.isSuccessful) messages = response.body().orEmpty()
                else statusMessage = "Không tải được tin nhắn (HTTP ${response.code()})"
            } catch (e: Exception) {
                statusMessage = "Lỗi kết nối: ${e.localizedMessage}"
            }
            delay(REFRESH_INTERVAL_MS)
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    DynamicWatermarkBox(employeeCode = employeeCode, fullName = "Nhân viên $employeeCode") {
        Scaffold(
            containerColor = BgDark,
            topBar = {
                TopAppBar(
                    title = { Text(conversation.name, fontSize = 16.sp, color = TextPrimary) },
                    navigationIcon = { IconButton(onClick = onNavigateBack) { Text("←", color = TextPrimary) } },
                    actions = {
                        if (isGroup) {
                            TextButton(onClick = { showMembers = true }) { Text("Thành viên", color = AccentCyan) }
                            TextButton(onClick = {
                                runRequest {
                                    val memberIds = members.map { it.id }.toSet()
                                    candidates = NetworkClient.chatApi.getUsers(bearer).body().orEmpty()
                                        .filter { it.id !in memberIds }
                                }
                            }) { Text("+ Thêm", color = AccentCyan) }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = CardDark)
                )
            }
        ) { padding ->
            Column(modifier = Modifier.fillMaxSize().padding(padding).imePadding().padding(12.dp)) {
                statusMessage?.let { Text(it, color = AccentAmber, fontSize = 12.sp) }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(messages, key = { it.id }) { message ->
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable { selectedMessage = message },
                            colors = CardDefaults.cardColors(
                                containerColor = if (message.isMine) MineBubble else CardDark
                            )
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(message.senderName, color = AccentCyan, fontSize = 11.sp)
                                Text(message.content, color = TextPrimary, fontSize = 14.sp)
                                message.attachment?.let { file ->
                                    TextButton(onClick = { saveAttachment(file) }) { Text("Tải về") }
                                }
                            }
                        }
                    }
                }
                if (isGroup) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = sendAnonymously, onCheckedChange = { sendAnonymously = it })
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            if (sendAnonymously) "Ẩn danh. Khi vi phạm, lãnh đạo và thanh tra cùng đồng ý có thể mở tên."
                            else "Gửi bằng tên của bạn",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { filePicker.launch("*/*") }) { Text("📎", fontSize = 18.sp) }
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("Nhập tin nhắn...") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(enabled = draft.isNotBlank(), onClick = {
                        val content = draft.trim()
                        runRequest {
                            val response = NetworkClient.chatApi.sendMessage(
                                bearer, conversation.id, SendChatRequest(content, isGroup && sendAnonymously)
                            )
                            if (response.isSuccessful) {
                                draft = ""
                                statusMessage = null
                                refreshKey++
                            } else {
                                statusMessage = if (response.code() == 429) "Bạn đã hết lượt đăng ẩn danh hôm nay."
                                else "Gửi thất bại (HTTP ${response.code()})"
                            }
                        }
                    }) { Text("Gửi") }
                }
            }
        }
    }

    if (showMembers) {
        AlertDialog(
            onDismissRequest = { showMembers = false },
            title = { Text("Thành viên (${members.size})", fontSize = 16.sp) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(members, key = { it.id }) { member ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${member.fullName} (${member.employeeCode})", fontSize = 13.sp)
                                Text(member.department, fontSize = 11.sp, color = TextSecondary)
                            }
                            if (isOwner && member.employeeCode != employeeCode) {
                                TextButton(onClick = {
                                    runRequest {
                                        val response = NetworkClient.commsApi.removeMember(bearer, conversation.id, member.id)
                                        val updated = response.body()
                                        if (response.isSuccessful && updated != null) members = updated.members
                                        else statusMessage = "Không xóa được thành viên."
                                    }
                                }) { Text("Xóa", color = AccentRed) }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showMembers = false }) { Text("Đóng") } },
            dismissButton = {
                TextButton(onClick = {
                    showMembers = false
                    runRequest {
                        if (NetworkClient.commsApi.leaveGroup(bearer, conversation.id).isSuccessful) onNavigateBack()
                        else statusMessage = "Không rời được nhóm."
                    }
                }) { Text("Rời nhóm", color = AccentRed) }
            }
        )
    }

    selectedMessage?.let { message ->
        MessageActionDialog(
            canHide = isGroup && isOwner,
            onDismiss = { selectedMessage = null },
            onReport = { reason ->
                selectedMessage = null
                runRequest {
                    val response = NetworkClient.chatApi.reportMessage(bearer, message.id, ReasonRequest(reason))
                    statusMessage = if (response.isSuccessful) "Đã gửi báo cáo." else "Báo cáo thất bại."
                }
            },
            onHide = {
                selectedMessage = null
                runRequest {
                    NetworkClient.chatApi.hideMessage(bearer, message.id)
                    refreshKey++
                }
            }
        )
    }

    candidates?.let { available ->
        MemberPickerDialog(
            title = "Thêm thành viên",
            users = available,
            askGroupName = false,
            onDismiss = { candidates = null },
            onConfirm = { _, memberIds ->
                candidates = null
                runRequest {
                    val response = NetworkClient.chatApi.addMembers(bearer, conversation.id, AddMembersRequest(memberIds))
                    response.body()?.let { members = it.members }
                    statusMessage = if (response.isSuccessful) "Đã thêm thành viên." else "Không thêm được."
                }
            }
        )
    }
}

@Composable
private fun MessageActionDialog(
    canHide: Boolean,
    onDismiss: () -> Unit,
    onReport: (String) -> Unit,
    onHide: () -> Unit
) {
    var reason by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tin nhắn", fontSize = 16.sp) },
        text = {
            Column {
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Lý do báo cáo (tối thiểu 5 ký tự)") }
                )
                if (canHide) TextButton(onClick = onHide) { Text("Ẩn tin này") }
            }
        },
        confirmButton = {
            Button(enabled = reason.trim().length >= 5, onClick = { onReport(reason.trim()) }) { Text("Báo cáo") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Đóng") } }
    )
}
