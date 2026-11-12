package de.progeek.kasper.user

import de.progeek.kasper.security.CredentialVersions
import de.progeek.kasper.web.NotFoundException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant

@Service
class UserService(
    private val users: UserRepository,
    private val clock: Clock,
) : CredentialVersions {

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

    @Transactional
    fun findNotificationRecipient(userId: Long): MailRecipient {
        val email = users.findPrimaryEmail(userId) ?: throw NotFoundException("User not found")
        val unsubscribeToken = users.ensureUnsubscribeToken(userId) ?: throw NotFoundException("User not found")
        return MailRecipient(email, findMailLanguage(userId), unsubscribeToken)
    }

    @Transactional(readOnly = true)
    fun findUserIdByUnsubscribeToken(token: String): Long? =
        token.trim().takeIf { it.isNotEmpty() }?.let { users.findUserIdByUnsubscribeToken(it) }

    @Transactional
    fun deleteUser(userId: Long) = users.deleteUser(userId)

    @Transactional
    fun deleteUnverifiedUsersCreatedBefore(cutoff: Instant): Int =
        users.deleteUnverifiedUsersCreatedBefore(cutoff, clock.instant())

    @Transactional
    fun deleteUnverifiedExtraEmailsCreatedBefore(cutoff: Instant): Int =
        users.deleteUnverifiedExtraEmailsCreatedBefore(cutoff, clock.instant())

    @Transactional
    fun deleteExpiredVerificationTokens(): Int = users.deleteExpiredVerificationTokens(clock.instant())

    @Transactional
    fun updateMailLanguage(userId: Long, language: MailLanguage): UserResponse? {
        if (!users.updateMailLanguage(userId, language)) return null
        return findUser(userId)
    }

    @Transactional(readOnly = true)
    fun findEmail(email: String): UserEmailRecord? = users.findEmail(normalizeEmail(email))

    @Transactional(readOnly = true)
    fun findEmailById(userEmailId: Long): UserEmailRecord? = users.findEmailById(userEmailId)

    @Transactional(readOnly = true)
    fun isPrimaryEmailVerified(userId: Long): Boolean =
        users.findEmailsOfUser(userId).any { it.isPrimary && it.verified }

    @Transactional(readOnly = true)
    fun findPasswordHash(userId: Long): String? = users.findUser(userId)?.passwordHash

    @Transactional(readOnly = true)
    fun findCredentials(userId: Long): UserCredentials? =
        users.findUser(userId)?.let { UserCredentials(it.passwordHash, it.credentialVersion) }

    @Transactional(readOnly = true)
    override fun currentVersion(userId: Long): Int? = users.findCredentialVersion(userId)

    @Transactional
    fun updatePasswordHash(userId: Long, passwordHash: String): Int? = users.updatePasswordHash(userId, passwordHash)

    @Transactional
    fun registerUnverified(email: String, passwordHash: String): Long? {
        val normalized = normalizeEmail(email)
        if (users.isEmailVerified(normalized)) return null
        val now = clock.instant()
        val userId = users.insertUser(passwordHash, now)
        return checkNotNull(users.insertEmailIfAbsent(userId, normalized, primary = true, now = now)) {
            "A new user already has an email"
        }
    }

    @Transactional
    fun createVerifiedUser(email: String, passwordHash: String): Long? {
        val normalized = normalizeEmail(email)
        if (users.isEmailVerified(normalized)) return null
        val now = clock.instant()
        val userId = users.insertUser(passwordHash, now)
        val emailId = checkNotNull(users.insertEmailIfAbsent(userId, normalized, primary = true, now = now)) {
            "A new user already has an email"
        }
        users.markEmailVerified(emailId, now)
        users.releaseUnverifiedClaims(normalized, emailId)
        return userId
    }
}
