package de.progeek.kasper.auth

import de.progeek.kasper.common.SecureTokens
import de.progeek.kasper.config.KasperProperties
import de.progeek.kasper.mail.MailService
import de.progeek.kasper.user.MailRateLimiter
import de.progeek.kasper.user.UserService
import de.progeek.kasper.web.InvalidTokenException
import de.progeek.kasper.web.NotFoundException
import org.springframework.context.ApplicationEventPublisher
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.net.URLEncoder
import java.time.Clock
import java.time.Duration

data class PasswordResetRequested(val userId: Long, val userEmailId: Long)

@Service
class PasswordResetService(
    private val tokens: PasswordResetTokenRepository,
    private val userService: UserService,
    private val mailService: MailService,
    private val passwordEncoder: PasswordEncoder,
    private val properties: KasperProperties,
    private val transactions: TransactionTemplate,
    private val mailRateLimiter: MailRateLimiter,
    private val events: ApplicationEventPublisher,
    private val clock: Clock,
) {

    fun requestReset(email: String, clientIp: String) {
        mailRateLimiter.acquireForClient(clientIp)
        val withinAddressLimit = mailRateLimiter.tryAcquireForAddress(email)
        val record = userService.findEmail(email)?.takeIf { it.isPrimary || it.verified } ?: return
        if (!withinAddressLimit) return
        events.publishEvent(PasswordResetRequested(record.userId, record.id))
    }

    fun sendResetMail(userEmailId: Long) {
        val record = userService.findEmailById(userEmailId)?.takeIf { it.isPrimary || it.verified }
            ?: throw NotFoundException("Email can no longer reset a password")
        val rawToken = SecureTokens.generate()
        tokens.insert(SecureTokens.sha256Hex(rawToken), record.userId, clock.instant().plus(TOKEN_VALIDITY))
        val link = properties.link("/reset-password/confirm?token=" + URLEncoder.encode(rawToken, Charsets.UTF_8))
        val language = userService.findMailLanguage(record.userId)
        mailService.send(record.email, language.locale, "mail.reset.subject", emptyList(), "password-reset", mapOf("link" to link))
    }

    fun confirmReset(rawToken: String, newPassword: String) {
        val passwordHash = checkNotNull(passwordEncoder.encode(newPassword))
        transactions.executeWithoutResult {
            val now = clock.instant()
            val userId = tokens.consume(SecureTokens.sha256Hex(rawToken), now) ?: throw InvalidTokenException()
            userService.updatePasswordHash(userId, passwordHash)
            tokens.invalidateAll(userId, now)
        }
    }

    fun deleteExpiredTokens(): Int = tokens.deleteExpired(clock.instant())

    companion object {
        val TOKEN_VALIDITY: Duration = Duration.ofHours(1)
    }
}
