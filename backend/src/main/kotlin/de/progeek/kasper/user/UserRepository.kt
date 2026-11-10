package de.progeek.kasper.user

import de.progeek.kasper.common.getInstant
import de.progeek.kasper.common.getInstantOrNull
import de.progeek.kasper.common.toDb
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant

/** Persistence for `users`, `user_email` and `email_verification_token`. Internal to the user feature. */
@Repository
class UserRepository(private val jdbc: JdbcClient) {

    data class UserRow(val id: Long, val passwordHash: String, val createdAt: Instant, val mailLanguage: MailLanguage)

    private val emailMapper = RowMapper { rs, _ ->
        UserEmailRecord(
            id = rs.getLong("id"),
            userId = rs.getLong("user_id"),
            email = rs.getString("email"),
            isPrimary = rs.getBoolean("is_primary"),
            verifiedAt = rs.getInstantOrNull("verified_at"),
        )
    }

    fun insertUser(passwordHash: String, now: Instant): Long =
        jdbc.sql("INSERT INTO users (password_hash, created_at) VALUES (:hash, :now) RETURNING id")
            .param("hash", passwordHash)
            .param("now", now.toDb())
            .query(Long::class.javaObjectType)
            .single()

    fun deleteUser(userId: Long) {
        jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update()
    }

    fun findUser(userId: Long): UserRow? =
        jdbc.sql("SELECT id, password_hash, created_at, mail_language FROM users WHERE id = :id")
            .param("id", userId)
            .query { rs, _ ->
                UserRow(
                    id = rs.getLong("id"),
                    passwordHash = rs.getString("password_hash"),
                    createdAt = rs.getInstant("created_at"),
                    mailLanguage = MailLanguage.fromCode(rs.getString("mail_language")) ?: MailLanguage.DEFAULT,
                )
            }
            .optional()
            .orElse(null)

    fun updateMailLanguage(userId: Long, language: MailLanguage): Boolean =
        jdbc.sql("UPDATE users SET mail_language = :language WHERE id = :id")
            .param("language", language.code)
            .param("id", userId)
            .update() > 0

    fun findMailLanguage(userId: Long): MailLanguage? =
        jdbc.sql("SELECT mail_language FROM users WHERE id = :id")
            .param("id", userId)
            .query(String::class.java)
            .optional()
            .map { MailLanguage.fromCode(it) ?: MailLanguage.DEFAULT }
            .orElse(null)

    fun findMailLanguageOfEmail(userEmailId: Long): MailLanguage? =
        jdbc.sql("SELECT u.mail_language FROM users u JOIN user_email e ON e.user_id = u.id WHERE e.id = :id")
            .param("id", userEmailId)
            .query(String::class.java)
            .optional()
            .map { MailLanguage.fromCode(it) ?: MailLanguage.DEFAULT }
            .orElse(null)

    fun updatePasswordHash(userId: Long, passwordHash: String) {
        jdbc.sql("UPDATE users SET password_hash = :hash WHERE id = :id")
            .param("hash", passwordHash)
            .param("id", userId)
            .update()
    }

    /** Inserts an email; returns its id, or null if the address is already registered (to anyone). */
    fun insertEmailIfAbsent(userId: Long, email: String, primary: Boolean, now: Instant): Long? =
        jdbc.sql(
            """
            INSERT INTO user_email (user_id, email, is_primary, created_at)
            VALUES (:userId, :email, :primary, :now)
            ON CONFLICT (email) DO NOTHING
            RETURNING id
            """,
        )
            .param("userId", userId)
            .param("email", email)
            .param("primary", primary)
            .param("now", now.toDb())
            .query(Long::class.javaObjectType)
            .optional()
            .orElse(null)

    fun findEmail(email: String): UserEmailRecord? =
        jdbc.sql("SELECT id, user_id, email, is_primary, verified_at FROM user_email WHERE email = :email")
            .param("email", email)
            .query(emailMapper)
            .optional()
            .orElse(null)

    fun findEmailById(id: Long): UserEmailRecord? =
        jdbc.sql("SELECT id, user_id, email, is_primary, verified_at FROM user_email WHERE id = :id")
            .param("id", id)
            .query(emailMapper)
            .optional()
            .orElse(null)

    /** Primary email first, then the others in creation order. */
    fun findEmailsOfUser(userId: Long): List<UserEmailRecord> =
        jdbc.sql(
            """
            SELECT id, user_id, email, is_primary, verified_at FROM user_email
            WHERE user_id = :userId
            ORDER BY is_primary DESC, created_at, id
            """,
        )
            .param("userId", userId)
            .query(emailMapper)
            .list()

    fun findPrimaryEmail(userId: Long): String? =
        jdbc.sql("SELECT email FROM user_email WHERE user_id = :userId AND is_primary")
            .param("userId", userId)
            .query(String::class.java)
            .optional()
            .orElse(null)

    fun isVerifiedEmailOf(userId: Long, email: String): Boolean =
        jdbc.sql(
            """
            SELECT EXISTS (
                SELECT 1 FROM user_email
                WHERE user_id = :userId AND email = :email AND verified_at IS NOT NULL
            )
            """,
        )
            .param("userId", userId)
            .param("email", email)
            .query(Boolean::class.javaObjectType)
            .single()

    fun deleteEmail(id: Long) {
        jdbc.sql("DELETE FROM user_email WHERE id = :id").param("id", id).update()
    }

    fun markEmailVerified(id: Long, now: Instant) {
        jdbc.sql("UPDATE user_email SET verified_at = :now WHERE id = :id AND verified_at IS NULL")
            .param("now", now.toDb())
            .param("id", id)
            .update()
    }

    fun insertVerificationToken(tokenHash: String, userEmailId: Long, expiresAt: Instant) {
        jdbc.sql(
            """
            INSERT INTO email_verification_token (token_hash, user_email_id, expires_at)
            VALUES (:hash, :emailId, :expiresAt)
            """,
        )
            .param("hash", tokenHash)
            .param("emailId", userEmailId)
            .param("expiresAt", expiresAt.toDb())
            .update()
    }

    /** Atomically marks a valid, unused, unexpired token as used; returns its user_email id or null. */
    fun consumeVerificationToken(tokenHash: String, now: Instant): Long? =
        jdbc.sql(
            """
            UPDATE email_verification_token SET used_at = :now
            WHERE token_hash = :hash AND used_at IS NULL AND expires_at > :now
            RETURNING user_email_id
            """,
        )
            .param("now", now.toDb())
            .param("hash", tokenHash)
            .query(Long::class.javaObjectType)
            .optional()
            .orElse(null)

    fun deleteUnusedVerificationTokens(userEmailId: Long) {
        jdbc.sql("DELETE FROM email_verification_token WHERE user_email_id = :id AND used_at IS NULL")
            .param("id", userEmailId)
            .update()
    }
}
