package de.progeek.kasper.notification

import de.progeek.kasper.common.toDb
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class HookUpdateNoticeRepository(private val jdbc: JdbcClient) {

    fun insertIfAbsent(userId: Long, hookVersion: Int, now: Instant): Boolean =
        jdbc.sql(
            """
            INSERT INTO hook_update_notice (user_id, hook_version, created_at) VALUES (:userId, :version, :now)
            ON CONFLICT DO NOTHING
            """,
        )
            .param("userId", userId)
            .param("version", hookVersion)
            .param("now", now.toDb())
            .update() == 1

    fun findLatestScannerVersionPerUser(): List<Pair<Long, String>> =
        jdbc.sql(
            """
            SELECT DISTINCT ON (r.user_id) r.user_id, s.scanner_version
            FROM scan s
            JOIN branch b ON b.id = s.branch_id
            JOIN repository r ON r.id = b.repository_id
            ORDER BY r.user_id, s.received_at DESC, s.id DESC
            """,
        )
            .query { rs, _ -> rs.getLong("user_id") to rs.getString("scanner_version") }
            .list()
}
