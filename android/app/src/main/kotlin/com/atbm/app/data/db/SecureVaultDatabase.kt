package com.atbm.app.data.db

import android.content.ContentValues
import android.content.Context
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.File
import java.security.SecureRandom

/**
 * Kho Lưu Trữ Bí Mật Cục Bộ Mã Hóa (Secure Vault) trên Android — MỖI TÀI KHOẢN MỘT KHO.
 * Sử dụng SQLCipher (net.zetetic:sqlcipher-android — thư viện native căn chỉnh trang 16 KB)
 * mã hóa toàn bộ cơ sở dữ liệu ở tầng đĩa (AES-256).
 *
 * NGUYÊN TẮC AN TOÀN:
 * - Kho gắn với tài khoản đang đăng nhập ([VaultOwner]): trên máy dùng chung, nhân viên A không thấy
 *   tố giác của nhân viên B. Tên tệp kho là mã định danh HMAC (không chứa mã nhân viên).
 * - Khóa mở kho là khóa ngẫu nhiên riêng của từng kho, bọc trong Android Keystore (xem [VaultKey]).
 * - Chỉ lưu tối thiểu để theo dõi hồ sơ: mã hồ sơ, khóa riêng hồ sơ, tiêu đề/chuyên mục, trạng thái,
 *   số tin nhắn. KHÔNG lưu chữ ký mù và khóa công khai (cột còn giữ để tương thích, luôn rỗng).
 * - emergencyWipe(): hủy khóa rồi ghi đè ngẫu nhiên và xóa tệp kho của tài khoản đang đăng nhập.
 *
 * Không dùng SQLiteOpenHelper: mỗi thao tác tự mở kho bằng khóa hiện hành rồi đóng lại.
 */
class SecureVaultDatabase(context: Context, private val ownerId: String = VaultOwner.require()) {

    private val appContext: Context = context.applicationContext
    private val dbFile: File = context.getDatabasePath("vault_$ownerId.db")

    init {
        loadNativeLibrary()
        removeSharedLegacyVault(appContext)
    }

    companion object {
        private const val LEGACY_SHARED_DB = "secure_vault.db"
        private const val DATABASE_VERSION = 2

        const val TABLE_CASES = "vault_cases"
        const val TABLE_SENT_MESSAGES = "vault_sent_messages"
        const val COL_TOKEN = "case_token"
        const val COL_CATEGORY = "category"
        const val COL_TITLE = "title"
        const val COL_DESCRIPTION = "description"
        const val COL_PRIV_KEY = "case_private_key_hex"
        const val COL_PUB_KEY = "case_public_key_hex"
        const val COL_SIGNATURE = "unblinded_signature"
        const val COL_STATUS = "status"
        const val COL_CREATED_AT = "created_at"
        const val COL_LAST_MESSAGE_COUNT = "last_message_count"
        const val COL_HAS_UNREAD = "has_unread"
        const val COL_MSG_CIPHERTEXT = "ciphertext"
        const val COL_MSG_CONTENT = "content"

        /** Đã có chữ ký mù, đang chờ khoảng lệch ngẫu nhiên rồi gửi ngầm (PendingSubmissions). */
        const val STATUS_PENDING_SEND = "PENDING_SEND"
        /** Gửi lỗi hoặc app bị tắt giữa lúc chờ: hồ sơ KHÔNG có trên máy chủ. */
        const val STATUS_SEND_FAILED = "SEND_FAILED"

        /** Hồ sơ chưa tới máy chủ: KHÔNG hỏi trạng thái (lộ mã hồ sơ trước khi gửi -> mất tác dụng độ lệch thời gian). */
        fun isLocalOnly(status: String?): Boolean = status == STATUS_PENDING_SEND || status == STATUS_SEND_FAILED

        @Volatile private var libraryLoaded = false
        @Volatile private var legacyChecked = false

        @Synchronized
        private fun loadNativeLibrary() {
            if (libraryLoaded) return
            System.loadLibrary("sqlcipher")
            libraryLoaded = true
        }

        private fun key(passphrase: String): ByteArray = passphrase.toByteArray(Charsets.UTF_8)

        /**
         * Bản cũ dùng MỘT kho chung cho cả máy (không biết tố giác nào của tài khoản nào). Không thể gán
         * đúng chủ, nên không chuyển sang kho tài khoản nào (tránh lộ tố giác cho người khác trên máy dùng
         * chung): ghi đè ngẫu nhiên rồi xóa. Chạy một lần mỗi tiến trình.
         */
        @Synchronized
        private fun removeSharedLegacyVault(context: Context) {
            if (legacyChecked) return
            legacyChecked = true
            val legacy = context.getDatabasePath(LEGACY_SHARED_DB)
            shred(legacy)
            // Khóa của kho chung cũ (định dạng một khóa cho cả máy)
            context.getSharedPreferences("atbm_vault_key", Context.MODE_PRIVATE).edit()
                .remove("wrapped").remove("iv").commit()
        }

        /** Ghi đè ngẫu nhiên rồi xóa một tệp kho cùng các tệp phụ của SQLite. */
        private fun shred(file: File) {
            try {
                if (file.exists()) {
                    file.writeBytes(ByteArray(file.length().toInt()).also { SecureRandom().nextBytes(it) })
                }
            } catch (_: Exception) {
            }
            file.delete()
            for (suffix in listOf("-journal", "-wal", "-shm")) File(file.path + suffix).delete()
        }
    }

    /** Mở (hoặc tạo) kho bằng khóa hiện hành, bảo đảm có bảng và đúng phiên bản lược đồ. */
    @Synchronized
    private fun open(): SQLiteDatabase {
        dbFile.parentFile?.mkdirs()
        val db = SQLiteDatabase.openDatabase(
            dbFile.path,
            key(VaultKey.passphrase(appContext, ownerId)),
            null,
            SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY,
            null,
            null
        )
        val version = db.version
        if (version == 0) {
            onCreate(db)
            db.version = DATABASE_VERSION
        } else if (version < DATABASE_VERSION) {
            onUpgrade(db, version, DATABASE_VERSION)
            db.version = DATABASE_VERSION
        }
        return db
    }

    private fun writable(): SQLiteDatabase = open()

    private fun readable(): SQLiteDatabase = open()

    private fun onCreate(db: SQLiteDatabase) {
        val createSql = """
            CREATE TABLE IF NOT EXISTS $TABLE_CASES (
                $COL_TOKEN TEXT PRIMARY KEY,
                $COL_CATEGORY TEXT NOT NULL,
                $COL_TITLE TEXT NOT NULL,
                $COL_DESCRIPTION TEXT NOT NULL DEFAULT '',
                $COL_PRIV_KEY TEXT NOT NULL,
                $COL_PUB_KEY TEXT NOT NULL,
                $COL_SIGNATURE TEXT NOT NULL,
                $COL_STATUS TEXT NOT NULL,
                $COL_CREATED_AT TEXT NOT NULL,
                $COL_LAST_MESSAGE_COUNT INTEGER NOT NULL DEFAULT 0,
                $COL_HAS_UNREAD INTEGER NOT NULL DEFAULT 0
            )
        """.trimIndent()
        db.execSQL(createSql)
        createSentMessagesTable(db)
    }

    private fun createSentMessagesTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_SENT_MESSAGES (
                $COL_TOKEN TEXT NOT NULL,
                $COL_MSG_CIPHERTEXT TEXT NOT NULL,
                $COL_MSG_CONTENT TEXT NOT NULL,
                PRIMARY KEY ($COL_TOKEN, $COL_MSG_CIPHERTEXT)
            )
            """.trimIndent()
        )
    }

    private fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        ensureColumns(db)
    }

    private fun ensureColumns(db: SQLiteDatabase) {
        try {
            db.execSQL("ALTER TABLE $TABLE_CASES ADD COLUMN $COL_LAST_MESSAGE_COUNT INTEGER NOT NULL DEFAULT 0")
        } catch (_: Exception) {}
        try {
            db.execSQL("ALTER TABLE $TABLE_CASES ADD COLUMN $COL_HAS_UNREAD INTEGER NOT NULL DEFAULT 0")
        } catch (_: Exception) {}
        // Mô tả tố giác ban đầu: để người gửi xem lại mình đã kể gì khi Thanh tra hỏi thêm.
        try {
            db.execSQL("ALTER TABLE $TABLE_CASES ADD COLUMN $COL_DESCRIPTION TEXT NOT NULL DEFAULT ''")
        } catch (_: Exception) {}
        createSentMessagesTable(db)
    }

    data class VaultCaseItem(
        val caseToken: String,
        val category: String,
        val title: String,
        val casePrivateKeyHex: String,
        val description: String = "",          // mô tả tố giác ban đầu (bản rõ, chỉ trong kho SQLCipher)
        val casePublicKeyHex: String = "",     // không còn lưu (tính lại được từ khóa riêng)
        val unblindedSignature: String = "",   // không còn lưu (chỉ cần lúc gửi)
        val status: String,
        val createdAt: String,
        val lastMessageCount: Int = 0,
        val hasUnread: Boolean = false
    )

    /**
     * Thêm hoặc cập nhật hồ sơ vào Secure Vault.
     */
    fun saveCase(item: VaultCaseItem) {
        val db = writable()
        ensureColumns(db)
        val values = ContentValues().apply {
            put(COL_TOKEN, item.caseToken)
            put(COL_CATEGORY, item.category)
            put(COL_TITLE, item.title)
            put(COL_DESCRIPTION, item.description)
            put(COL_PRIV_KEY, item.casePrivateKeyHex)
            put(COL_PUB_KEY, "")
            put(COL_SIGNATURE, "")
            put(COL_STATUS, item.status)
            put(COL_CREATED_AT, item.createdAt)
            put(COL_LAST_MESSAGE_COUNT, item.lastMessageCount)
            put(COL_HAS_UNREAD, if (item.hasUnread) 1 else 0)
        }
        db.insertWithOnConflict(TABLE_CASES, null, values, SQLiteDatabase.CONFLICT_REPLACE)
        db.close()
    }

    /**
     * Lấy danh sách toàn bộ hồ sơ trong Vault.
     */
    fun getAllCases(): List<VaultCaseItem> {
        val list = mutableListOf<VaultCaseItem>()
        val db = readable()
        ensureColumns(db)
        val cursor = db.query(TABLE_CASES, null, null, null, null, null, "$COL_CREATED_AT DESC")

        cursor.use { c ->
            val idxToken = c.getColumnIndexOrThrow(COL_TOKEN)
            val idxCat = c.getColumnIndexOrThrow(COL_CATEGORY)
            val idxTitle = c.getColumnIndexOrThrow(COL_TITLE)
            val idxPriv = c.getColumnIndexOrThrow(COL_PRIV_KEY)
            val idxPub = c.getColumnIndexOrThrow(COL_PUB_KEY)
            val idxSig = c.getColumnIndexOrThrow(COL_SIGNATURE)
            val idxStat = c.getColumnIndexOrThrow(COL_STATUS)
            val idxCreated = c.getColumnIndexOrThrow(COL_CREATED_AT)
            val idxMsgCount = c.getColumnIndex(COL_LAST_MESSAGE_COUNT)
            val idxUnread = c.getColumnIndex(COL_HAS_UNREAD)
            val idxDesc = c.getColumnIndex(COL_DESCRIPTION)

            while (c.moveToNext()) {
                val lastMsgCount = if (idxMsgCount != -1) c.getInt(idxMsgCount) else 0
                val hasUnread = if (idxUnread != -1) (c.getInt(idxUnread) == 1) else false

                list.add(
                    VaultCaseItem(
                        caseToken = c.getString(idxToken),
                        category = c.getString(idxCat),
                        title = c.getString(idxTitle),
                        description = if (idxDesc != -1) c.getString(idxDesc).orEmpty() else "",
                        casePrivateKeyHex = c.getString(idxPriv),
                        casePublicKeyHex = c.getString(idxPub),
                        unblindedSignature = c.getString(idxSig),
                        status = c.getString(idxStat),
                        createdAt = c.getString(idxCreated),
                        lastMessageCount = lastMsgCount,
                        hasUnread = hasUnread
                    )
                )
            }
        }
        db.close()
        return list
    }

    /** Kho của tài khoản này còn (chưa bị xóa nhanh). Dùng trước khi ghi từ việc chạy ngầm. */
    fun exists(): Boolean = dbFile.exists() && VaultKey.exists(appContext, ownerId)

    /** Đổi trạng thái một hồ sơ (kết quả gửi ngầm). */
    fun updateStatus(caseToken: String, status: String) {
        val db = writable()
        ensureColumns(db)
        db.update(TABLE_CASES, ContentValues().apply { put(COL_STATUS, status) }, "$COL_TOKEN = ?", arrayOf(caseToken))
        db.close()
    }

    /**
     * Hồ sơ "Đang chờ gửi" mà không còn việc gửi chạy ngầm (app bị tắt giữa lúc chờ) -> "Chưa gửi được",
     * để không treo "Đang chờ gửi" mãi.
     */
    fun failStalePending(isActive: (String) -> Boolean) {
        val stale = getAllCases().filter { it.status == STATUS_PENDING_SEND && !isActive(it.caseToken) }
        stale.forEach { updateStatus(it.caseToken, STATUS_SEND_FAILED) }
    }

    /** Xóa một hồ sơ khỏi kho (dùng khi máy chủ từ chối hồ sơ vừa gửi). */
    fun deleteCase(caseToken: String) {
        val db = writable()
        ensureColumns(db)
        db.delete(TABLE_SENT_MESSAGES, "$COL_TOKEN = ?", arrayOf(caseToken))
        db.delete(TABLE_CASES, "$COL_TOKEN = ?", arrayOf(caseToken))
        db.close()
    }

    /** Lưu bản sao nội dung tin nhắn người tố giác đã gửi trong kho SQLCipher (bị xóa khi Panic PIN). */
    fun saveSentMessage(caseToken: String, ciphertext: String, content: String) {
        val db = writable()
        ensureColumns(db)
        val values = ContentValues().apply {
            put(COL_TOKEN, caseToken)
            put(COL_MSG_CIPHERTEXT, ciphertext)
            put(COL_MSG_CONTENT, content)
        }
        db.insertWithOnConflict(TABLE_SENT_MESSAGES, null, values, SQLiteDatabase.CONFLICT_REPLACE)
        db.close()
    }

    /** Lấy bản đồ ciphertext -> nội dung gốc của các tin nhắn đã gửi cho một hồ sơ. */
    fun getSentMessagesMap(caseToken: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val db = readable()
        ensureColumns(db)
        val cursor = db.query(
            TABLE_SENT_MESSAGES,
            arrayOf(COL_MSG_CIPHERTEXT, COL_MSG_CONTENT),
            "$COL_TOKEN = ?",
            arrayOf(caseToken),
            null,
            null,
            null
        )
        cursor.use { c ->
            val idxCt = c.getColumnIndexOrThrow(COL_MSG_CIPHERTEXT)
            val idxContent = c.getColumnIndexOrThrow(COL_MSG_CONTENT)
            while (c.moveToNext()) {
                map[c.getString(idxCt)] = c.getString(idxContent)
            }
        }
        db.close()
        return map
    }

    /**
     * Đánh dấu hồ sơ đã đọc và cập nhật số lượng tin nhắn hiện tại.
     */
    fun markCaseAsRead(caseToken: String, currentMessageCount: Int, serverStatus: String? = null) {
        val db = writable()
        ensureColumns(db)
        val values = ContentValues().apply {
            put(COL_HAS_UNREAD, 0)
            put(COL_LAST_MESSAGE_COUNT, currentMessageCount)
            // Lưu trạng thái mới nhất từ máy chủ để danh sách khớp với hộp thoại
            // (trước đây danh sách vẫn "Đã gửi" trong khi hộp thoại "Chờ tiếp nhận").
            if (!serverStatus.isNullOrBlank()) put(COL_STATUS, serverStatus)
        }
        db.update(TABLE_CASES, values, "$COL_TOKEN = ?", arrayOf(caseToken))
        db.close()
    }

    /**
     * Đồng bộ hồ sơ khi có cập nhật mới từ Ban Thanh tra.
     */
    fun updateCaseSync(
        caseToken: String,
        newStatus: String,
        newMessageCount: Int,
        hasNewUpdate: Boolean
    ) {
        val db = writable()
        ensureColumns(db)
        val values = ContentValues().apply {
            put(COL_STATUS, newStatus)
            put(COL_LAST_MESSAGE_COUNT, newMessageCount)
            if (hasNewUpdate) {
                put(COL_HAS_UNREAD, 1)
            }
        }
        db.update(TABLE_CASES, values, "$COL_TOKEN = ?", arrayOf(caseToken))
        db.close()
    }

    /**
     * Đếm tổng số hồ sơ có phản hồi hoặc cập nhật chưa đọc.
     */
    fun getUnreadCount(): Int {
        var count = 0
        val db = readable()
        ensureColumns(db)
        try {
            val cursor = db.rawQuery("SELECT COUNT(*) FROM $TABLE_CASES WHERE $COL_HAS_UNREAD = 1", null)
            cursor.use {
                if (it.moveToFirst()) {
                    count = it.getInt(0)
                }
            }
        } catch (_: Exception) {}
        db.close()
        return count
    }

    /**
     * CƠ CHẾ PANIC PIN (DURESS / EMERGENCY WIPE) — chỉ kho của tài khoản đang đăng nhập:
     * 1. Hủy khóa kho trước: kể cả khi ghi đè file thất bại, dữ liệu cũng không thể giải mã nữa.
     * 2. Ghi đè file kho bằng bytes ngẫu nhiên (Forensic Shredding) rồi xóa khỏi bộ nhớ thiết bị.
     */
    fun emergencyWipe() {
        VaultKey.destroy(appContext, ownerId)
        shred(dbFile)
    }
}
