package de.progeek.kasper.user

import de.progeek.kasper.web.ApiException
import de.progeek.kasper.web.NotFoundException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class UserEmailService(
    private val users: UserRepository,
    private val verification: EmailVerificationService,
    private val mailRateLimiter: MailRateLimiter,
    private val clock: Clock,
) {

    @Transactional(readOnly = true)
    fun isVerifiedEmailOf(userId: Long, email: String): Boolean =
        users.isVerifiedEmailOf(userId, normalizeEmail(email))

    fun addEmail(userId: Long, email: String, clientIp: String): UserEmailResponse {
        mailRateLimiter.acquireForClient(clientIp)
        mailRateLimiter.acquireForUser(userId)
        val normalized = normalizeEmail(email)
        val withinAddressLimit = mailRateLimiter.tryAcquireForAddress(normalized)
        val claim = users.findEmailOfUser(userId, normalized) ?: insertClaim(userId, normalized)
        if (claim.verified) return UserEmailResponse(claim.email, verified = true)
        if (withinAddressLimit && !users.isEmailVerified(normalized)) {
            verification.sendVerification(claim.id, claim.email)
        }
        return UserEmailResponse(claim.email, verified = false)
    }

    private fun insertClaim(userId: Long, email: String): UserEmailRecord {
        val emailId = users.insertEmailIfAbsent(userId, email, primary = false, now = clock.instant())
            ?: return checkNotNull(users.findEmailOfUser(userId, email)) { "Email claim vanished while adding it" }
        return UserEmailRecord(emailId, userId, email, isPrimary = false, verifiedAt = null)
    }

    @Transactional
    fun removeEmail(userId: Long, email: String) {
        val record = users.findEmailOfUser(userId, normalizeEmail(email))
            ?: throw NotFoundException("Email not found")
        if (record.isPrimary) {
            throw ApiException(HttpStatus.BAD_REQUEST, "cannot_delete_primary", "The primary email cannot be removed")
        }
        users.deleteEmail(record.id)
    }
}
