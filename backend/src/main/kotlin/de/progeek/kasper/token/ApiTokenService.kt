package de.progeek.kasper.token

import de.progeek.kasper.common.SecureTokens
import de.progeek.kasper.config.KasperProperties
import de.progeek.kasper.web.ApiException
import de.progeek.kasper.web.NotFoundException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant

data class ApiTokenSummary(val id: Long, val name: String, val createdAt: Instant, val lastUsedAt: Instant?)

data class CreatedApiToken(val id: Long, val name: String, val createdAt: Instant, val token: String)

@Service
class ApiTokenService(
    private val tokens: ApiTokenRepository,
    private val clock: Clock,
    properties: KasperProperties,
) {

    private val maxTokensPerUser = properties.apiTokens.maxPerUser

    @Transactional
    fun create(userId: Long, name: String): CreatedApiToken {
        tokens.lockOwner(userId)
        if (tokens.countByUser(userId) >= maxTokensPerUser) {
            throw ApiException(
                HttpStatus.CONFLICT,
                "conflict",
                "You already have the maximum of $maxTokensPerUser API tokens; delete one before creating another",
            )
        }
        val raw = PREFIX + SecureTokens.generate(32)
        val now = clock.instant()
        val id = tokens.insert(userId, name.trim(), SecureTokens.sha256Hex(raw), now)
        return CreatedApiToken(id, name.trim(), now, raw)
    }

    @Transactional
    fun createWithValueIfAbsent(userId: Long, name: String, rawToken: String): Boolean {
        require(isWellFormed(rawToken)) { "API token does not have the kspr_ format" }
        return tokens.insertIfAbsent(userId, name.trim(), SecureTokens.sha256Hex(rawToken), clock.instant()) != null
    }

    @Transactional(readOnly = true)
    fun list(userId: Long): List<ApiTokenSummary> = tokens.findByUser(userId)

    @Transactional
    fun delete(userId: Long, id: Long) {
        if (tokens.delete(userId, id) == 0) throw NotFoundException("Token not found")
    }

    @Transactional
    fun authenticate(rawToken: String): Long? {
        val token = rawToken.trim()
        if (!token.startsWith(PREFIX) || token.length > MAX_TOKEN_LENGTH) return null
        return tokens.touch(SecureTokens.sha256Hex(token), clock.instant())
    }

    companion object {
        const val PREFIX = "kspr_"
        private const val MAX_TOKEN_LENGTH = 128

        private val FORMAT = Regex("kspr_[A-Za-z0-9_-]{43}")

        fun isWellFormed(rawToken: String): Boolean = FORMAT.matches(rawToken)
    }
}
