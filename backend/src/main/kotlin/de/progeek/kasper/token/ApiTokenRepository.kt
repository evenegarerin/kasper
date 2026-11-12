package de.progeek.kasper.token

import de.progeek.kasper.common.getInstant
import de.progeek.kasper.common.getInstantOrNull
import de.progeek.kasper.common.toDb
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class ApiTokenRepository(private val jdbc: JdbcClient) {

    fun insert(userId: Long, name: String, tokenHash: String, now: Instant): Long =
        jdbc.sql(
            "INSERT INTO api_token (user_id, name, token_hash, created_at) VALUES (:userId, :name, :hash, :now) RETURNING id",
        )
            .param("userId", userId)
            .param("name", name)
            .param("hash", tokenHash)
            .param("now", now.toDb())
            .query(Long::class.javaObjectType)
            .single()

    fun insertIfAbsent(userId: Long, name: String, tokenHash: String, now: Instant): Long? =
        jdbc.sql(
            """
            INSERT INTO api_token (user_id, name, token_hash, created_at) VALUES (:userId, :name, :hash, :now)
            ON CONFLICT (token_hash) DO NOTHING
            RETURNING id
            """,
        )
            .param("userId", userId)
            .param("name", name)
            .param("hash", tokenHash)
            .param("now", now.toDb())
            .query(Long::class.javaObjectType)
            .optional()
            .orElse(null)

    fun lockOwner(userId: Long) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended('api_token:' || :userId, 0))")
            .param("userId", userId)
            .query()
            .singleRow()
    }

    fun countByUser(userId: Long): Int =
        jdbc.sql("SELECT count(*) FROM api_token WHERE user_id = :userId")
            .param("userId", userId)
            .query(Int::class.javaObjectType)
            .single()

    fun findByUser(userId: Long): List<ApiTokenSummary> =
        jdbc.sql(
            """
            SELECT id, name, created_at, last_used_at FROM api_token
            WHERE user_id = :userId
            ORDER BY created_at DESC, id DESC
            """,
        )
            .param("userId", userId)
            .query { rs, _ ->
                ApiTokenSummary(
                    id = rs.getLong("id"),
                    name = rs.getString("name"),
                    createdAt = rs.getInstant("created_at"),
                    lastUsedAt = rs.getInstantOrNull("last_used_at"),
                )
            }
            .list()

    fun delete(userId: Long, id: Long): Int =
        jdbc.sql("DELETE FROM api_token WHERE id = :id AND user_id = :userId")
            .param("id", id)
            .param("userId", userId)
            .update()

    fun touch(tokenHash: String, now: Instant): Long? =
        jdbc.sql("UPDATE api_token SET last_used_at = :now WHERE token_hash = :hash RETURNING user_id")
            .param("now", now.toDb())
            .param("hash", tokenHash)
            .query(Long::class.javaObjectType)
            .optional()
            .orElse(null)
}
