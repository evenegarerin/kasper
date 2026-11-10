package de.progeek.kasper.auth

import de.progeek.kasper.common.SecureTokens
import de.progeek.kasper.config.KasperProperties
import de.progeek.kasper.mail.MailDeliveryException
import de.progeek.kasper.mail.MailService
import de.progeek.kasper.user.UserService
import de.progeek.kasper.web.InvalidTokenException
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.net.URLEncoder
import java.time.Clock
import java.time.Duration

/** Password reset links: valid 1 hour, single use. */
@Service
class PasswordResetService(
    private val tokens: PasswordResetTokenRepository,
    private val userService: UserService,
    private val mailService: MailService,
    private val passwordEncoder: PasswordEncoder,
    private val properties: KasperProperties,
    private val transactions: TransactionTemplate,
    private val clock: Clock,
) {

    /**
     * Mails a reset link if [email] is the primary or a verified address of an account. Silently does nothing
     * otherwise, so callers can't tell whether an account exists.
     */
    fun requestReset(email: String) {
        val record = userService.findEmail(email)?.takeIf { it.isPrimary || it.verified } ?: return
        val rawToken = SecureTokens.generate()
        tokens.insert(SecureTokens.sha256Hex(rawToken), record.userId, clock.instant().plus(TOKEN_VALIDITY))
        val link = properties.link("/reset-password/confirm?token=" + URLEncoder.encode(rawToken, Charsets.UTF_8))
        val language = userService.findMailLanguage(record.userId)
        try {
            mailService.send(record.email, language.locale, "mail.reset.subject", emptyList(), "password-reset", mapOf("link" to link))
        } catch (_: MailDeliveryException) {
            // Already logged without the recipient.
        }
    }

    /** Sets a new password for the token's user, or throws [InvalidTokenException]. */
    fun confirmReset(rawToken: String, newPassword: String) {
        val passwordHash = checkNotNull(passwordEncoder.encode(newPassword)) // outside the transaction: slow on purpose
        transactions.executeWithoutResult {
            val now = clock.instant()
            val userId = tokens.consume(SecureTokens.sha256Hex(rawToken), now) ?: throw InvalidTokenException()
            userService.updatePasswordHash(userId, passwordHash)
            tokens.invalidateAll(userId, now)
        }
    }

    companion object {
        val TOKEN_VALIDITY: Duration = Duration.ofHours(1)
    }
}
