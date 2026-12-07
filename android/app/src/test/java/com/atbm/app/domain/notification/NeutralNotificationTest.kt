package com.atbm.app.domain.notification

import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Thông báo hệ thống hiện ra ngoài ứng dụng (thanh thông báo, đồng hồ, xe ô tô...), ai nhìn thấy điện thoại
 * cũng đọc được. Nội dung không được cho biết chủ máy là người tố giác hoặc chứa mã hồ sơ.
 */
class NeutralNotificationTest {

    private val forbidden = listOf("tố giác", "to giac", "thanh tra", "hồ sơ", "phản hồi", "#", "case")

    @Test
    fun notificationTextDoesNotRevealWhistleblowing() {
        for (text in listOf(CaseNotificationManager.NEUTRAL_TITLE, CaseNotificationManager.NEUTRAL_TEXT)) {
            val lower = text.lowercase()
            for (word in forbidden) {
                assertFalse("Thông báo chứa từ lộ thông tin '$word': $text", lower.contains(word))
            }
        }
    }

    @Test
    fun notificationTextHasNoDigits() {
        // Không có số -> không thể chứa mã hồ sơ hay số lượng hồ sơ.
        val text = CaseNotificationManager.NEUTRAL_TITLE + CaseNotificationManager.NEUTRAL_TEXT
        assertFalse("Thông báo chứa chữ số: $text", text.any(Char::isDigit))
    }
}
