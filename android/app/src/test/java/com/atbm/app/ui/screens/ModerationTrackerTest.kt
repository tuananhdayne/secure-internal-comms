package com.atbm.app.ui.screens

import com.atbm.app.data.api.DirectoryUser
import com.atbm.app.data.api.ReportedMessageItem
import com.atbm.app.data.api.ReportedPostItem
import com.atbm.app.data.api.RevealedAuthor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModerationTrackerTest {

    @Test
    fun canModerateAllowsOnlyBoardAndCompliance() {
        assertTrue(ModerationTracker.canModerate("BOARD_DIRECTOR"))
        assertTrue(ModerationTracker.canModerate("COMPLIANCE_OFFICER"))
        assertFalse(ModerationTracker.canModerate("EMPLOYEE"))
        assertFalse(ModerationTracker.canModerate("SYSTEM_ADMIN"))
    }

    @Test
    fun summarizeCountsPendingReportsForCurrentRole() {
        val posts = listOf(
            ReportedPostItem(
                postId = 1,
                title = "P1",
                content = "C1",
                reportReasons = listOf("spam"),
                approvedRoles = emptyList(),
                revealedAuthor = null,
            ),
            ReportedPostItem(
                postId = 2,
                title = "P2",
                content = "C2",
                reportReasons = listOf("toxic"),
                approvedRoles = listOf("BOARD_DIRECTOR"),
                revealedAuthor = null,
            ),
        )
        val messages = listOf(
            ReportedMessageItem(
                messageId = 10,
                conversationName = "Nhom",
                content = "M1",
                reportReasons = listOf("offensive"),
                approvedRoles = listOf("BOARD_DIRECTOR", "COMPLIANCE_OFFICER"),
                revealedSender = DirectoryUser(2, "NV001", "Nhan vien", "IT"),
            ),
        )

        val board = ModerationTracker.summarize("BOARD_DIRECTOR", posts, messages)
        val compliance = ModerationTracker.summarize("COMPLIANCE_OFFICER", posts, messages)

        assertEquals(1, board.pendingForRole)       // chỉ còn postId=1 chưa duyệt
        assertEquals(2, compliance.pendingForRole)  // còn postId=1 và postId=2 chưa duyệt
    }

    @Test
    fun snapshotKeyChangesWhenApprovalOrReportArrives() {
        val initial = ModerationTracker.summarize(
            "BOARD_DIRECTOR",
            listOf(ReportedPostItem(1, "P1", "C1", listOf("r1"), listOf("BOARD_DIRECTOR"), null)),
            emptyList(),
        )
        val afterSecondApproval = ModerationTracker.summarize(
            "BOARD_DIRECTOR",
            listOf(
                ReportedPostItem(
                    1, "P1", "C1", listOf("r1"),
                    listOf("BOARD_DIRECTOR", "COMPLIANCE_OFFICER"),
                    RevealedAuthor("NV001", "Nhan vien"),
                )
            ),
            emptyList(),
        )
        assertNotEquals(initial.snapshotKey, afterSecondApproval.snapshotKey)
    }
}
