package de.progeek.kasper.notification

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository

@Repository
class NotificationSettingsRepository(private val jdbc: JdbcClient) {

    fun findDefault(userId: Long): NotificationMode? =
        jdbc.sql("SELECT mode FROM notification_setting WHERE user_id = :userId AND repository_id IS NULL")
            .param("userId", userId)
            .query(String::class.java)
            .optional()
            .map(NotificationMode::valueOf)
            .orElse(null)

    fun findRepositoryOverrides(userId: Long): List<RepositoryNotificationSetting> =
        jdbc.sql(
            """
            SELECT repository_id, mode FROM notification_setting
            WHERE user_id = :userId AND repository_id IS NOT NULL
            ORDER BY repository_id
            """,
        )
            .param("userId", userId)
            .query { rs, _ -> RepositoryNotificationSetting(rs.getLong("repository_id"), rs.getString("mode")) }
            .list()

    /** Effective mode for (user, repository): repository override, else user default, else null. */
    fun findEffective(userId: Long, repositoryId: Long): NotificationMode? =
        jdbc.sql(
            """
            SELECT mode FROM notification_setting
            WHERE user_id = :userId AND (repository_id = :repositoryId OR repository_id IS NULL)
            ORDER BY repository_id NULLS LAST
            LIMIT 1
            """,
        )
            .param("userId", userId)
            .param("repositoryId", repositoryId)
            .query(String::class.java)
            .optional()
            .map(NotificationMode::valueOf)
            .orElse(null)

    fun countOwnedRepositories(userId: Long, repositoryIds: Collection<Long>): Int =
        jdbc.sql("SELECT count(*) FROM repository WHERE user_id = :userId AND id IN (:ids)")
            .param("userId", userId)
            .param("ids", repositoryIds)
            .query(Int::class.javaObjectType)
            .single()

    fun upsertDefault(userId: Long, mode: NotificationMode) {
        jdbc.sql(
            """
            INSERT INTO notification_setting (user_id, repository_id, mode) VALUES (:userId, NULL, :mode)
            ON CONFLICT (user_id) WHERE repository_id IS NULL DO UPDATE SET mode = EXCLUDED.mode
            """,
        )
            .param("userId", userId)
            .param("mode", mode.name)
            .update()
    }

    fun deleteRepositoryOverrides(userId: Long) {
        jdbc.sql("DELETE FROM notification_setting WHERE user_id = :userId AND repository_id IS NOT NULL")
            .param("userId", userId)
            .update()
    }

    fun insertRepositoryOverride(userId: Long, repositoryId: Long, mode: NotificationMode) {
        jdbc.sql("INSERT INTO notification_setting (user_id, repository_id, mode) VALUES (:userId, :repositoryId, :mode)")
            .param("userId", userId)
            .param("repositoryId", repositoryId)
            .param("mode", mode.name)
            .update()
    }
}
