package com.atbm.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PersonRemove
import androidx.compose.material.icons.outlined.TheaterComedy
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atbm.app.data.api.AddMembersRequest
import com.atbm.app.data.api.AttachmentItem
import com.atbm.app.data.api.ChatMessageItem
import com.atbm.app.data.api.ConversationItem
import com.atbm.app.data.api.DirectoryUser
import com.atbm.app.data.api.NetworkClient
import com.atbm.app.data.api.ReasonRequest
import com.atbm.app.data.api.SendChatRequest
import com.atbm.app.ui.components.AppMessages
import com.atbm.app.ui.components.AvatarKind
import com.atbm.app.ui.components.DisplayText
import com.atbm.app.ui.components.DynamicWatermarkBox
import com.atbm.app.ui.components.PersonAvatar
import com.atbm.app.ui.components.personTone
import com.atbm.app.ui.components.readUploadPart
import com.atbm.app.ui.components.rememberAttachmentSaver
import com.atbm.app.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val REFRESH_INTERVAL_MS = 3000L

/** Hai tin liền nhau của cùng người, cách nhau không quá 5 phút -> gộp thành một cụm. */
private const val GROUPING_WINDOW_MS = 5 * 60 * 1000L

private val ChatBackground = Color(0xFFF3F5F9)
private val OtherBubble = Color.White
private val AnonymousBubble = Color(0xFFEEF0F4)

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
    var messages by remember { mutableStateOf<List<ChatMessageItem>?>(null) }
    var members by remember { mutableStateOf(conversation.members) }
    var draft by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var sendAnonymously by remember { mutableStateOf(false) }
    var connectionProblem by remember { mutableStateOf(false) }
    var selectedMessage by remember { mutableStateOf<ChatMessageItem?>(null) }
    var reportingMessage by remember { mutableStateOf<ChatMessageItem?>(null) }
    var candidates by remember { mutableStateOf<List<DirectoryUser>?>(null) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var showMembers by remember { mutableStateOf(false) }
    var isOwner by remember { mutableStateOf(conversation.isOwner) }
    // Tin mình gửi ẩn danh trong phiên này: máy chủ không lưu người gửi nên không biết đó là tin "của mình".
    // Chỉ giữ trong bộ nhớ (không ghi ra máy) để nếu máy bị kiểm tra thì không còn dấu vết.
    var myAnonymousIds by remember { mutableStateOf<Set<Int>>(emptySet()) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val saveAttachment = rememberAttachmentSaver(token)

    fun runRequest(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (_: Exception) {
                AppMessages.error("Mất kết nối máy chủ.")
            }
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runRequest {
            val part = readUploadPart(context, uri)
            if (part == null) {
                AppMessages.error("Không đọc được tệp hoặc tệp lớn hơn 10 MB.")
                return@runRequest
            }
            val response = NetworkClient.commsApi.sendChatFile(bearer, conversation.id, part)
            if (response.isSuccessful) {
                refreshKey++
                AppMessages.success("Đã gửi tệp.")
            } else AppMessages.error("Chỉ gửi được PDF, ảnh, tài liệu Office hoặc TXT.")
        }
    }

    LaunchedEffect(conversation.id, refreshKey) {
        while (true) {
            try {
                val response = NetworkClient.chatApi.getMessages(bearer, conversation.id)
                if (response.isSuccessful) {
                    messages = response.body().orEmpty()
                    connectionProblem = false
                } else connectionProblem = true
            } catch (_: Exception) {
                connectionProblem = true
            }
            delay(REFRESH_INTERVAL_MS)
        }
    }

    // Tự cuộn xuống tin mới nhất chỉ khi đang ở cuối (đang đọc tin cũ thì không bị kéo đi),
    // nếu không thì hiện nút "Tin mới ↓".
    val list = messages.orEmpty()
    var lastSeenCount by remember { mutableIntStateOf(0) }
    val atBottom by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 2
        }
    }
    var pendingNew by remember { mutableIntStateOf(0) }
    LaunchedEffect(list.size) {
        if (list.isEmpty()) return@LaunchedEffect
        val firstLoad = lastSeenCount == 0
        val lastIsMine = list.last().isMine || list.last().id in myAnonymousIds
        if (firstLoad) listState.scrollToItem(list.lastIndex)
        else if (atBottom || lastIsMine) listState.animateScrollToItem(list.lastIndex)
        else pendingNew += list.size - lastSeenCount
        lastSeenCount = list.size
    }
    LaunchedEffect(atBottom) { if (atBottom) pendingNew = 0 }

    fun send() {
        val content = draft.trim()
        if (content.isEmpty() || sending) return
        val anonymous = isGroup && sendAnonymously
        sending = true
        scope.launch {
            try {
                val response = NetworkClient.chatApi.sendMessage(bearer, conversation.id, SendChatRequest(content, anonymous))
                val sent = response.body()
                if (response.isSuccessful && sent != null) {
                    draft = ""
                    if (anonymous) myAnonymousIds = myAnonymousIds + sent.id
                    messages = (messages.orEmpty() + sent).distinctBy { it.id }
                } else AppMessages.error(
                    when (response.code()) {
                        429 -> if (anonymous) "Bạn đã dùng hết lượt nhắn ẩn danh hôm nay." else "Bạn gửi quá nhanh, chờ một chút rồi thử lại."
                        else -> "Chưa gửi được tin nhắn (mã ${response.code()})."
                    }
                )
            } catch (_: Exception) {
                AppMessages.error("Mất kết nối máy chủ. Tin chưa được gửi.")
            } finally {
                sending = false
            }
        }
    }

    DynamicWatermarkBox(employeeCode = employeeCode, fullName = "Nhân viên $employeeCode") {
        Scaffold(
            containerColor = ChatBackground,
            topBar = {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = if (isGroup) Modifier.clip(RoundedCornerShape(8.dp)).clickable { showMembers = true } else Modifier
                        ) {
                            PersonAvatar(conversation.name, size = 38.dp, kind = if (isGroup) AvatarKind.GROUP else AvatarKind.PERSON)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(conversation.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    if (isGroup) "${members.size} thành viên · chạm để xem"
                                    else members.firstOrNull { it.fullName == conversation.name }?.department.orEmpty(),
                                    fontSize = 12.sp, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Quay lại", tint = TextPrimary)
                        }
                    },
                    actions = {
                        if (isGroup) {
                            IconButton(onClick = {
                                runRequest {
                                    val memberIds = members.map { it.id }.toSet()
                                    candidates = NetworkClient.chatApi.getUsers(bearer).body().orEmpty()
                                        .filter { it.id !in memberIds }
                                }
                            }) { Icon(Icons.Outlined.PersonAdd, contentDescription = "Thêm thành viên", tint = TextPrimary) }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = CardDark)
                )
            },
            bottomBar = {
                Composer(
                    draft = draft,
                    onDraftChange = { draft = it },
                    sending = sending,
                    isGroup = isGroup,
                    anonymous = sendAnonymously,
                    onToggleAnonymous = { sendAnonymously = !sendAnonymously },
                    onAttach = { filePicker.launch("*/*") },
                    onSend = ::send
                )
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                when {
                    messages == null -> CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.align(Alignment.Center))
                    list.isEmpty() -> EmptyConversation(conversation.name, isGroup, Modifier.align(Alignment.Center))
                    else -> LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        item { EncryptionNotice() }
                        itemsIndexed(list, key = { _, m -> m.id }) { index, message ->
                            val previous = list.getOrNull(index - 1)
                            val next = list.getOrNull(index + 1)
                            val day = DisplayText.serverDateTime(message.createdAt).substringBefore(' ')
                            val newDay = previous == null ||
                                DisplayText.serverDateTime(previous.createdAt).substringBefore(' ') != day
                            val firstInRun = newDay || !sameRun(previous, message, myAnonymousIds)
                            val nextDay = next?.let { DisplayText.serverDateTime(it.createdAt).substringBefore(' ') }
                            val lastInRun = next == null || nextDay != day || !sameRun(message, next, myAnonymousIds)
                            Column {
                                if (newDay && day.isNotBlank()) DayChip(day)
                                MessageRow(
                                    message = message,
                                    mine = message.isMine || message.id in myAnonymousIds,
                                    isGroup = isGroup,
                                    firstInRun = firstInRun,
                                    lastInRun = lastInRun,
                                    onLongPress = { selectedMessage = message },
                                    onSaveAttachment = { saveAttachment(it) },
                                )
                            }
                        }
                    }
                }
                if (connectionProblem) {
                    Surface(
                        color = AccentAmber.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(bottomStart = 10.dp, bottomEnd = 10.dp),
                        modifier = Modifier.align(Alignment.TopCenter)
                    ) {
                        Text("Mất kết nối, đang thử lại…", color = AccentAmber, fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
                    }
                }
                AnimatedVisibility(
                    visible = pendingNew > 0,
                    enter = fadeIn(), exit = fadeOut(),
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)
                ) {
                    Surface(
                        onClick = { scope.launch { listState.animateScrollToItem(list.size) } },
                        color = AccentBlue, contentColor = Color.White, shape = RoundedCornerShape(20.dp),
                        shadowElevation = 3.dp
                    ) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("$pendingNew tin mới", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Icon(Icons.Outlined.KeyboardArrowDown, null, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    selectedMessage?.let { message ->
        MessageActionsSheet(
            message = message,
            canHide = isGroup && isOwner && !message.isHidden,
            canReport = !message.isMine && message.id !in myAnonymousIds && !message.isHidden,
            onDismiss = { selectedMessage = null },
            onCopy = {
                clipboard.setText(AnnotatedString(message.content))
                selectedMessage = null
                AppMessages.success("Đã sao chép.")
            },
            onReport = {
                selectedMessage = null
                reportingMessage = message
            },
            onHide = {
                selectedMessage = null
                runRequest {
                    if (NetworkClient.chatApi.hideMessage(bearer, message.id).isSuccessful) {
                        refreshKey++
                        AppMessages.success("Đã ẩn tin nhắn với mọi người trong nhóm.")
                    } else AppMessages.error("Không ẩn được tin nhắn.")
                }
            }
        )
    }

    reportingMessage?.let { message ->
        ReportDialog(
            onDismiss = { reportingMessage = null },
            onSubmit = { reason ->
                reportingMessage = null
                runRequest {
                    val response = NetworkClient.chatApi.reportMessage(bearer, message.id, ReasonRequest(reason))
                    if (response.isSuccessful) AppMessages.success("Đã gửi báo cáo. Cảm ơn bạn đã phản ánh.")
                    else AppMessages.error("Bạn đã báo cáo tin này rồi hoặc báo cáo chưa gửi được.")
                }
            }
        )
    }

    if (showMembers) {
        MembersSheet(
            members = members,
            ownerCanRemove = isOwner,
            myEmployeeCode = employeeCode,
            onDismiss = { showMembers = false },
            onRemove = { member ->
                runRequest {
                    val response = NetworkClient.commsApi.removeMember(bearer, conversation.id, member.id)
                    val updated = response.body()
                    if (response.isSuccessful && updated != null) {
                        members = updated.members
                        AppMessages.success("Đã xóa ${member.fullName} khỏi nhóm.")
                    } else AppMessages.error("Không xóa được thành viên.")
                }
            },
            onLeave = {
                showMembers = false
                runRequest {
                    if (NetworkClient.commsApi.leaveGroup(bearer, conversation.id).isSuccessful) {
                        AppMessages.success("Đã rời nhóm “${conversation.name}”.")
                        onNavigateBack()
                    } else AppMessages.error("Không rời được nhóm.")
                }
            }
        )
    }

    candidates?.let { available ->
        MemberPickerDialog(
            title = "Thêm vào nhóm",
            users = available,
            askGroupName = false,
            onDismiss = { candidates = null },
            onConfirm = { _, memberIds ->
                candidates = null
                runRequest {
                    val response = NetworkClient.chatApi.addMembers(bearer, conversation.id, AddMembersRequest(memberIds))
                    response.body()?.let { members = it.members }
                    if (response.isSuccessful) AppMessages.success("Đã thêm ${memberIds.size} người vào nhóm.")
                    else AppMessages.error("Không thêm được thành viên.")
                }
            }
        )
    }
}

private fun sameRun(a: ChatMessageItem?, b: ChatMessageItem?, myAnonymousIds: Set<Int>): Boolean {
    if (a == null || b == null) return false
    val aMine = a.isMine || a.id in myAnonymousIds
    val bMine = b.isMine || b.id in myAnonymousIds
    // Tin ẩn danh KHÔNG gộp cụm: gộp sẽ ngầm nói hai tin cùng một người viết (sai, và giúp đoán người gửi).
    if (a.isAnonymous || b.isAnonymous) return false
    if (aMine != bMine || a.senderName != b.senderName) return false
    val ta = DisplayText.serverEpochMillis(a.createdAt) ?: return false
    val tb = DisplayText.serverEpochMillis(b.createdAt) ?: return false
    return kotlin.math.abs(tb - ta) <= GROUPING_WINDOW_MS
}

@Composable
private fun EncryptionNotice() {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Outlined.Lock, null, tint = TextSecondary, modifier = Modifier.size(12.dp))
        Spacer(Modifier.width(4.dp))
        Text("Tin nhắn được mã hóa khi lưu trên máy chủ", fontSize = 11.sp, color = TextSecondary)
    }
}

@Composable
private fun EmptyConversation(name: String, isGroup: Boolean, modifier: Modifier) {
    Column(modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        PersonAvatar(name, size = 72.dp, kind = if (isGroup) AvatarKind.GROUP else AvatarKind.PERSON)
        Spacer(Modifier.height(12.dp))
        Text(name, fontWeight = FontWeight.SemiBold, color = TextPrimary, fontSize = 17.sp)
        Spacer(Modifier.height(4.dp))
        Text(
            if (isGroup) "Nhóm chưa có tin nhắn. Gửi lời chào để bắt đầu."
            else "Hãy gửi tin nhắn đầu tiên.",
            color = TextSecondary, fontSize = 14.sp
        )
    }
}

/**
 * Một tin nhắn. Tin của mình bên PHẢI, nền xanh đậm chữ trắng; tin người khác bên TRÁI, nền trắng.
 * Các tin liên tiếp của cùng người được gộp: tên chỉ hiện ở tin đầu cụm, avatar và giờ ở tin cuối cụm.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageRow(
    message: ChatMessageItem,
    mine: Boolean,
    isGroup: Boolean,
    firstInRun: Boolean,
    lastInRun: Boolean,
    onLongPress: () -> Unit,
    onSaveAttachment: (AttachmentItem) -> Unit,
) {
    val big = 18.dp
    val small = 5.dp
    // Phía người gửi: góc trên bo nhỏ khi nối tiếp tin trước, góc dưới luôn nhỏ (cụm tin liền mạch như một cột).
    val shape = if (mine) RoundedCornerShape(topStart = big, topEnd = if (firstInRun) big else small, bottomEnd = small, bottomStart = big)
                else RoundedCornerShape(topStart = if (firstInRun) big else small, topEnd = big, bottomEnd = big, bottomStart = small)
    val bubbleColor = when {
        mine && message.isAnonymous -> Color(0xFF475569)  // tin ẩn danh của mình: khác màu để biết đang ẩn danh
        mine -> AccentBlue
        message.isAnonymous -> AnonymousBubble
        else -> OtherBubble
    }
    val textColor = if (mine) Color.White else TextPrimary
    val metaColor = if (mine) Color.White.copy(alpha = 0.72f) else TextSecondary
    val showAvatarColumn = isGroup && !mine

    Row(
        Modifier.fillMaxWidth().padding(top = if (firstInRun) 10.dp else 2.dp),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom
    ) {
        if (showAvatarColumn) {
            Box(Modifier.width(36.dp)) {
                if (lastInRun) PersonAvatar(
                    message.senderName, size = 28.dp,
                    kind = if (message.isAnonymous) AvatarKind.ANONYMOUS else AvatarKind.PERSON
                )
            }
        }
        BoxWithConstraints(Modifier.weight(1f, fill = false)) {
            val maxBubble = maxWidth * 0.82f
            Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                if (firstInRun && (showAvatarColumn || (mine && message.isAnonymous))) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 3.dp)) {
                        if (message.isAnonymous) {
                            Icon(Icons.Outlined.TheaterComedy, null, tint = TextSecondary, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(
                            if (mine) "Bạn · ẩn danh" else message.senderName,
                            color = if (message.isAnonymous) TextSecondary else personTone(message.senderName),
                            fontSize = 12.sp, fontWeight = FontWeight.Medium
                        )
                    }
                }
                Surface(
                    shape = shape,
                    color = bubbleColor,
                    shadowElevation = if (mine) 0.dp else 0.5.dp,
                    modifier = Modifier
                        .widthIn(max = maxBubble)
                        .clip(shape)
                        .combinedClickable(onClick = {}, onLongClick = onLongPress),
                ) {
                    Column(Modifier.padding(horizontal = 13.dp, vertical = 8.dp)) {
                        if (message.isHidden) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.VisibilityOff, null, tint = metaColor, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Tin nhắn đã bị ẩn", color = metaColor, fontSize = 14.sp, fontStyle = FontStyle.Italic)
                            }
                        } else {
                            message.attachment?.let { file ->
                                AttachmentChip(file, mine, onClick = { onSaveAttachment(file) })
                            } ?: Text(message.content, color = textColor, fontSize = 15.sp, lineHeight = 21.sp)
                        }
                        if (lastInRun) {
                            Text(
                                DisplayText.serverDateTime(message.createdAt).substringAfter(' '),
                                color = metaColor, fontSize = 11.sp,
                                modifier = Modifier.align(Alignment.End).padding(top = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AttachmentChip(file: AttachmentItem, mine: Boolean, onClick: () -> Unit) {
    val fg = if (mine) Color.White else TextPrimary
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (mine) Color.White.copy(alpha = 0.14f) else Color(0xFFF1F5F9))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Icon(Icons.Outlined.Description, null, tint = fg, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f, fill = false)) {
            Text(file.filename, color = fg, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(DisplayText.fileSize(file.size), color = fg.copy(alpha = 0.7f), fontSize = 12.sp)
        }
        Spacer(Modifier.width(10.dp))
        Icon(Icons.Outlined.Download, contentDescription = "Tải về", tint = fg, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun Composer(
    draft: String,
    onDraftChange: (String) -> Unit,
    sending: Boolean,
    isGroup: Boolean,
    anonymous: Boolean,
    onToggleAnonymous: () -> Unit,
    onAttach: () -> Unit,
    onSend: () -> Unit,
) {
    Surface(color = CardDark, shadowElevation = 6.dp) {
        Column(Modifier.navigationBarsPadding()) {  // bàn phím đã được xử lý ở gốc (MainActivity)
            if (isGroup && anonymous) {
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFFFFF7ED)).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.TheaterComedy, null, tint = AccentAmber, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Đang nhắn ẩn danh (tối đa 5 tin/ngày). Chỉ khi tin vi phạm, Ban Giám đốc và Ban Thanh tra cùng đồng ý mới mở được tên.",
                        color = AccentAmber, fontSize = 12.sp, lineHeight = 16.sp
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                IconButton(onClick = onAttach) {
                    Icon(Icons.Outlined.AttachFile, contentDescription = "Đính kèm tệp", tint = TextSecondary)
                }
                if (isGroup) {
                    IconToggleButton(checked = anonymous, onCheckedChange = { onToggleAnonymous() }) {
                        Icon(
                            Icons.Outlined.TheaterComedy,
                            contentDescription = if (anonymous) "Tắt nhắn ẩn danh" else "Nhắn ẩn danh",
                            tint = if (anonymous) AccentAmber else TextSecondary
                        )
                    }
                }
                TextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    placeholder = { Text(if (anonymous && isGroup) "Tin nhắn ẩn danh…" else "Nhập tin nhắn…", color = TextSecondary) },
                    maxLines = 5,
                    shape = RoundedCornerShape(24.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color(0xFFF1F5F9),
                        unfocusedContainerColor = Color(0xFFF1F5F9),
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                    )
                )
                Spacer(Modifier.width(6.dp))
                val canSend = draft.isNotBlank() && !sending
                FilledIconButton(
                    onClick = onSend,
                    enabled = canSend,
                    modifier = Modifier.size(48.dp),
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (anonymous && isGroup) AccentAmber else AccentBlue,
                        disabledContainerColor = Color(0xFFE2E8F0)
                    )
                ) {
                    if (sending) CircularProgressIndicator(strokeWidth = 2.dp, color = Color.White, modifier = Modifier.size(18.dp))
                    else Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Gửi",
                        tint = if (canSend) Color.White else TextSecondary)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MessageActionsSheet(
    message: ChatMessageItem,
    canHide: Boolean,
    canReport: Boolean,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
    onReport: () -> Unit,
    onHide: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = CardDark) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Text(
                message.content,
                color = TextSecondary, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
            )
            HorizontalDivider(color = BorderDark)
            if (!message.isHidden && message.attachment == null) SheetAction(Icons.Outlined.ContentCopy, "Sao chép nội dung", TextPrimary, onCopy)
            if (canReport) SheetAction(Icons.Outlined.Flag, "Báo cáo tin nhắn vi phạm", AccentRed, onReport)
            if (canHide) SheetAction(Icons.Outlined.VisibilityOff, "Ẩn tin này với cả nhóm", TextPrimary, onHide)
        }
    }
}

@Composable
private fun SheetAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = tint)
        Spacer(Modifier.width(16.dp))
        Text(label, color = tint, fontSize = 15.sp)
    }
}

private val REPORT_REASONS = listOf(
    "Xúc phạm, quấy rối đồng nghiệp",
    "Tung tin sai sự thật",
    "Làm lộ thông tin nội bộ",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReportDialog(onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    var reason by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardDark,
        icon = { Icon(Icons.Outlined.Flag, null, tint = AccentRed) },
        title = { Text("Báo cáo tin nhắn", fontSize = 18.sp) },
        text = {
            Column {
                Text(
                    "Báo cáo được gửi tới Ban Giám đốc và Ban Thanh tra. Người gửi tin không biết ai đã báo cáo.",
                    color = TextSecondary, fontSize = 13.sp
                )
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    REPORT_REASONS.forEach { preset ->
                        FilterChip(
                            selected = reason == preset,
                            onClick = { reason = preset },
                            label = { Text(preset, fontSize = 13.sp) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Lý do (ít nhất 5 ký tự)") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = reason.trim().length >= 5,
                onClick = { onSubmit(reason.trim()) },
                colors = ButtonDefaults.buttonColors(containerColor = AccentRed)
            ) { Text("Gửi báo cáo") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MembersSheet(
    members: List<DirectoryUser>,
    ownerCanRemove: Boolean,
    myEmployeeCode: String,
    onDismiss: () -> Unit,
    onRemove: (DirectoryUser) -> Unit,
    onLeave: () -> Unit,
) {
    var confirmRemove by remember { mutableStateOf<DirectoryUser?>(null) }
    var confirmLeave by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = CardDark) {
        Text(
            "Thành viên · ${members.size}",
            fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
        )
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            items(members, key = { it.id }) { member ->
                val isMe = member.employeeCode == myEmployeeCode
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PersonAvatar(member.fullName, size = 40.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (isMe) "${member.fullName} (bạn)" else member.fullName,
                            color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Text("${member.employeeCode} · ${member.department}", color = TextSecondary, fontSize = 12.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (ownerCanRemove && !isMe) {
                        IconButton(onClick = { confirmRemove = member }) {
                            Icon(Icons.Outlined.PersonRemove, contentDescription = "Xóa khỏi nhóm", tint = TextSecondary)
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = BorderDark)
        SheetAction(Icons.AutoMirrored.Outlined.ExitToApp, "Rời nhóm", AccentRed) { confirmLeave = true }
        Spacer(Modifier.height(24.dp))
    }

    confirmRemove?.let { member ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text("Xóa ${member.fullName} khỏi nhóm?") },
            text = { Text("Người này sẽ không đọc được tin nhắn của nhóm nữa.") },
            confirmButton = {
                TextButton(onClick = { confirmRemove = null; onRemove(member) }) { Text("Xóa", color = AccentRed) }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = null }) { Text("Hủy") } }
        )
    }
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Rời nhóm này?") },
            text = { Text("Bạn sẽ không nhận và không đọc được tin nhắn của nhóm nữa, trừ khi được thêm lại.") },
            confirmButton = { TextButton(onClick = { confirmLeave = false; onLeave() }) { Text("Rời nhóm", color = AccentRed) } },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Ở lại") } }
        )
    }
}

/** Nhãn ngày giữa các tin nhắn: "Hôm nay", "Hôm qua" hoặc dd/MM/yyyy. */
@Composable
private fun DayChip(day: String) {
    val fmt = java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.getDefault())
    val today = fmt.format(java.util.Date())
    val yesterday = fmt.format(java.util.Date(System.currentTimeMillis() - 24L * 60 * 60 * 1000))
    val label = when (day) { today -> "Hôm nay"; yesterday -> "Hôm qua"; else -> day }
    Box(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
        Text(label, fontSize = 12.sp, color = TextSecondary, fontWeight = FontWeight.Medium)
    }
}
