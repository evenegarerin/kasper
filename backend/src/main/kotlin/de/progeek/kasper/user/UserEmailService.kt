package de.progeek.kasper.user

import de.progeek.kasper.web.ApiException
import de.progeek.kasper.web.NotFoundException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/** A user's additional email addresses. */
@Service
class UserEmailService(
    private val users: UserRepository,
    private val verification: EmailVerificationService,
    private val clock: Clock,
) {

    /** True if [email] (case-insensitive) is a verified address of the user. */
    @Transactional(readOnly = true)
    fun isVerifiedEmailOf(userId: Long, email: String): Boolean =
        users.isVerifiedEmailOf(userId, normalizeEmail(email))

    /**
     * Adds an extra email and mails a verification link. Re-adding an own unverified address resends the link;
     * re-adding an own verified address is a no-op. An address owned by another user yields 409 `email_taken`.
     */
    fun addEmail(userId: Long, email: String): UserEmailResponse {
        val normalized = normalizeEmail(email)
        val emailId = users.insertEmailIfAbsent(userId, normalized, primary = false, now = clock.instant())
        val record = if (emailId != null) {
            UserEmailRecord(emailId, userId, normalized, isPrimary = false, verifiedAt = null)
        } else {
            users.findEmail(normalized)?.takeIf { it.userId == userId }
                ?: throw ApiException(HttpStatus.CONFLICT, "email_taken", "This email address is already in use")
        }
        if (!record.verified) {
            verification.sendVerification(record.id, record.email)
        }
        return UserEmailResponse(record.email, record.verified)
    }

    /** Removes an extra email. The primary email cannot be removed (400 `cannot_delete_primary`). */
    @Transactional
    fun removeEmail(userId: Long, email: String) {
        val record = users.findEmail(normalizeEmail(email))?.takeIf { it.userId == userId }
            ?: throw NotFoundException("Email not found")
        if (record.isPrimary) {
            throw ApiException(HttpStatus.BAD_REQUEST, "cannot_delete_primary", "The primary email cannot be removed")
        }
        users.deleteEmail(record.id)
    }
}
