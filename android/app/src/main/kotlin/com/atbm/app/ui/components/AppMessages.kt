package com.atbm.app.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.atbm.app.ui.theme.TextPrimary
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest

/**
 * Thông báo ngắn trong ứng dụng ("Đã đăng bài", "Đã gửi báo cáo"...), hiện ở cuối màn hình rồi tự ẩn.
 *
 * Gọi từ bất kỳ đâu: `AppMessages.success("Đã đăng bài.")` / `AppMessages.error("...")`.
 * Thông báo vẫn hiện khi thao tác xong và app chuyển sang màn khác (vd. đổi mật khẩu xong về bảng tin),
 * vì [AppMessageHost] nằm ở gốc, ngoài mọi màn hình.
 *
 * KHÔNG dùng sau khi xóa nhanh dữ liệu khẩn cấp: người đang ép buộc mở máy không được thấy dấu hiệu
 * nào cho biết vừa có dữ liệu bị xóa.
 */
object AppMessages {
    enum class Kind { SUCCESS, ERROR, CLEAR }

    data class Message(val text: String, val kind: Kind)

    private val _events = MutableSharedFlow<Message>(
        extraBufferCapacity = 4,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val events = _events.asSharedFlow()

    fun success(text: String) {
        _events.tryEmit(Message(text, Kind.SUCCESS))
    }

    fun error(text: String) {
        _events.tryEmit(Message(text, Kind.ERROR))
    }

    /** Gỡ ngay thông báo đang hiện (dùng khi xóa nhanh dữ liệu: không để lại "Đã gửi tố giác..." trên màn hình). */
    fun clear() {
        _events.tryEmit(Message("", Kind.CLEAR))
    }
}

private class AppSnackbarVisuals(val message0: AppMessages.Message) : SnackbarVisuals {
    override val message: String = message0.text
    override val actionLabel: String? = null
    override val withDismissAction: Boolean = false
    override val duration: SnackbarDuration =
        if (message0.kind == AppMessages.Kind.ERROR) SnackbarDuration.Long else SnackbarDuration.Short
}

/** Đặt một lần ở gốc giao diện (MainActivity). Thông báo mới thay thông báo đang hiện. */
@Composable
fun AppMessageHost(modifier: Modifier = Modifier) {
    val hostState = remember { SnackbarHostState() }
    LaunchedEffect(hostState) {
        // collectLatest: thông báo mới hủy ngay thông báo đang hiện (showSnackbar bị hủy thì tự ẩn),
        // nên clear() có hiệu lực tức thì thay vì chờ thông báo cũ hết giờ.
        AppMessages.events.collectLatest { msg ->
            hostState.currentSnackbarData?.dismiss()
            if (msg.kind != AppMessages.Kind.CLEAR) hostState.showSnackbar(AppSnackbarVisuals(msg))
        }
    }
    SnackbarHost(hostState, modifier) { data ->
        val msg = (data.visuals as? AppSnackbarVisuals)?.message0
        val isError = msg?.kind == AppMessages.Kind.ERROR
        Snackbar(containerColor = TextPrimary, contentColor = Color.White) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (isError) Icons.Outlined.ErrorOutline else Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    tint = if (isError) Color(0xFFF87171) else Color(0xFF34D399), // đỏ/xanh sáng, đủ tương phản trên nền tối
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(data.visuals.message)
            }
        }
    }
}
