package com.atbm.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atbm.app.data.api.NetworkClient
import com.atbm.app.ui.components.AppMessages
import com.atbm.app.data.api.PostReasonRequest
import com.atbm.app.data.api.ReportedPostItem
import com.atbm.app.data.api.ReasonRequest
import com.atbm.app.data.api.ReportedMessageItem
import com.atbm.app.ui.theme.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModerationScreen(token: String, role: String, onNavigateBack: () -> Unit) {
    val bearer = "Bearer $token"
    var reports by remember { mutableStateOf<List<ReportedMessageItem>>(emptyList()) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var approving by remember { mutableStateOf<ReportedMessageItem?>(null) }
    var postReports by remember { mutableStateOf<List<ReportedPostItem>>(emptyList()) }
    var approvingPost by remember { mutableStateOf<ReportedPostItem?>(null) }
    var reason by remember { mutableStateOf("") }
    var refreshKey by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(refreshKey) {
        try {
            val response = NetworkClient.chatApi.getReports(bearer)
            if (response.isSuccessful) reports = response.body().orEmpty()
            else statusMessage = "Không tải được (HTTP ${response.code()})"
            postReports = NetworkClient.identifiedApi.getReportedPosts(bearer).body().orEmpty()
        } catch (e: Exception) {
            statusMessage = "Lỗi kết nối: ${e.localizedMessage}"
        }
    }

    Scaffold(
        containerColor = BgDark,
        topBar = {
            TopAppBar(
                title = { Text("Nội dung ẩn danh bị báo cáo", fontSize = 16.sp, color = TextPrimary) },
                navigationIcon = { IconButton(onClick = onNavigateBack) { Text("←", color = TextPrimary) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = CardDark)
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            statusMessage?.let { item { Text(it, color = AccentAmber, fontSize = 12.sp) } }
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
                        Text(report.conversationName, color = AccentCyan, fontSize = 11.sp)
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
