package de.progeek.kasper.user

import de.progeek.kasper.web.NotFoundException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class UserService(
    private val users: UserRepository,
    private val clock: Clock,
) {

    /** The user's primary email address (lowercased). Throws [NotFoundException] for unknown users. */
    @Transactional(readOnly = true)
    fun findPrimaryEmail(userId: Long): String =
        users.findPrimaryEmail(userId) ?: throw NotFoundException("User not found")

    @Transactional(readOnly = true)
    fun findUser(userId: Long): UserResponse? {
        val user = users.findUser(userId) ?: return null
        val emails = users.findEmailsOfUser(userId)
        val primary = emails.firstOrNull { it.isPrimary } ?: return null
        return UserResponse(
            id = user.id,
            email = primary.email,
            emails = emails.map { UserEmailResponse(it.email, it.verified) },
            createdAt = user.createdAt,
            mailLanguage = user.mailLanguage.code,
        )
    }

    @Transactional(readOnly = true)
    fun findMailLanguage(userId: Long): MailLanguage = users.findMailLanguage(userId) ?: MailLanguage.DEFAULT

    @Transactional(readOnly = true)
    fun findMailRecipient(userId: Long): MailRecipient {
        val email = users.findPrimaryEmail(userId) ?: throw NotFoundException("User not found")
        return MailRecipient(email, findMailLanguage(userId))
    }

    @Transactional
    fun updateMailLanguage(userId: Long, language: MailLanguage): UserResponse? {
        if (!users.updateMailLanguage(userId, language)) return null
        return findUser(userId)
    }

    @Transactional(readOnly = true)
    fun findEmail(email: String): UserEmailRecord? = users.findEmail(normalizeEmail(email))

    @Transactional(readOnly = true)
    fun isPrimaryEmailVerified(userId: Long): Boolean =
        users.findEmailsOfUser(userId).any { it.isPrimary && it.verified }

    @Transactional(readOnly = true)
    fun findPasswordHash(userId: Long): String? = users.findUser(userId)?.passwordHash

    @Transactional
    fun updatePasswordHash(userId: Long, passwordHash: String) = users.updatePasswordHash(userId, passwordHash)

    /**
     * Registers a user with an unverified primary email and returns the `user_email` id that needs a
     * verification mail, or null if nothing should be sent.
     *
     * If the address already belongs to an *unverified* primary account, that account's password is replaced
     * and its outstanding verification links are invalidated, so only the latest registrant's link works.
     * Verified accounts and addresses used as extra emails are left untouched (returns null).
     */
    @Transactional
    fun registerOrRefreshUnverified(email: String, passwordHash: String): Long? {
        val normalized = normalizeEmail(email)
        val existing = users.findEmail(normalized)
        if (existing != null) {
            if (!existing.isPrimary || existing.verified) return null
            users.updatePasswordHash(existing.userId, passwordHash)
            users.deleteUnusedVerificationTokens(existing.id)
            return existing.id
        }
        val now = clock.instant()
        val userId = users.insertUser(passwordHash, now)
        val emailId = users.insertEmailIfAbsent(userId, normalized, primary = true, now = now)
        if (emailId == null) {
            // Lost a race against a concurrent registration of the same address.
            users.deleteUser(userId)
        }
        return emailId
    }

    /**
     * Creates a user whose primary email is already verified, for seeding the dev demo account.
     * Returns the new user id, or null if the address is already registered (nothing is changed then).
     */
    @Transactional
    fun createVerifiedUser(email: String, passwordHash: String): Long? {
        val normalized = normalizeEmail(email)
        if (users.findEmail(normalized) != null) return null
        val now = clock.instant()
        val userId = users.insertUser(passwordHash, now)
        val emailId = users.insertEmailIfAbsent(userId, normalized, primary = true, now = now)
        if (emailId == null) {
            // Lost a race against a concurrent registration of the same address.
            users.deleteUser(userId)
            return null
        }
        users.markEmailVerified(emailId, now)
        return userId
    }
}
