package com.atbm.app.domain.crypto

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigInteger
import java.security.Signature

/**
 * Kiểm thử giao thức bằng bộ dữ liệu DÙNG CHUNG với server: protocol/test_vectors.json
 * (sinh bởi backend/scripts/gen_protocol_vectors.py; phía Python: tests/blackbox/test_protocol_vectors.py).
 * Bên nào đổi thông điệp ký mù / PSS / ECIES / chữ ký mà bên kia không đổi theo -> test này báo lỗi ngay,
 * thay vì người dùng gặp "chữ ký không hợp lệ" khi gửi tố giác.
 */
class ProtocolVectorsTest {

    private val vectors: JsonObject by lazy {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "protocol/test_vectors.json").exists()) dir = dir.parentFile
        requireNotNull(dir) { "Không tìm thấy protocol/test_vectors.json" }
        JsonParser.parseString(File(dir, "protocol/test_vectors.json").readText(Charsets.UTF_8)).asJsonObject
    }

    private fun JsonObject.hex(key: String) = BigInteger(get(key).asString, 16)

    private fun hexBytes(hex: String) = ByteArray(hex.length / 2) { i -> hex.substring(2 * i, 2 * i + 2).toInt(16).toByte() }

    @Test
    fun payloadMessageMatchesServer() {
        for (el in vectors.getAsJsonObject("payload_message").getAsJsonArray("cases")) {
            val c = el.asJsonObject
            val msg = RsaBlindClient.payloadMessage(
                category = c.get("category").asString,
                encryptedTitle = c.get("encrypted_title").asString,
                encryptedDescription = c.get("encrypted_description").asString,
                caseToken = c.get("case_token").asString,
                casePublicKeyHex = c.get("case_public_key").asString,
                evidenceFileHashes = c.getAsJsonArray("evidence_file_hashes").map { it.asString }
            )
            assertEquals("Thông điệp lệch ở trường hợp: ${c.get("name").asString}",
                c.get("expected_message_hex").asString, msg.joinToString("") { "%02x".format(it) })
        }
    }

    @Test
    fun rfc9474BlindSignatureMatchesServer() {
        val v = vectors.getAsJsonObject("blind_signature")
        val n = v.hex("n_hex"); val e = v.hex("e_hex")
        val msg = hexBytes(v.get("message_hex").asString)
        val salt = hexBytes(v.get("salt_hex").asString)
        // EMSA-PSS-ENCODE phải ra đúng từng byte như server
        val encoded = RsaBlindClient.emsaPssEncode(msg, n.bitLength() - 1, salt)
        assertEquals(v.get("encoded_message_hex").asString, encoded.joinToString("") { "%02x".format(it) })
        val blinding = RsaBlindClient.blind(msg, e, n, salt = salt, fixedR = v.hex("r_hex"))
        assertEquals(v.hex("blinded_hex"), blinding.mStar)
        val s = RsaBlindClient.finalize(v.hex("blind_signature_hex"), blinding, e, n)
        assertEquals(v.hex("signature_hex"), s)
    }

    @Test
    fun eciesFromServerDecryptsOnApp() {
        val ev = vectors.getAsJsonObject("ecies")
        val priv = EciesHelper.importPrivateKeyFromHex(ev.get("recipient_private_pkcs8_hex").asString)
        for (el in ev.getAsJsonArray("cases")) {
            val c = el.asJsonObject
            val plain = EciesHelper.eciesDecrypt(
                recipientPrivateKey = priv,
                ephemeralPublicKeyHex = c.get("ephemeral_public_key").asString,
                ivHex = c.get("iv").asString,
                ciphertextHex = c.get("ciphertext").asString,
                authTagHex = c.get("auth_tag").asString
            )
            assertEquals(c.get("plaintext_utf8").asString, String(plain, Charsets.UTF_8))
        }
    }

    @Test
    fun eciesFromAppRoundTripsWithSameKey() {
        // Mã hóa trên app tới khóa công khai trong vector rồi giải mã lại (cùng tham số HKDF/AES-GCM)
        val ev = vectors.getAsJsonObject("ecies")
        val enc = EciesHelper.eciesEncrypt(ev.get("recipient_public_hex").asString, "Xin chào".toByteArray(Charsets.UTF_8))
        val priv = EciesHelper.importPrivateKeyFromHex(ev.get("recipient_private_pkcs8_hex").asString)
        val plain = EciesHelper.eciesDecrypt(priv, enc.ephemeralPublicKeyHex, enc.ivHex, enc.ciphertextHex, enc.authTagHex)
        assertEquals("Xin chào", String(plain, Charsets.UTF_8))
    }

    @Test
    fun ecdsaSignatureFormatMatchesServer() {
        val v = vectors.getAsJsonObject("ecdsa")
        val pub = EciesHelper.importPublicKeyFromHex(v.get("public_hex").asString)
        val msg = v.get("message_utf8").asString.toByteArray(Charsets.UTF_8)
        // Chữ ký do Python tạo phải verify được trên app (cùng SHA256withECDSA, DER)
        val verifier = Signature.getInstance("SHA256withECDSA").apply { initVerify(pub); update(msg) }
        assertTrue(verifier.verify(hexBytes(v.get("signature_der_hex").asString)))
        // Chữ ký do app tạo cũng đúng định dạng đó
        val priv = EciesHelper.importPrivateKeyFromHex(v.get("private_pkcs8_hex").asString)
        val sigHex = EciesHelper.signMessage(priv, msg)
        val v2 = Signature.getInstance("SHA256withECDSA").apply { initVerify(pub); update(msg) }
        assertTrue(v2.verify(hexBytes(sigHex)))
    }

    @Test
    fun officerMessageSignatureMatchesServer() {
        val v = vectors.getAsJsonObject("officer_message")
        val token = v.get("case_token").asString
        val eph = v.get("ephemeral_pub_key").asString
        val iv = v.get("nonce_iv").asString
        val ct = v.get("encrypted_message").asString
        val tag = v.get("auth_tag").asString
        val signed = EciesHelper.officerSignedBytes(token, eph, iv, ct, tag)
        assertEquals(v.get("expected_signed_hex").asString, signed.joinToString("") { "%02x".format(it) })
        val pub = v.get("officer_public_hex").asString
        val sig = v.get("signature_der_hex").asString
        assertTrue(EciesHelper.isOfficerMessageAuthentic(pub, token, eph, iv, ct, tag, sig))
        // Sai mã hồ sơ / sửa bản mã / chữ ký rỗng -> không hợp lệ
        assertTrue(!EciesHelper.isOfficerMessageAuthentic(pub, "CASE-" + "ab".repeat(16), eph, iv, ct, tag, sig))
        assertTrue(!EciesHelper.isOfficerMessageAuthentic(pub, token, eph, iv, ct.dropLast(2) + "00", tag, sig))
        assertTrue(!EciesHelper.isOfficerMessageAuthentic(pub, token, eph, iv, ct, tag, ""))
    }
}
