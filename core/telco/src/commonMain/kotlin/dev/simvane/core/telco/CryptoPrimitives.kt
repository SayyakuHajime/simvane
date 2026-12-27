package dev.simvane.core.telco

/**
 * Platform cryptographic primitives required by Wave 1 Indonesian carrier protocols:
 * - Telkomsel (`tdw.telkomsel.com`): AES-128-OFB with OpenSSL EVP_BytesToKey (MD5, no salt)
 * - by.U (`pidaw-app.cx.byu.id`): AES-256-CBC config decryption + HMAC-SHA256 order signing
 * - Indosat myIM3 (`myim3api1.ioh.co.id`): salted SHA-512 + odd-index character extraction
 */
expect object CryptoPrimitives {

    /**
     * Encrypts [plaintextUtf8] using AES-128-OFB with OpenSSL `EVP_BytesToKey` (MD5, no salt,
     * deriving a 16-byte key and 16-byte IV from [password]) and returns standard Base64.
     */
    fun aes128OfbOpenSslBase64(plaintextUtf8: String, password: String): String

    /**
     * Strips whitespace from [base64IvPlusCiphertext], Base64-decodes it, splits
     * `iv = bytes[0..15]` and `ciphertext = bytes[16..]`, decrypts with AES-256-CBC (PKCS5/PKCS7),
     * and returns the UTF-8 plaintext.
     */
    fun aes256CbcDecryptBase64(base64IvPlusCiphertext: String, utf8Key32: String): String

    /**
     * Computes lowercase hex HMAC-SHA256 of [messageUtf8] keyed by [keyUtf8].
     */
    fun hmacSha256Hex(keyUtf8: String, messageUtf8: String): String

    /**
     * Computes lowercase hex SHA-512 of [inputUtf8].
     */
    fun sha512Hex(inputUtf8: String): String
}

/**
 * Returns characters at 0-based odd indices (`1, 3, 5, ...`) of [input],
 * matching myIM3's `x-imi-oauth` / `X-IMI-HASH` signature construction.
 */
fun CryptoPrimitives.oddIndexChars(input: String): String = buildString(input.length / 2) {
    for (i in 1 until input.length step 2) {
        append(input[i])
    }
}
