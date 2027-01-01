package com.atbm.app.domain.submission

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class PendingSubmissionsTest {

    private fun tempFile(): File = File.createTempFile("ev_", ".bin").apply { writeBytes(ByteArray(1000) { 7 }) }

    private fun token() = "CASE-" + UUID.randomUUID()

    private fun waitUntil(cond: () -> Boolean) = runBlocking {
        repeat(300) { if (cond()) return@runBlocking; delay(10) }
        throw AssertionError("hết thời gian chờ")
    }

    @Test
    fun sentReportsResultAndShredsTempFiles() {
        val f = tempFile()
        val t = token()
        val result = AtomicReference<PendingSubmissions.Outcome?>()
        PendingSubmissions.start(t, "owner-a", listOf(f), 50, send = { true }, onDone = { result.set(it) })
        assertTrue(PendingSubmissions.isActive(t))
        assertTrue(f.path in PendingSubmissions.protectedPaths())  // MainActivity không được dọn
        waitUntil { !PendingSubmissions.isActive(t) }
        assertEquals(PendingSubmissions.Outcome.SENT, result.get())
        assertFalse(f.exists())
    }

    @Test
    fun sendErrorBecomesFailed() {
        val f = tempFile()
        val t = token()
        val result = AtomicReference<PendingSubmissions.Outcome?>()
        PendingSubmissions.start(t, "owner-a", listOf(f), 10, send = { throw java.io.IOException("mất mạng") }, onDone = { result.set(it) })
        waitUntil { !PendingSubmissions.isActive(t) }
        assertEquals(PendingSubmissions.Outcome.FAILED, result.get())
        assertFalse(f.exists())
    }

    @Test
    fun cancelForWipedOwnerDoesNotSendOrReportButShredsFiles() {
        val mine = tempFile()
        val other = tempFile()
        val tMine = token()
        val tOther = token()
        val sent = AtomicBoolean(false)
        val mineResult = AtomicReference<PendingSubmissions.Outcome?>()
        val otherResult = AtomicReference<PendingSubmissions.Outcome?>()
        PendingSubmissions.start(tMine, "owner-wiped", listOf(mine), 300, send = { sent.set(true); true }, onDone = { mineResult.set(it) })
        PendingSubmissions.start(tOther, "owner-other", listOf(other), 300, send = { true }, onDone = { otherResult.set(it) })

        PendingSubmissions.cancelFor("owner-wiped")

        waitUntil { !PendingSubmissions.isActive(tMine) && !PendingSubmissions.isActive(tOther) }
        assertFalse(sent.get())
        assertNull(mineResult.get())
        assertFalse(mine.exists())
        // Kho của tài khoản khác không bị ảnh hưởng
        assertEquals(PendingSubmissions.Outcome.SENT, otherResult.get())
        assertFalse(other.exists())
    }
}
