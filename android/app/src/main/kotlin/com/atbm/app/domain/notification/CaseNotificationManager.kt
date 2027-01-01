package com.atbm.app.domain.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import com.atbm.app.data.api.NetworkClient
import com.atbm.app.data.db.SecureVaultDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Trình Quản Lý Thông Báo Độc Lập & Cập Nhật Hồ Sơ (Zero-Knowledge In-App & Local Notifications).
 * 
 * NGUYÊN TẮC BẢO MẬT & ZERO-KNOWLEDGE:
 * 1. Không dùng FCM token liên kết hồ sơ trên Server (chống de-anonymize nhân viên tố giác).
 * 2. Tra cứu định kỳ / sự kiện bằng các endpoint ẩn danh không mang Bearer Token hoặc định danh thiết bị.
 * 3. Tự động so sánh số lượng phản hồi và trạng thái thụ lý với bộ đệm SQLCipher.
 * 4. Kích hoạt Local System Notification trên máy người dùng khi có tin nhắn mới hoặc thay đổi trạng thái.
 */
object CaseNotificationManager {

    /*
     * THÔNG BÁO KHÔNG ĐƯỢC LÀM LỘ NGƯỜI TỐ GIÁC:
     * - Nội dung trung tính, KHÔNG có mã hồ sơ (Ban Thanh tra thấy cùng mã trên cổng web -> ai thấy
     *   thông báo là ghép được người với hồ sơ) và không nhắc tới "tố giác" / "Ban Thanh tra".
     * - VISIBILITY_SECRET: không hiện gì trên màn hình khóa.
     * - Gộp mọi cập nhật thành MỘT thông báo cố định (không lộ số lượng hồ sơ).
     * - IMPORTANCE_DEFAULT: không bật pop-up (heads-up) đè lên màn hình khi người khác đang nhìn.
     */
    const val CHANNEL_ID = "atbm_general"
    private const val LEGACY_CHANNEL_ID = "atbm_case_notifications"
    private const val CHANNEL_NAME = "Thông báo chung"
    private const val CHANNEL_DESC = "Thông báo từ Cổng Nội Bộ"
    private const val NOTIFICATION_ID = 1001

    internal const val NEUTRAL_TITLE = "Cổng Nội Bộ"
    internal const val NEUTRAL_TEXT = "Bạn có thông báo mới. Mở ứng dụng để xem."

    /**
     * Khởi tạo Notification Channel (minSdk 26 nên luôn có channel).
     * Mức hiển thị trên màn hình khóa của kênh không đổi được sau khi tạo, nên dùng kênh mới và xóa
     * kênh cũ "Cập nhật tố giác" (đã tạo ở bản trước với mức hiển thị mặc định).
     */
    fun initChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        manager.deleteNotificationChannel(LEGACY_CHANNEL_ID)
        val channel = NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = CHANNEL_DESC
            lockscreenVisibility = Notification.VISIBILITY_SECRET
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * Hiện thông báo trung tính "có thông báo mới" (luôn cùng nội dung, cùng ID).
     */
    fun showNeutralNotification(context: Context) {
        initChannel(context)
        try {
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(com.atbm.app.R.drawable.ic_stat_shield)
                .setColor(0xFF2547D0.toInt())
                .setContentTitle(NEUTRAL_TITLE)
                .setContentText(NEUTRAL_TEXT)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setAutoCancel(true)

            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.notify(NOTIFICATION_ID, builder.build())
        } catch (_: Exception) {
            // Bảo vệ không crash nếu quyền bị chặn
        }
    }

    /** Gỡ mọi thông báo của app (dùng khi xóa nhanh dữ liệu). */
    fun cancelAll(context: Context) {
        try {
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.cancelAll()
        } catch (_: Exception) {
        }
    }

    /**
     * Đồng bộ kiểm tra trạng thái toàn bộ hồ sơ trong Secure Vault cục bộ.
     * Trả về tổng số hồ sơ có cập nhật chưa đọc.
     */
    suspend fun checkCaseUpdates(context: Context): Int = withContext(Dispatchers.IO) {
        val vault = SecureVaultDatabase(context)
        val cases = try {
            vault.failStalePending(com.atbm.app.domain.submission.PendingSubmissions::isActive)
            vault.getAllCases()
        } catch (_: Exception) {
            emptyList()
        }

        if (cases.isEmpty()) {
            return@withContext 0
        }

        var unreadCount = 0
        var anyUpdate = false

        for (c in cases) {
            if (SecureVaultDatabase.isLocalOnly(c.status)) continue  // chưa tới máy chủ: không hỏi
            try {
                val resp = NetworkClient.anonymousApi.getCaseStatus(c.caseToken)
                if (resp.isSuccessful && resp.body() != null) {
                    val detail = resp.body()!!
                    val serverMsgCount = detail.messages.size
                    val statusChanged = (detail.status != c.status)
                    val hasNewMessages = (serverMsgCount > c.lastMessageCount)

                    // Máy chủ vừa nhận hồ sơ (SUBMITTED -> PENDING) chưa phải là phản hồi của Ban Thanh tra:
                    // chỉ đồng bộ trạng thái, không bật nhãn "Có cập nhật mới" và không thông báo.
                    val justReceived = c.status.isNullOrBlank() || c.status == "SUBMITTED"
                    val officerUpdate = hasNewMessages ||
                        (statusChanged && !(justReceived && detail.status == "PENDING"))

                    if (statusChanged || hasNewMessages) {
                        vault.updateCaseSync(
                            caseToken = c.caseToken,
                            newStatus = detail.status,
                            newMessageCount = serverMsgCount,
                            hasNewUpdate = officerUpdate
                        )

                        if (officerUpdate) anyUpdate = true
                    }
                }
            } catch (_: Exception) {
                // Tiếp tục kiểm tra các case khác nếu lỗi mạng
            }
        }

        if (anyUpdate) showNeutralNotification(context)

        unreadCount = try {
            vault.getUnreadCount()
        } catch (_: Exception) {
            0
        }

        unreadCount
    }
}
