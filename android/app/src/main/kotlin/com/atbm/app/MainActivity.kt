package com.atbm.app

import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.atbm.app.ui.components.AppMessageHost
import com.atbm.app.data.api.ConversationItem
import com.atbm.app.ui.screens.ChangePasswordScreen
import com.atbm.app.ui.screens.ChatListScreen
import com.atbm.app.ui.screens.MainNavigationBar
import com.atbm.app.ui.screens.MainTabId
import com.atbm.app.data.api.NetworkClient
import com.atbm.app.ui.screens.ChatScreen
import com.atbm.app.ui.screens.LoginScreen
import com.atbm.app.ui.screens.ModerationScreen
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

        // Dọn bản sao bằng chứng còn sót trong cache (các bản cài cũ không xóa sau khi gửi).
        // Activity dựng lại (xoay màn hình…) khi tiến trình còn sống: KHÔNG xóa tệp của hồ sơ đang chờ gửi ngầm.
        val pendingFiles = com.atbm.app.domain.submission.PendingSubmissions.protectedPaths()
        cacheDir.listFiles { f -> listOf("ev_", "evidence", "remux_", "aac_").any { f.name.startsWith(it) } && f.path !in pendingFiles }
            ?.forEach { it.delete() }

        // Địa chỉ máy chủ đã lưu ở "Cài đặt kết nối" (chỉ bản debug)
        com.atbm.app.data.api.NetworkClient.init(applicationContext)

        // Khởi tạo Notification Channel
        com.atbm.app.domain.notification.CaseNotificationManager.initChannel(this)

        // Giao diện nền sáng: biểu tượng thanh trạng thái / điều hướng màu TỐI. Trước đây theme để
        // biểu tượng trắng (theme nền tối cũ) -> giờ, pin gần như vô hình trên nền sáng.
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }

        setContent {
            AtbmTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = BgDark
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        // Màn hình lớn (máy tính bảng): giới hạn bề ngang để ô nhập / dòng chữ không kéo
                        // dài ~1500 px khó đọc. Điện thoại (< 840dp) không bị ảnh hưởng.
                        Box(Modifier.widthIn(max = 840.dp).fillMaxSize()) {
                            AppNavigationRoot()
                        }
                        // Thông báo kết quả thao tác ("Đã đăng bài"...), nổi trên mọi màn hình, tránh bàn phím
                        AppMessageHost(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .imePadding()
                                // Nâng lên khỏi thanh tab dưới (Bảng tin) và ô nhập tin nhắn (Trò chuyện)
                                .padding(start = 12.dp, end = 12.dp, bottom = 88.dp)
                        )
                    }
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
    object ChatList : Screen()
    data class Chat(val conversation: ConversationItem) : Screen()
    object Moderation : Screen()
    data class ChangePassword(val forced: Boolean) : Screen()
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
            // Không lưu nội dung cuộc trò chuyện vào trạng thái phục hồi: quay về danh sách.
            is Screen.ChatList, is Screen.Chat -> listOf("chats")
            is Screen.Moderation -> listOf("moderation")
            is Screen.ChangePassword -> listOf("password", s.forced.toString())
        }
    },
    restore = { v ->
        when (v.firstOrNull()) {
            "newsfeed" -> Screen.Newsfeed(v[1], v[2], v[3])
            "whistleblower" -> Screen.Whistleblower(v[1])
            "vault" -> Screen.Vault
            "chats" -> Screen.ChatList
            "moderation" -> Screen.Moderation
            "password" -> Screen.ChangePassword(v[1].toBoolean())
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

    // Số tin nhắn chưa đọc (huy hiệu tab Trò chuyện), cập nhật mỗi 10 giây khi đã đăng nhập.
    var unreadChat by remember { mutableIntStateOf(0) }
    var moderationPendingCount by remember { mutableIntStateOf(0) }
    var moderationHasUnseen by remember { mutableStateOf(false) }
    val appContext = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(userToken, userRole, userEmpCode) {
        unreadChat = 0
        moderationPendingCount = 0
        moderationHasUnseen = false
        while (userToken.isNotEmpty()) {
            try {
                NetworkClient.chatApi.getUnreadCount("Bearer $userToken").body()?.let { unreadChat = it.count }
            } catch (_: Exception) {}
            if (com.atbm.app.ui.screens.ModerationTracker.canModerate(userRole)) {
                try {
                    com.atbm.app.ui.screens.ModerationTracker.fetchSummary(userToken, userRole)?.let { summary ->
                        val ownerKey = com.atbm.app.data.db.VaultOwner.id ?: userRole
                        moderationPendingCount = summary.pendingForRole
                        moderationHasUnseen = com.atbm.app.ui.screens.ModerationTracker.hasUnseenChange(
                            appContext, ownerKey, summary.snapshotKey
                        )
                    }
                } catch (_: Exception) {}
            }
            kotlinx.coroutines.delay(10_000L)
        }
    }
    // Chấm báo "Hồ sơ có cập nhật": đọc từ kho cục bộ (không gọi mạng), làm mới khi đổi màn hình.
    var vaultUpdates by remember { mutableIntStateOf(0) }
    LaunchedEffect(currentScreen, userEmpCode) {
        vaultUpdates = if (userEmpCode.isEmpty()) 0 else try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.atbm.app.data.db.SecureVaultDatabase(appContext).getUnreadCount()
            }
        } catch (_: Exception) { 0 }
    }
    val toFeed = { currentScreen = Screen.Newsfeed(userToken, userRole, userEmpCode) }
    val mainBar: @Composable (MainTabId) -> Unit = { tab ->
        MainNavigationBar(
            current = tab,
            unreadChat = unreadChat,
            vaultHasUpdate = vaultUpdates > 0,
            onFeed = { if (tab != MainTabId.FEED) toFeed() },
            onChat = { if (tab != MainTabId.CHAT) currentScreen = Screen.ChatList },
            onReport = { if (tab != MainTabId.REPORT) currentScreen = Screen.Whistleblower(userToken) },
            onVault = { if (tab != MainTabId.VAULT) currentScreen = Screen.Vault },
            chatHasDot = moderationPendingCount > 0 || moderationHasUnseen,
        )
    }

    // Nút Back của hệ thống: về màn hình cha thay vì thoát app (trước đây Back trong khung chat
    // đóng luôn ứng dụng). Màn hình con tự khai báo BackHandler riêng (vd. đang gửi tố giác) được ưu tiên.
    val parentScreen: Screen? = when (val s = currentScreen) {
        is Screen.Chat, is Screen.Moderation -> Screen.ChatList
        is Screen.ChatList, is Screen.Whistleblower -> Screen.Newsfeed(userToken, userRole, userEmpCode)
        is Screen.Vault -> if (userToken.isNotEmpty()) Screen.Newsfeed(userToken, userRole, userEmpCode) else Screen.Login
        is Screen.ChangePassword -> if (s.forced) null else Screen.Newsfeed(userToken, userRole, userEmpCode)
        is Screen.Login, is Screen.Newsfeed -> null
    }
    androidx.activity.compose.BackHandler(enabled = parentScreen != null) {
        parentScreen?.let { currentScreen = it }
    }

    when (val s = currentScreen) {
        is Screen.Login -> {
            LoginScreen(
                onLoginSuccess = { token, role, empCode, mustChangePassword ->
                    com.atbm.app.data.db.VaultOwner.set(empCode)
                    userToken = token
                    userRole = role
                    userEmpCode = empCode
                    currentScreen = if (mustChangePassword) Screen.ChangePassword(forced = true)
                    else Screen.Newsfeed(token, role, empCode)
                }
            )
        }

        is Screen.Newsfeed -> {
            RequestNotificationPermissionOnce()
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
                onNavigateToChat = {
                    currentScreen = Screen.ChatList
                },
                onChangePassword = {
                    currentScreen = Screen.ChangePassword(forced = false)
                },
                onVaultUpdates = { vaultUpdates = it },
                bottomBar = { mainBar(MainTabId.FEED) },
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
                },
                bottomBar = { mainBar(MainTabId.REPORT) }
            )
        }

        is Screen.ChangePassword -> {
            ChangePasswordScreen(
                token = userToken,
                forced = s.forced,
                onDone = { newToken ->
                    userToken = newToken
                    currentScreen = Screen.Newsfeed(newToken, userRole, userEmpCode)
                },
                onCancel = {
                    if (s.forced) {
                        com.atbm.app.data.db.VaultOwner.clear()
                        userToken = ""
                        userRole = ""
                        userEmpCode = ""
                        currentScreen = Screen.Login
                    } else {
                        currentScreen = Screen.Newsfeed(userToken, userRole, userEmpCode)
                    }
                }
            )
        }

        is Screen.ChatList -> {
            ChatListScreen(
                token = userToken,
                role = userRole,
                onOpenConversation = { currentScreen = Screen.Chat(it) },
                onOpenModeration = { currentScreen = Screen.Moderation },
                onNavigateBack = { currentScreen = Screen.Newsfeed(userToken, userRole, userEmpCode) },
                bottomBar = { mainBar(MainTabId.CHAT) },
                moderationPendingCount = moderationPendingCount,
                moderationHasDot = moderationHasUnseen,
            )
        }

        is Screen.Chat -> {
            ChatScreen(
                token = userToken,
                employeeCode = userEmpCode,
                conversation = s.conversation,
                onNavigateBack = { currentScreen = Screen.ChatList }
            )
        }

        is Screen.Moderation -> {
            ModerationScreen(
                token = userToken,
                role = userRole,
                onNavigateBack = { currentScreen = Screen.ChatList },
                onModerationSynced = { pending, unseen ->
                    moderationPendingCount = pending
                    moderationHasUnseen = unseen
                },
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
                bottomBar = { if (userToken.isNotEmpty()) mainBar(MainTabId.VAULT) },
                showBack = userToken.isEmpty(),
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


/**
 * Android 13+ (API 33): app phải XIN quyền gửi thông báo lúc chạy, nếu không thông báo "Bạn có thông
 * báo mới" (khi Ban Thanh tra phản hồi) không bao giờ hiện. Trước đây app không xin -> trên máy thật
 * quyền luôn bị tắt (phát hiện khi thử trên Samsung SM-X710, Android 16). Hỏi một lần mỗi phiên;
 * người dùng từ chối thì hệ thống tự ngừng hỏi.
 */
@Composable
private fun RequestNotificationPermissionOnce() {
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) return
    val context = androidx.compose.ui.platform.LocalContext.current
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { }
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.POST_NOTIFICATIONS
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!granted && !asked) {
            asked = true
            launcher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
