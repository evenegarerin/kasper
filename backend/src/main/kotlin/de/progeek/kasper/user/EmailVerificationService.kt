package de.progeek.kasper.user

import de.progeek.kasper.common.SecureTokens
import de.progeek.kasper.config.KasperProperties
import de.progeek.kasper.mail.MailService
import de.progeek.kasper.web.InvalidTokenException
import de.progeek.kasper.web.NotFoundException
import org.springframework.context.ApplicationEventPublisher
import org.springframework.dao.DuplicateKeyException
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.net.URLEncoder
import java.time.Clock
import java.time.Duration

data class EmailVerificationRequested(val userId: Long, val userEmailId: Long)

@Service
class EmailVerificationService(
    private val users: UserRepository,
    private val mailService: MailService,
    private val properties: KasperProperties,
    private val transactions: TransactionTemplate,
    private val events: ApplicationEventPublisher,
    private val clock: Clock,
) {

    fun requestVerification(userEmailId: Long) {
        val claim = users.findEmailById(userEmailId) ?: return
        events.publishEvent(EmailVerificationRequested(claim.userId, claim.id))
    }

    fun sendVerification(userEmailId: Long) {
        val claim = users.findEmailById(userEmailId)
            ?.takeUnless { it.verified || users.isEmailVerified(it.email) }
            ?: throw NotFoundException("Email no longer awaits verification")
        val rawToken = SecureTokens.generate()
        users.insertVerificationToken(
            tokenHash = SecureTokens.sha256Hex(rawToken),
            userEmailId = userEmailId,
            expiresAt = clock.instant().plus(TOKEN_VALIDITY),
        )
        val link = properties.link("/verify?token=" + URLEncoder.encode(rawToken, Charsets.UTF_8))
        val language = users.findMailLanguageOfEmail(userEmailId) ?: MailLanguage.DEFAULT
        mailService.send(claim.email, language.locale, "mail.verify.subject", emptyList(), "verify-email", mapOf("link" to link))
    }

    fun verify(rawToken: String) {
        try {
            transactions.executeWithoutResult { verifyInTransaction(rawToken) }
        } catch (_: DuplicateKeyException) {
            throw InvalidTokenException()
        }
    }

    private fun verifyInTransaction(rawToken: String) {
        val now = clock.instant()
        val emailId = users.consumeVerificationToken(SecureTokens.sha256Hex(rawToken), now)
            ?: throw InvalidTokenException()
        val claim = users.findEmailById(emailId) ?: throw InvalidTokenException()
        if (claim.verified) return
        if (users.isEmailVerified(claim.email)) throw InvalidTokenException()
        users.markEmailVerified(emailId, now)
        users.releaseUnverifiedClaims(claim.email, emailId)
    }

    companion object {
        val TOKEN_VALIDITY: Duration = Duration.ofHours(24)
    }
}
