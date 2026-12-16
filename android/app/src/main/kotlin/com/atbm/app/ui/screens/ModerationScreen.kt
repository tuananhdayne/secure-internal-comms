package com.atbm.app.ui.screens

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atbm.app.data.api.NetworkClient
import com.atbm.app.data.api.PostReasonRequest
import com.atbm.app.data.api.ReasonRequest
import com.atbm.app.data.api.ReportedMessageItem
import com.atbm.app.data.api.ReportedPostItem
import com.atbm.app.data.db.VaultOwner
import com.atbm.app.ui.components.AppMessages
import com.atbm.app.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal data class ModerationSummary(
    val pendingForRole: Int,
    val snapshotKey: String,
)

internal object ModerationTracker {
    private const val PREFS = "atbm_moderation_seen"
    private const val MODERATION_POLL_MS = 10_000L

    fun canModerate(role: String): Boolean =
        role == "BOARD_DIRECTOR" || role == "COMPLIANCE_OFFICER"

    fun summarize(
        role: String,
        posts: List<ReportedPostItem>,
        messages: List<ReportedMessageItem>,
    ): ModerationSummary {
        val pending = posts.count { role !in it.approvedRoles } +
            messages.count { role !in it.approvedRoles }
        val postsPart = posts.sortedBy { it.postId }
            .joinToString("|") { "P:${it.postId}:${it.approvedRoles.size}:${it.reportReasons.size}:${it.revealedAuthor != null}" }
        val msgsPart = messages.sortedBy { it.messageId }
            .joinToString("|") { "M:${it.messageId}:${it.approvedRoles.size}:${it.reportReasons.size}:${it.revealedSender != null}" }
        return ModerationSummary(pendingForRole = pending, snapshotKey = "$postsPart#$msgsPart")
    }

    private fun seenKey(ownerKey: String) = "seen_$ownerKey"

    fun hasUnseenChange(context: Context, ownerKey: String, snapshotKey: String): Boolean {
        if (snapshotKey == "#") return false
        val saved = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(seenKey(ownerKey), null)
        return saved != snapshotKey
    }

    fun markSeen(context: Context, ownerKey: String, snapshotKey: String) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(seenKey(ownerKey), snapshotKey)
            .apply()
    }

    suspend fun fetchSummary(token: String, role: String): ModerationSummary? {
        if (token.isBlank() || !canModerate(role)) return null
        val bearer = "Bearer $token"
        val msgResp = NetworkClient.chatApi.getReports(bearer)
        val postResp = NetworkClient.identifiedApi.getReportedPosts(bearer)
        if (!msgResp.isSuccessful && !postResp.isSuccessful) return null
        return summarize(
            role = role,
            posts = postResp.body().orEmpty(),
            messages = msgResp.body().orEmpty(),
        )
    }

    fun pollIntervalMs(): Long = MODERATION_POLL_MS
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModerationScreen(
    token: String,
    role: String,
    onNavigateBack: () -> Unit,
    onModerationSynced: (pendingForRole: Int, hasUnseen: Boolean) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val ownerKey = VaultOwner.id ?: role
    val bearer = "Bearer $token"
    var reports by remember { mutableStateOf<List<ReportedMessageItem>>(emptyList()) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var approving by remember { mutableStateOf<ReportedMessageItem?>(null) }
    var postReports by remember { mutableStateOf<List<ReportedPostItem>>(emptyList()) }
    var approvingPost by remember { mutableStateOf<ReportedPostItem?>(null) }
    var reason by remember { mutableStateOf("") }
    var refreshKey by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    suspend fun loadReports() {
        try {
            val response = NetworkClient.chatApi.getReports(bearer)
            if (response.isSuccessful) {
                reports = response.body().orEmpty()
                statusMessage = null
            } else {
                statusMessage = "Không tải được (HTTP ${response.code()})"
            }
            val postsResp = NetworkClient.identifiedApi.getReportedPosts(bearer)
            if (postsResp.isSuccessful) {
                postReports = postsResp.body().orEmpty()
            }
            val summary = ModerationTracker.summarize(role, postReports, reports)
            ModerationTracker.markSeen(context, ownerKey, summary.snapshotKey)
            onModerationSynced(summary.pendingForRole, false)
        } catch (e: Exception) {
            statusMessage = "Lỗi kết nối: ${e.localizedMessage}"
        }
    }

    LaunchedEffect(refreshKey) {
        while (true) {
            loadReports()
            delay(ModerationTracker.pollIntervalMs())
        }
    }

    Scaffold(
        containerColor = BgDark,
        topBar = {
            TopAppBar(
                title = { Text("Nội dung ẩn danh bị báo cáo", fontSize = 16.sp, color = TextPrimary) },
                navigationIcon = { IconButton(onClick = onNavigateBack) { Text("←", color = TextPrimary) } },
                actions = {
                    IconButton(onClick = { refreshKey++ }) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Làm mới", tint = TextPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = CardDark)
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            statusMessage?.let { item { Text(it, color = AccentAmber, fontSize = 12.sp) } }
            if (statusMessage == null && postReports.isEmpty() && reports.isEmpty()) {
                item {
                    Text(
                        "Chưa có bài viết hoặc tin nhắn ẩn danh nào bị báo cáo.",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
            items(postReports, key = { "post-${it.postId}" }) { report ->
                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = CardDark)) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Bài viết: ${report.title}", color = AccentCyan, fontSize = 12.sp)
                        Text(report.content, color = TextPrimary)
                        Text("Lý do: ${report.reportReasons.joinToString("; ")}", color = TextSecondary, fontSize = 12.sp)
                        Text("Đã đồng ý: ${report.approvedRoles.size}/2", color = TextSecondary, fontSize = 12.sp)
                        val author = report.revealedAuthor
                        if (author != null) {
                            Text("Người đăng: ${author.fullName} (${author.employeeCode})", color = AccentRed)
                        } else if (role !in report.approvedRoles) {
                            Button(onClick = { approvingPost = report }) { Text("Đồng ý mở danh tính") }
                        }
                    }
                }
            }
            items(reports, key = { it.messageId }) { report ->
                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = CardDark)) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Nhóm: ${report.conversationName}", color = AccentCyan, fontSize = 12.sp)
                        Text(report.content, color = TextPrimary)
                        Text("Lý do: ${report.reportReasons.joinToString("; ")}", color = TextSecondary, fontSize = 12.sp)
                        Text("Đã đồng ý: ${report.approvedRoles.size}/2", color = TextSecondary, fontSize = 12.sp)
                        val sender = report.revealedSender
                        if (sender != null) {
                            Text("Người gửi: ${sender.fullName} (${sender.employeeCode})", color = AccentRed)
                        } else if (role !in report.approvedRoles) {
                            Button(onClick = { approving = report }) { Text("Đồng ý mở danh tính") }
                        }
                    }
                }
            }
        }
    }

    approvingPost?.let { report ->
        AlertDialog(
            onDismissRequest = { approvingPost = null },
            title = { Text("Lý do mở danh tính", fontSize = 16.sp) },
            text = {
                OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Tối thiểu 5 ký tự") })
            },
            confirmButton = {
                Button(enabled = reason.trim().length >= 5, onClick = {
                    val submittedReason = reason.trim()
                    approvingPost = null
                    reason = ""
                    scope.launch {
                        try {
                            val response = NetworkClient.identifiedApi.approvePostUnmask(
                                bearer, report.postId, PostReasonRequest(submittedReason)
                            )
                            if (response.isSuccessful) AppMessages.success("Đã ghi nhận phê duyệt của bạn.")
                            else statusMessage = "Không phê duyệt được."
                            refreshKey++
                        } catch (e: Exception) {
                            statusMessage = "Lỗi kết nối: ${e.localizedMessage}"
                        }
                    }
                }) { Text("Đồng ý") }
            },
            dismissButton = { TextButton(onClick = { approvingPost = null }) { Text("Hủy") } }
        )
    }

    approving?.let { report ->
        AlertDialog(
            onDismissRequest = { approving = null },
            title = { Text("Lý do mở danh tính", fontSize = 16.sp) },
            text = {
                OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Tối thiểu 5 ký tự") })
            },
            confirmButton = {
                Button(enabled = reason.trim().length >= 5, onClick = {
                    val submittedReason = reason.trim()
                    approving = null
                    reason = ""
                    scope.launch {
                        try {
                            val response = NetworkClient.chatApi.approveUnmask(
                                bearer, report.messageId, ReasonRequest(submittedReason)
                            )
                            if (response.isSuccessful) AppMessages.success("Đã ghi nhận phê duyệt của bạn.")
                            else statusMessage = "Không phê duyệt được."
                            refreshKey++
                        } catch (e: Exception) {
                            statusMessage = "Lỗi kết nối: ${e.localizedMessage}"
                        }
                    }
                }) { Text("Đồng ý") }
            },
            dismissButton = { TextButton(onClick = { approving = null }) { Text("Hủy") } }
        )
    }
}
