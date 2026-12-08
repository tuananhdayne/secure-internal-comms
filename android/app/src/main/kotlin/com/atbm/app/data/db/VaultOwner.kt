package com.atbm.app.data.db

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Locale
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

/**
 * Chủ sở hữu kho tố giác đang mở — mỗi TÀI KHOẢN có một kho riêng trên máy.
 *
 * Trên máy dùng chung, nhân viên A không được thấy tố giác của nhân viên B. Kho được tách theo tài
 * khoản đang đăng nhập, nhưng KHÔNG lưu mã nhân viên dạng rõ: mã định danh kho là
 * HMAC-SHA256(mã nhân viên) với khóa HMAC nằm trong Android Keystore (không trích xuất được). Người
 * cầm máy (kể cả đọc được thư mục dữ liệu app) không suy ra được tài khoản nào đã gửi tố giác.
 *
 * Máy chủ hoàn toàn không biết mối liên hệ này: mã định danh kho chỉ dùng trên máy.
 */
object VaultOwner {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val HMAC_ALIAS = "atbm_vault_owner_hmac"

    @Volatile private var currentCode: String? = null
    @Volatile private var currentId: String? = null

    /** Mã định danh kho của tài khoản đang đăng nhập; null nếu chưa đăng nhập. */
    val id: String? get() = currentId

    /** Gọi khi đăng nhập (và khi khôi phục phiên). Truyền chuỗi rỗng = chưa đăng nhập. */
    @Synchronized
    fun set(employeeCode: String) {
        val code = employeeCode.trim().uppercase(Locale.ROOT)
        if (code.isEmpty()) {
            clear()
            return
        }
        if (code == currentCode && currentId != null) return
        currentId = ownerIdFor(code)
        currentCode = code
    }

    @Synchronized
    fun clear() {
        currentCode = null
        currentId = null
    }

    /** Mã định danh kho của tài khoản đang đăng nhập; báo lỗi nếu chưa đăng nhập. */
    fun require(): String = currentId ?: throw IllegalStateException("Chưa đăng nhập: không có kho tố giác")

    private fun ownerIdFor(code: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(hmacKey())
        return mac.doFinal(code.toByteArray(Charsets.UTF_8))
            .take(16)
            .joinToString("") { "%02x".format(it) }
    }

    private fun hmacKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getKey(HMAC_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, KEYSTORE)
        gen.init(KeyGenParameterSpec.Builder(HMAC_ALIAS, KeyProperties.PURPOSE_SIGN).build())
        return gen.generateKey()
    }
}
