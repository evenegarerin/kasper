package de.progeek.kasper.notification

import de.progeek.kasper.common.getInstant
import de.progeek.kasper.common.toDb
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Types
import java.time.Instant

data class OutboxRow(
    val id: Long,
    val userId: Long,
    val kind: String,
    val payload: String,
    val attempts: Int,
    val createdAt: Instant,
)

@Repository
class NotificationRepository(private val jdbc: JdbcClient) {

    fun insert(userId: Long, kind: String, payloadJson: String, now: Instant, nextAttemptAt: Instant? = null): Long =
        jdbc.sql(
            """
            INSERT INTO notification (user_id, kind, payload, created_at, next_attempt_at)
            VALUES (:userId, :kind, CAST(:payload AS jsonb), :now, :nextAttemptAt)
            RETURNING id
            """,
        )
            .param("userId", userId)
            .param("kind", kind)
            .param("payload", payloadJson)
            .param("now", now.toDb())
            .param("nextAttemptAt", nextAttemptAt?.toDb(), Types.TIMESTAMP_WITH_TIMEZONE)
            .query(Long::class.javaObjectType)
            .single()

    fun findPending(id: Long): OutboxRow? =
        jdbc.sql(
            """
            SELECT id, user_id, kind, payload::text AS payload, attempts, created_at FROM notification
            WHERE id = :id AND sent_at IS NULL AND failed_at IS NULL
            """,
        )
            .param("id", id)
            .query { rs, _ -> rs.toOutboxRow() }
            .list()
            .firstOrNull()

    fun findUnsent(kinds: Collection<String>, now: Instant, limit: Int): List<OutboxRow> =
        jdbc.sql(
            """
            SELECT id, user_id, kind, payload::text AS payload, attempts, created_at FROM notification
            WHERE sent_at IS NULL AND failed_at IS NULL AND kind IN (:kinds)
              AND (next_attempt_at IS NULL OR next_attempt_at <= :now)
            ORDER BY created_at, id
            LIMIT :limit
            """,
        )
            .param("kinds", kinds)
            .param("now", now.toDb())
            .param("limit", limit)
            .query { rs, _ -> rs.toOutboxRow() }
            .list()

    fun findDueRetries(kind: String, now: Instant, limit: Int): List<OutboxRow> =
        jdbc.sql(
            """
            SELECT id, user_id, kind, payload::text AS payload, attempts, created_at FROM notification
            WHERE sent_at IS NULL AND failed_at IS NULL AND kind = :kind AND attempts > 0
              AND (next_attempt_at IS NULL OR next_attempt_at <= :now)
            ORDER BY created_at, id
            LIMIT :limit
            """,
        )
            .param("kind", kind)
            .param("now", now.toDb())
            .param("limit", limit)
            .query { rs, _ -> rs.toOutboxRow() }
            .list()

    fun findUsersWithFirstAttemptPending(kind: String): List<Long> =
        jdbc.sql("SELECT DISTINCT user_id FROM notification WHERE sent_at IS NULL AND failed_at IS NULL AND kind = :kind AND attempts = 0 ORDER BY user_id")
            .param("kind", kind)
            .query(Long::class.javaObjectType)
            .list()
            .filterNotNull()

    fun findFirstAttemptPending(userId: Long, kind: String): List<OutboxRow> =
        jdbc.sql(
            """
            SELECT id, user_id, kind, payload::text AS payload, attempts, created_at FROM notification
            WHERE sent_at IS NULL AND failed_at IS NULL AND kind = :kind AND attempts = 0 AND user_id = :userId
            ORDER BY created_at, id
            """,
        )
            .param("kind", kind)
            .param("userId", userId)
            .query { rs, _ -> rs.toOutboxRow() }
            .list()

    fun markSent(ids: Collection<Long>, now: Instant) {
        if (ids.isEmpty()) return
        jdbc.sql("UPDATE notification SET sent_at = :now WHERE id = ANY(CAST(:ids AS bigint[])) AND sent_at IS NULL")
            .param("now", now.toDb())
            .param("ids", ids.toTypedArray())
            .update()
    }

    fun markFailed(ids: Collection<Long>, now: Instant) {
        if (ids.isEmpty()) return
        jdbc.sql("UPDATE notification SET failed_at = :now WHERE id = ANY(CAST(:ids AS bigint[])) AND sent_at IS NULL AND failed_at IS NULL")
            .param("now", now.toDb())
            .param("ids", ids.toTypedArray())
            .update()
    }

    fun deletePending(userId: Long, kinds: Collection<String>): Int =
        jdbc.sql("DELETE FROM notification WHERE user_id = :userId AND kind IN (:kinds) AND sent_at IS NULL AND failed_at IS NULL")
            .param("userId", userId)
            .param("kinds", kinds)
            .update()

    fun deleteFinishedBefore(cutoff: Instant): Int =
        jdbc.sql(
            """
            DELETE FROM notification
            WHERE (sent_at IS NOT NULL OR failed_at IS NOT NULL) AND coalesce(sent_at, failed_at) < :cutoff
            """,
        )
            .param("cutoff", cutoff.toDb())
            .update()

    fun recordFailedAttempt(ids: Collection<Long>): Int {
        if (ids.isEmpty()) return 0
        return jdbc.sql("UPDATE notification SET attempts = attempts + 1 WHERE id = ANY(CAST(:ids AS bigint[])) RETURNING attempts")
            .param("ids", ids.toTypedArray())
            .query(Int::class.javaObjectType)
            .list()
            .filterNotNull()
            .maxOrNull() ?: 0
    }

    fun scheduleRetry(ids: Collection<Long>, nextAttemptAt: Instant) {
        if (ids.isEmpty()) return
        jdbc.sql("UPDATE notification SET next_attempt_at = :nextAttemptAt WHERE id = ANY(CAST(:ids AS bigint[])) AND sent_at IS NULL")
            .param("nextAttemptAt", nextAttemptAt.toDb())
            .param("ids", ids.toTypedArray())
            .update()
    }

    private fun ResultSet.toOutboxRow() = OutboxRow(
        id = getLong("id"),
        userId = getLong("user_id"),
        kind = getString("kind"),
        payload = getString("payload"),
        attempts = getInt("attempts"),
        createdAt = getInstant("created_at"),
    )
}
