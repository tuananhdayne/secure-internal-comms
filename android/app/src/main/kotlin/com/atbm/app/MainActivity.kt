package com.atbm.app

import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import com.atbm.app.ui.screens.LoginScreen
import com.atbm.app.ui.screens.NewsfeedScreen
import com.atbm.app.ui.screens.VaultScreen
import com.atbm.app.ui.screens.WhistleblowerScreen
import com.atbm.app.ui.theme.AtbmTheme
import com.atbm.app.ui.theme.BgDark

/**
 * Main Activity của ứng dụng ATBM Secure Communications & Whistleblower Engine.
 * 
 * NGUYÊN TẮC BẢO MẬT & HARDENING:
 * 1. Bật FLAG_SECURE ở cấp Window (CHỈ bản release): Ngăn chặn Android chụp ảnh màn hình, quay video
 *    màn hình hoặc lưu thumbnail trong Task Switcher gần đây. Bản debug không bật để chụp ảnh app
 *    phục vụ tài liệu / kiểm thử.
 * 2. Tắt Autofill cho toàn bộ cửa sổ: dịch vụ tự điền / quản lý mật khẩu của hệ thống (vd. ColorOS
 *    "Lưu mật khẩu này?") không được đọc nội dung các ô nhập — gồm cả nội dung tố giác.
 * 3. Quản lý trạng thái chuyển đổi màn hình type-safe trong Jetpack Compose.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // CHỐNG CHỤP / QUAY MÀN HÌNH (ANTI-SCREENSHOT HARDENING) — chỉ bản release
        if (!BuildConfig.DEBUG) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        }

        // KHÔNG CHO DỊCH VỤ TỰ ĐIỀN ĐỌC Ô NHẬP (tài khoản, nội dung tố giác, tin nhắn)
        window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS

        // Dọn bản sao bằng chứng còn sót trong cache (các bản cài cũ không xóa sau khi gửi)
        cacheDir.listFiles { f -> f.name.startsWith("ev_") || f.name.startsWith("evidence") }
            ?.forEach { it.delete() }

        // Địa chỉ máy chủ đã lưu ở "Cài đặt kết nối" (chỉ bản debug)
        com.atbm.app.data.api.NetworkClient.init(applicationContext)

        // Khởi tạo Notification Channel
        com.atbm.app.domain.notification.CaseNotificationManager.initChannel(this)

        setContent {
            AtbmTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = BgDark
                ) {
                    AppNavigationRoot()
                }
            }
        }
    }
}

sealed class Screen {
    object Login : Screen()
    data class Newsfeed(val token: String, val role: String, val employeeCode: String) : Screen()
    data class Whistleblower(val token: String) : Screen()
    object Vault : Screen()
}

/**
 * Lưu màn hình hiện tại vào trạng thái phục hồi của Activity. Khi người dùng mở trình chọn ảnh/tệp,
 * app chuyển xuống nền và hệ thống có thể đóng tiến trình để lấy RAM (hay gặp trên ColorOS/MIUI);
 * lúc quay lại, Android dựng lại Activity — nếu chỉ dùng `remember` app sẽ về màn đăng nhập và
 * mất tố giác đang soạn. Trạng thái này chỉ nằm trong bộ nhớ của hệ thống, không ghi ra tệp,
 * và bị xóa khi người dùng đóng hẳn app (vuốt khỏi danh sách gần đây) hoặc đăng xuất.
 */
private val ScreenSaver = Saver<Screen, List<String>>(
    save = { s ->
        when (s) {
            is Screen.Login -> listOf("login")
            is Screen.Newsfeed -> listOf("newsfeed", s.token, s.role, s.employeeCode)
            is Screen.Whistleblower -> listOf("whistleblower", s.token)
            is Screen.Vault -> listOf("vault")
        }
    },
    restore = { v ->
        when (v.firstOrNull()) {
            "newsfeed" -> Screen.Newsfeed(v[1], v[2], v[3])
            "whistleblower" -> Screen.Whistleblower(v[1])
            "vault" -> Screen.Vault
            else -> Screen.Login
        }
    }
)

@Composable
fun AppNavigationRoot() {
    var currentScreen by rememberSaveable(stateSaver = ScreenSaver) { mutableStateOf<Screen>(Screen.Login) }
    var userToken by rememberSaveable { mutableStateOf("") }
    var userRole by rememberSaveable { mutableStateOf("") }
    var userEmpCode by rememberSaveable { mutableStateOf("") }

    // Kho tố giác gắn với tài khoản đang đăng nhập (cả khi phiên được khôi phục sau khi app bị đóng nền)
    com.atbm.app.data.db.VaultOwner.set(userEmpCode)

    when (val s = currentScreen) {
        is Screen.Login -> {
            LoginScreen(
                onLoginSuccess = { token, role, empCode ->
                    com.atbm.app.data.db.VaultOwner.set(empCode)
                    userToken = token
                    userRole = role
                    userEmpCode = empCode
                    currentScreen = Screen.Newsfeed(token, role, empCode)
                }
            )
        }

        is Screen.Newsfeed -> {
            NewsfeedScreen(
                token = s.token,
                employeeCode = s.employeeCode,
                role = s.role,
                onNavigateToWhistleblower = {
                    currentScreen = Screen.Whistleblower(s.token)
                },
                onNavigateToVault = {
                    currentScreen = Screen.Vault
                },
                onLogout = {
                    com.atbm.app.data.db.VaultOwner.clear()
                    userToken = ""
                    userRole = ""
                    userEmpCode = ""
                    currentScreen = Screen.Login
                }
            )
        }

        is Screen.Whistleblower -> {
            WhistleblowerScreen(
                token = s.token,
                onNavigateBack = {
                    currentScreen = Screen.Newsfeed(userToken, userRole, userEmpCode)
                },
                onSubmissionSuccess = { _ ->
                    currentScreen = Screen.Vault
                }
            )
        }

        is Screen.Vault -> {
            VaultScreen(
                onNavigateBack = {
                    if (userToken.isNotEmpty()) {
                        currentScreen = Screen.Newsfeed(userToken, userRole, userEmpCode)
                    } else {
                        currentScreen = Screen.Login
                    }
                },
                onPanicWiped = {
                    // Khi kích hoạt Panic PIN: Xóa sạch phiên và chuyển về màn hình đăng nhập
                    com.atbm.app.data.db.VaultOwner.clear()
                    userToken = ""
                    userRole = ""
                    userEmpCode = ""
                    currentScreen = Screen.Login
                }
            )
        }
    }
}
