package com.atbm.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atbm.app.data.api.ChangePasswordRequest
import com.atbm.app.data.api.NetworkClient
import com.atbm.app.ui.components.DisplayText
import com.atbm.app.ui.components.AppMessages
import com.atbm.app.ui.theme.*
import kotlinx.coroutines.launch
import org.json.JSONObject

/** `forced` = đang dùng mật khẩu khởi tạo, phải đổi mới dùng được app. */
@Composable
fun ChangePasswordScreen(
    token: String,
    forced: Boolean,
    onDone: (newToken: String) -> Unit,
    onCancel: () -> Unit
) {
    var current by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Đổi mật khẩu", fontSize = 22.sp, color = TextPrimary)
        if (forced) {
            Text("Bạn đang dùng mật khẩu khởi tạo. Hãy đặt mật khẩu riêng để tiếp tục.", color = AccentAmber, fontSize = 13.sp)
        }
        PasswordField("Mật khẩu hiện tại", current) { current = it }
        PasswordField("Mật khẩu mới (ít nhất 8 ký tự, có chữ và số)", newPassword) { newPassword = it }
        PasswordField("Nhập lại mật khẩu mới", confirm) { confirm = it }
        message?.let { Text(it, color = AccentRed, fontSize = 13.sp) }
        Button(
            modifier = Modifier.fillMaxWidth(),
            enabled = !isSaving && current.isNotEmpty() && newPassword.isNotEmpty() && confirm.isNotEmpty(),
            onClick = {
                if (newPassword != confirm) {
                    message = "Hai lần nhập mật khẩu mới không khớp."
                    return@Button
                }
                scope.launch {
                    isSaving = true
                    try {
                        val response = NetworkClient.commsApi.changePassword(
                            "Bearer $token", ChangePasswordRequest(current, newPassword)
                        )
                        val newToken = response.body()?.accessToken
                        if (response.isSuccessful && newToken != null) {
                            AppMessages.success("Đã đổi mật khẩu.")
                            onDone(newToken)
                        }
                        else message = serverMessage(response.errorBody()?.string())
                    } catch (e: Exception) {
                        message = DisplayText.networkError(e)
                    } finally {
                        isSaving = false
                    }
                }
            }
        ) { Text("Đổi mật khẩu") }
        TextButton(onClick = onCancel) { Text(if (forced) "Đăng xuất" else "Quay lại") }
    }
}

@Composable
private fun PasswordField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth()
    )
}

private fun serverMessage(body: String?): String =
    try {
        JSONObject(body.orEmpty()).getString("detail")
    } catch (_: Exception) {
        "Không đổi được mật khẩu."
    }
