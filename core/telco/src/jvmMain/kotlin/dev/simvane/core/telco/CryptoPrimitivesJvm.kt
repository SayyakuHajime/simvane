package dev.simvane.core.telco

import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

actual object CryptoPrimitives {

    actual fun aes128OfbOpenSslBase64(plaintextUtf8: String, password: String): String {
        val passwordBytes = password.toByteArray(Charsets.UTF_8)
        val md5 = MessageDigest.getInstance("MD5")
        val key = md5.digest(passwordBytes) // 16 bytes (D1)
        md5.reset()
        md5.update(key)
        md5.update(passwordBytes)
        val iv = md5.digest() // 16 bytes (D2)

        val cipher = Cipher.getInstance("AES/OFB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val encrypted = cipher.doFinal(plaintextUtf8.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(encrypted)
    }

    actual fun aes256CbcDecryptBase64(base64IvPlusCiphertext: String, utf8Key32: String): String {
        val cleaned = base64IvPlusCiphertext.replace(Regex("\\s+"), "")
        val decoded = Base64.getDecoder().decode(cleaned)
        require(decoded.size >= 32 && (decoded.size - 16) % 16 == 0) {
            "Ciphertext payload must include 16-byte IV plus at least one 16-byte AES block"
        }

        val keyBytes = utf8Key32.toByteArray(Charsets.UTF_8)
        require(keyBytes.size == 32) { "AES-256 key must be exactly 32 UTF-8 bytes" }

        val iv = decoded.copyOfRange(0, 16)
        val ciphertext = decoded.copyOfRange(16, decoded.size)

        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(iv))
        val decrypted = cipher.doFinal(ciphertext)
        return String(decrypted, Charsets.UTF_8)
    }

    actual fun hmacSha256Hex(keyUtf8: String, messageUtf8: String): String {
        require(keyUtf8.isNotEmpty()) { "HMAC-SHA256 key must not be empty" }
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(keyUtf8.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(messageUtf8.toByteArray(Charsets.UTF_8)).toLowerHex()
    }

    actual fun sha512Hex(inputUtf8: String): String {
        val digest = MessageDigest.getInstance("SHA-512")
            .digest(inputUtf8.toByteArray(Charsets.UTF_8))
        return digest.toLowerHex()
    }

    private fun ByteArray.toLowerHex(): String = buildString(size * 2) {
        for (b in this@toLowerHex) {
            val v = b.toInt() and 0xFF
            append(HEX_CHARS[v ushr 4])
            append(HEX_CHARS[v and 0x0F])
        }
    }

    private const val HEX_CHARS = "0123456789abcdef"
}
