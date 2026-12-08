package com.atbm.app.data.db

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Khóa mở kho tố giác (SQLCipher) — RIÊNG CHO TỪNG TÀI KHOẢN trên từng thiết bị.
 *
 * - Mỗi kho (xác định bởi [VaultOwner.id]) có passphrase 32 byte ngẫu nhiên (SecureRandom) riêng.
 * - Passphrase được bọc bằng khóa AES-256-GCM nằm trong Android Keystore (không trích xuất được
 *   khỏi phần cứng bảo mật); chỉ bản đã bọc + IV được lưu trong SharedPreferences, theo mã kho.
 * - [destroy] xóa khóa của MỘT kho → kho đó không thể giải mã dù còn bản sao file (crypto-shredding,
 *   dùng cho chức năng xóa nhanh dữ liệu). [destroyAll] xóa mọi khóa kho trên máy.
 */
object VaultKey {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val KEK_ALIAS = "atbm_vault_kek"
    private const val PREFS = "atbm_vault_key"
    private const val GCM_TAG_BITS = 128

    private val cache = mutableMapOf<String, String>()

    private fun wrappedKey(ownerId: String) = "wrapped_$ownerId"
    private fun ivKey(ownerId: String) = "iv_$ownerId"

    /** Lấy passphrase của kho [ownerId], hoặc sinh mới nếu kho chưa có khóa. */
    @Synchronized
    fun passphrase(context: Context, ownerId: String): String {
        cache[ownerId]?.let { return it }
        val p = prefs(context)
        val wrapped = p.getString(wrappedKey(ownerId), null)
        val iv = p.getString(ivKey(ownerId), null)
        val value = if (wrapped != null && iv != null && keyStore().containsAlias(KEK_ALIAS)) {
            unwrap(Base64.decode(wrapped, Base64.NO_WRAP), Base64.decode(iv, Base64.NO_WRAP))
        } else {
            create(context, ownerId)
        }
        cache[ownerId] = value
        return value
    }

    /** true nếu kho [ownerId] đã có khóa (dùng được). */
    @Synchronized
    fun exists(context: Context, ownerId: String): Boolean =
        prefs(context).contains(wrappedKey(ownerId)) && keyStore().containsAlias(KEK_ALIAS)

    /** Xóa vĩnh viễn khóa của một kho. Các kho của tài khoản khác không bị ảnh hưởng. */
    @Synchronized
    fun destroy(context: Context, ownerId: String) {
        cache.remove(ownerId)
        prefs(context).edit().remove(wrappedKey(ownerId)).remove(ivKey(ownerId)).commit()
    }

    /** Xóa vĩnh viễn mọi khóa kho trên máy (khóa Keystore + mọi bản bọc). */
    @Synchronized
    fun destroyAll(context: Context) {
        cache.clear()
        prefs(context).edit().clear().commit()
        try {
            keyStore().deleteEntry(KEK_ALIAS)
        } catch (_: Exception) {
        }
    }

    private fun create(context: Context, ownerId: String): String {
        val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val passphrase = raw.joinToString("") { "%02x".format(it) }
        raw.fill(0)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, kek()) }
        val wrapped = cipher.doFinal(passphrase.toByteArray(Charsets.UTF_8))
        prefs(context).edit()
            .putString(wrappedKey(ownerId), Base64.encodeToString(wrapped, Base64.NO_WRAP))
            .putString(ivKey(ownerId), Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .commit()
        return passphrase
    }

    private fun unwrap(wrapped: ByteArray, iv: ByteArray): String {
        val kek = keyStore().getKey(KEK_ALIAS, null) as SecretKey
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, kek, GCMParameterSpec(GCM_TAG_BITS, iv))
        }
        return String(cipher.doFinal(wrapped), Charsets.UTF_8)
    }

    /** Khóa bọc dùng chung cho các kho trên máy: lấy khóa sẵn có, chỉ sinh khi chưa có. */
    private fun kek(): SecretKey {
        val ks = keyStore()
        (ks.getKey(KEK_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(KEK_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return gen.generateKey()
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
