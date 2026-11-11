package de.progeek.kasper.auth

import de.progeek.kasper.common.toDb
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class PasswordResetTokenRepository(private val jdbc: JdbcClient) {

    fun insert(tokenHash: String, userId: Long, expiresAt: Instant) {
        jdbc.sql("INSERT INTO password_reset_token (token_hash, user_id, expires_at) VALUES (:hash, :userId, :expiresAt)")
            .param("hash", tokenHash)
            .param("userId", userId)
            .param("expiresAt", expiresAt.toDb())
            .update()
    }

    fun consume(tokenHash: String, now: Instant): Long? =
        jdbc.sql(
            """
            UPDATE password_reset_token SET used_at = :now
            WHERE token_hash = :hash AND used_at IS NULL AND expires_at > :now
            RETURNING user_id
            """,
        )
            .param("now", now.toDb())
            .param("hash", tokenHash)
            .query(Long::class.javaObjectType)
            .optional()
            .orElse(null)

    fun invalidateAll(userId: Long, now: Instant) {
        jdbc.sql("UPDATE password_reset_token SET used_at = :now WHERE user_id = :userId AND used_at IS NULL")
            .param("now", now.toDb())
            .param("userId", userId)
            .update()
    }

    fun deleteExpired(now: Instant): Int =
        jdbc.sql("DELETE FROM password_reset_token WHERE expires_at <= :now")
            .param("now", now.toDb())
            .update()
}
