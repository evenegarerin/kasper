package de.progeek.kasper.user

import de.progeek.kasper.common.SecureTokens
import de.progeek.kasper.config.KasperProperties
import de.progeek.kasper.mail.MailDeliveryException
import de.progeek.kasper.mail.MailService
import de.progeek.kasper.web.InvalidTokenException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.net.URLEncoder
import java.time.Clock
import java.time.Duration

/** Issues and redeems email verification links (valid 24 hours, single use). */
@Service
class EmailVerificationService(
    private val users: UserRepository,
    private val mailService: MailService,
    private val properties: KasperProperties,
    private val clock: Clock,
) {

    /**
     * Creates a verification token for the given `user_email` and mails the link to [email].
     * Must not be called inside a transaction (mail is sent synchronously). Delivery failures are logged
     * by [MailService] and otherwise ignored so they don't reveal anything to the HTTP caller.
     */
    fun sendVerification(userEmailId: Long, email: String) {
        val rawToken = SecureTokens.generate()
        users.insertVerificationToken(
            tokenHash = SecureTokens.sha256Hex(rawToken),
            userEmailId = userEmailId,
            expiresAt = clock.instant().plus(TOKEN_VALIDITY),
        )
        val link = properties.link("/verify?token=" + URLEncoder.encode(rawToken, Charsets.UTF_8))
        val language = users.findMailLanguageOfEmail(userEmailId) ?: MailLanguage.DEFAULT
        try {
            mailService.send(email, language.locale, "mail.verify.subject", emptyList(), "verify-email", mapOf("link" to link))
        } catch (_: MailDeliveryException) {
            // Already logged without the recipient.
        }
    }

    /** Marks the email belonging to [rawToken] as verified, or throws [InvalidTokenException]. */
    @Transactional
    fun verify(rawToken: String) {
        val now = clock.instant()
        val emailId = users.consumeVerificationToken(SecureTokens.sha256Hex(rawToken), now)
            ?: throw InvalidTokenException()
        users.markEmailVerified(emailId, now)
    }

    companion object {
        val TOKEN_VALIDITY: Duration = Duration.ofHours(24)
    }
}
