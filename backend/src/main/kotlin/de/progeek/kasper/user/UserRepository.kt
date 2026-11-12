package de.progeek.kasper.user

import de.progeek.kasper.common.SecureTokens
import de.progeek.kasper.common.getInstant
import de.progeek.kasper.common.getInstantOrNull
import de.progeek.kasper.common.toDb
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class UserRepository(private val jdbc: JdbcClient) {

    data class UserRow(
        val id: Long,
        val passwordHash: String,
        val credentialVersion: Int,
        val createdAt: Instant,
        val mailLanguage: MailLanguage,
    )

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
        jdbc.sql(
            "INSERT INTO users (password_hash, created_at, unsubscribe_token) VALUES (:hash, :now, :unsubscribeToken) RETURNING id",
        )
            .param("hash", passwordHash)
            .param("now", now.toDb())
            .param("unsubscribeToken", SecureTokens.generate())
            .query(Long::class.javaObjectType)
            .single()

    fun deleteUser(userId: Long) {
        jdbc.sql("DELETE FROM users WHERE id = :id").param("id", userId).update()
    }

    fun ensureUnsubscribeToken(userId: Long): String? {
        jdbc.sql("UPDATE users SET unsubscribe_token = :token WHERE id = :id AND unsubscribe_token IS NULL")
            .param("token", SecureTokens.generate())
            .param("id", userId)
            .update()
        return jdbc.sql("SELECT unsubscribe_token FROM users WHERE id = :id")
            .param("id", userId)
            .query(String::class.java)
            .list()
            .firstOrNull()
    }

    fun findUserIdByUnsubscribeToken(token: String): Long? =
        jdbc.sql("SELECT id FROM users WHERE unsubscribe_token = :token")
            .param("token", token)
            .query(Long::class.javaObjectType)
            .list()
            .firstOrNull()

    fun deleteUnverifiedUsersCreatedBefore(cutoff: Instant, now: Instant): Int =
        jdbc.sql(
            """
            DELETE FROM users u
            WHERE u.created_at < :cutoff
              AND NOT EXISTS (SELECT 1 FROM user_email e WHERE e.user_id = u.id AND e.verified_at IS NOT NULL)
              AND NOT EXISTS (
                  SELECT 1 FROM email_verification_token t
                  JOIN user_email e ON e.id = t.user_email_id
                  WHERE e.user_id = u.id AND t.used_at IS NULL AND t.expires_at > :now
              )
            """,
        )
            .param("cutoff", cutoff.toDb())
            .param("now", now.toDb())
            .update()

    fun deleteExpiredVerificationTokens(now: Instant): Int =
        jdbc.sql("DELETE FROM email_verification_token WHERE expires_at <= :now")
            .param("now", now.toDb())
            .update()

    fun findUser(userId: Long): UserRow? =
        jdbc.sql("SELECT id, password_hash, credential_version, created_at, mail_language FROM users WHERE id = :id")
            .param("id", userId)
            .query { rs, _ ->
                UserRow(
                    id = rs.getLong("id"),
                    passwordHash = rs.getString("password_hash"),
                    credentialVersion = rs.getInt("credential_version"),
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

    fun updatePasswordHash(userId: Long, passwordHash: String): Int? =
        jdbc.sql(
            """
            UPDATE users SET password_hash = :hash, credential_version = credential_version + 1
            WHERE id = :id
            RETURNING credential_version
            """,
        )
            .param("hash", passwordHash)
            .param("id", userId)
            .query(Int::class.javaObjectType)
            .list()
            .firstOrNull()

    fun findCredentialVersion(userId: Long): Int? =
        jdbc.sql("SELECT credential_version FROM users WHERE id = :id")
            .param("id", userId)
            .query(Int::class.javaObjectType)
            .list()
            .firstOrNull()

    fun insertEmailIfAbsent(userId: Long, email: String, primary: Boolean, now: Instant): Long? =
        jdbc.sql(
            """
            INSERT INTO user_email (user_id, email, is_primary, created_at)
            VALUES (:userId, :email, :primary, :now)
            ON CONFLICT (user_id, email) DO NOTHING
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
        jdbc.sql(
            """
            SELECT id, user_id, email, is_primary, verified_at FROM user_email
            WHERE email = :email
            ORDER BY verified_at IS NULL, is_primary DESC, created_at DESC, id DESC
            LIMIT 1
            """,
        )
            .param("email", email)
            .query(emailMapper)
            .list()
            .firstOrNull()

    fun findEmailOfUser(userId: Long, email: String): UserEmailRecord? =
        jdbc.sql("SELECT id, user_id, email, is_primary, verified_at FROM user_email WHERE user_id = :userId AND email = :email")
            .param("userId", userId)
            .param("email", email)
            .query(emailMapper)
            .list()
            .firstOrNull()

    fun isEmailVerified(email: String): Boolean =
        jdbc.sql("SELECT EXISTS (SELECT 1 FROM user_email WHERE email = :email AND verified_at IS NOT NULL)")
            .param("email", email)
            .query(Boolean::class.javaObjectType)
            .single()

    fun releaseUnverifiedClaims(email: String, verifiedEmailId: Long) {
        jdbc.sql(
            """
            DELETE FROM users u
            WHERE u.id IN (
                SELECT e.user_id FROM user_email e
                WHERE e.email = :email AND e.id <> :keepId AND e.is_primary AND e.verified_at IS NULL
            )
              AND NOT EXISTS (SELECT 1 FROM user_email v WHERE v.user_id = u.id AND v.verified_at IS NOT NULL)
            """,
        )
            .param("email", email)
            .param("keepId", verifiedEmailId)
            .update()
        jdbc.sql("DELETE FROM user_email WHERE email = :email AND id <> :keepId AND verified_at IS NULL AND NOT is_primary")
            .param("email", email)
            .param("keepId", verifiedEmailId)
            .update()
    }

    fun deleteUnverifiedExtraEmailsCreatedBefore(cutoff: Instant, now: Instant): Int =
        jdbc.sql(
            """
            DELETE FROM user_email e
            WHERE NOT e.is_primary
              AND e.verified_at IS NULL
              AND e.created_at < :cutoff
              AND NOT EXISTS (
                  SELECT 1 FROM email_verification_token t
                  WHERE t.user_email_id = e.id AND t.used_at IS NULL AND t.expires_at > :now
              )
            """,
        )
            .param("cutoff", cutoff.toDb())
            .param("now", now.toDb())
            .update()

    fun findEmailById(id: Long): UserEmailRecord? =
        jdbc.sql("SELECT id, user_id, email, is_primary, verified_at FROM user_email WHERE id = :id")
            .param("id", id)
            .query(emailMapper)
            .optional()
            .orElse(null)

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

    fun markEmailVerified(id: Long, now: Instant): Boolean =
        jdbc.sql("UPDATE user_email SET verified_at = :now WHERE id = :id AND verified_at IS NULL")
            .param("now", now.toDb())
            .param("id", id)
            .update() > 0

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
}
