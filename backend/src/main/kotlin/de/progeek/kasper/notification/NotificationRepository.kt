package de.progeek.kasper.notification

import de.progeek.kasper.common.toDb
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant

data class OutboxRow(
    val id: Long,
    val userId: Long,
    val kind: String,
    val payload: String,
    val attempts: Int,
)

/** The `notification` outbox. */
@Repository
class NotificationRepository(private val jdbc: JdbcClient) {

    fun insert(userId: Long, kind: String, payloadJson: String, now: Instant): Long =
        jdbc.sql(
            """
            INSERT INTO notification (user_id, kind, payload, created_at)
            VALUES (:userId, :kind, CAST(:payload AS jsonb), :now)
            RETURNING id
            """,
        )
            .param("userId", userId)
            .param("kind", kind)
            .param("payload", payloadJson)
            .param("now", now.toDb())
            .query(Long::class.javaObjectType)
            .single()

    /** Oldest unsent rows of the given kinds, at most [limit]. */
    fun findUnsent(kinds: Collection<String>, limit: Int): List<OutboxRow> =
        jdbc.sql(
            """
            SELECT id, user_id, kind, payload::text AS payload, attempts FROM notification
            WHERE sent_at IS NULL AND kind IN (:kinds)
            ORDER BY created_at, id
            LIMIT :limit
            """,
        )
            .param("kinds", kinds)
            .param("limit", limit)
            .query { rs, _ ->
                OutboxRow(
                    id = rs.getLong("id"),
                    userId = rs.getLong("user_id"),
                    kind = rs.getString("kind"),
                    payload = rs.getString("payload"),
                    attempts = rs.getInt("attempts"),
                )
            }
            .list()

    fun markSent(ids: Collection<Long>, now: Instant) {
        if (ids.isEmpty()) return
        jdbc.sql("UPDATE notification SET sent_at = :now WHERE id IN (:ids) AND sent_at IS NULL")
            .param("now", now.toDb())
            .param("ids", ids)
            .update()
    }

    /** Increments `attempts` of the rows and returns the new maximum attempt count among them. */
    fun recordFailedAttempt(ids: Collection<Long>): Int {
        if (ids.isEmpty()) return 0
        return jdbc.sql("UPDATE notification SET attempts = attempts + 1 WHERE id IN (:ids) RETURNING attempts")
            .param("ids", ids)
            .query(Int::class.javaObjectType)
            .list()
            .filterNotNull()
            .maxOrNull() ?: 0
    }
}
