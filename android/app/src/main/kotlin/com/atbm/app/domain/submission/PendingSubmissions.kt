package com.atbm.app.domain.submission

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Các tố giác đã có chữ ký mù, đang chờ khoảng lệch ngẫu nhiên (20–60 giây) rồi mới gửi ẩn danh.
 *
 * Chạy trong scope sống theo TIẾN TRÌNH app, không theo màn hình: người dùng rời màn hình gửi, sang tab
 * khác vẫn gửi được (rememberCoroutineScope của màn hình sẽ hủy việc gửi khi rời màn hình).
 * App bị hệ điều hành tắt hẳn thì việc gửi mất theo; hồ sơ khi đó được đổi thành "Chưa gửi được"
 * (xem SecureVaultDatabase.failStalePending).
 */
object PendingSubmissions {

    enum class Outcome { SENT, FAILED }

    private class Entry(val ownerId: String, val files: List<File>) {
        lateinit var job: Job
        @Volatile var cancelled = false
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val active = ConcurrentHashMap<String, Entry>()  // mã hồ sơ -> đơn đang chờ
    private val lock = Any()  // [cancelFor] và ghi kết quả không chạy chen nhau
    private val _changes = MutableStateFlow(0)

    /** Tăng mỗi khi một đơn kết thúc: màn Hồ sơ nghe để tải lại trạng thái. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    /** Hồ sơ [caseToken] còn đang chờ gửi trong tiến trình này. */
    fun isActive(caseToken: String): Boolean = active.containsKey(caseToken)

    /** Tệp tạm của các đơn đang chờ: không được dọn khi Activity dựng lại (MainActivity). */
    fun protectedPaths(): Set<String> = active.values.flatMapTo(HashSet()) { e -> e.files.map { it.path } }

    /**
     * Chờ [delayMs] rồi gọi [send]; sau đó báo kết quả qua [onDone] (trừ khi đã bị [cancelFor] hủy).
     * Tệp tạm [files] luôn bị hủy khi kết thúc, kể cả khi lỗi hay bị hủy.
     */
    fun start(
        caseToken: String,
        ownerId: String,
        files: List<File>,
        delayMs: Long,
        send: suspend () -> Boolean,
        onDone: (Outcome) -> Unit
    ) {
        val entry = Entry(ownerId, files)
        // LAZY: đưa vào danh sách trước khi chạy, tránh trường hợp xong trước khi kịp đăng ký
        entry.job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                delay(delayMs)
                val outcome = try {
                    if (send()) Outcome.SENT else Outcome.FAILED
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    Outcome.FAILED
                }
                synchronized(lock) {
                    if (!entry.cancelled) try { onDone(outcome) } catch (_: Exception) {}
                }
            } finally {
                withContext(NonCancellable) { files.forEach(::shredTempFile) }
                active.remove(caseToken)
                _changes.update { it + 1 }
            }
        }
        active[caseToken] = entry
        entry.job.start()
    }

    /**
     * Xóa nhanh dữ liệu: hủy mọi đơn đang chờ của kho [ownerId]. Không gửi, không báo, không ghi vào kho;
     * tệp tạm vẫn bị hủy (khối finally ở [start]). Gọi TRƯỚC khi xóa kho.
     */
    fun cancelFor(ownerId: String) {
        synchronized(lock) {
            active.values.filter { it.ownerId == ownerId }.forEach {
                it.cancelled = true
                it.job.cancel()
            }
        }
    }
}

/** Ghi đè từng khối 64 KB rồi xóa tệp tạm (cấp phát cả tệp ~100 MB từng làm hết bộ nhớ). */
internal fun shredTempFile(f: File) {
    try {
        if (f.exists()) {
            java.io.RandomAccessFile(f, "rw").use { raf ->
                val zeros = ByteArray(64 * 1024)
                var left = raf.length()
                while (left > 0) {
                    val n = minOf(left, zeros.size.toLong()).toInt()
                    raf.write(zeros, 0, n)
                    left -= n
                }
            }
        }
    } catch (_: Throwable) {
    } finally {
        f.delete()
    }
}
