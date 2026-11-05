package de.progeek.kasper.token

import de.progeek.kasper.common.SecureTokens
import de.progeek.kasper.web.NotFoundException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant

data class ApiTokenSummary(val id: Long, val name: String, val createdAt: Instant, val lastUsedAt: Instant?)

/** Returned once on creation; `token` is the only time the raw value is ever available. */
data class CreatedApiToken(val id: Long, val name: String, val createdAt: Instant, val token: String)

/**
 * Personal API tokens used by the scanner (`Authorization: Bearer kspr_...`).
 * Format: `kspr_` + 32 random bytes as unpadded base64url. Only the SHA-256 hash is stored.
 */
@Service
class ApiTokenService(
    private val tokens: ApiTokenRepository,
    private val clock: Clock,
) {

    @Transactional
    fun create(userId: Long, name: String): CreatedApiToken {
        val raw = PREFIX + SecureTokens.generate(32)
        val now = clock.instant()
        val id = tokens.insert(userId, name.trim(), SecureTokens.sha256Hex(raw), now)
        return CreatedApiToken(id, name.trim(), now, raw)
    }

    /**
     * Stores the given raw token under [name] unless a token with the same hash already exists; returns true if
     * it was created. Used to seed a known dev token. The raw value must be [isWellFormed].
     */
    @Transactional
    fun createWithValueIfAbsent(userId: Long, name: String, rawToken: String): Boolean {
        require(isWellFormed(rawToken)) { "API token does not have the kspr_ format" }
        return tokens.insertIfAbsent(userId, name.trim(), SecureTokens.sha256Hex(rawToken), clock.instant()) != null
    }

    @Transactional(readOnly = true)
    fun list(userId: Long): List<ApiTokenSummary> = tokens.findByUser(userId)

    /** Deletes one of the user's own tokens; throws [NotFoundException] otherwise. */
    @Transactional
    fun delete(userId: Long, id: Long) {
        if (tokens.delete(userId, id) == 0) throw NotFoundException("Token not found")
    }

    /** Returns the owning user id for a raw token (and updates `last_used_at`), or null if it is not valid. */
    @Transactional
    fun authenticate(rawToken: String): Long? {
        val token = rawToken.trim()
        if (!token.startsWith(PREFIX) || token.length > MAX_TOKEN_LENGTH) return null
        return tokens.touch(SecureTokens.sha256Hex(token), clock.instant())
    }

    companion object {
        const val PREFIX = "kspr_"
        private const val MAX_TOKEN_LENGTH = 128

        /** Same shape as generated tokens: [PREFIX] + 32 bytes as unpadded base64url (43 characters). */
        private val FORMAT = Regex("kspr_[A-Za-z0-9_-]{43}")

        fun isWellFormed(rawToken: String): Boolean = FORMAT.matches(rawToken)
    }
}
