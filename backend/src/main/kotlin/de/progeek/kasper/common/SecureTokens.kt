package de.progeek.kasper.common

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.HexFormat

/** Random secret tokens and their storage hashes. Raw tokens are never persisted or logged. */
object SecureTokens {

    private val random = SecureRandom()
    private val encoder = Base64.getUrlEncoder().withoutPadding()

    /** Returns [byteCount] random bytes encoded as unpadded base64url. */
    fun generate(byteCount: Int = 32): String {
        val bytes = ByteArray(byteCount)
        random.nextBytes(bytes)
        return encoder.encodeToString(bytes)
    }

    /** Lowercase hex SHA-256 of the UTF-8 token; this is what is stored in `*_token_hash` columns. */
    fun sha256Hex(token: String): String =
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8)))
}
