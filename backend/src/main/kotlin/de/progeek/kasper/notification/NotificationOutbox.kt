package de.progeek.kasper.notification

import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.time.Instant

@Component
class NotificationOutbox(
    private val notifications: NotificationRepository,
    private val jsonMapper: JsonMapper,
    private val clock: Clock,
) {
    fun enqueue(userId: Long, kind: String, payload: Any): Long =
        notifications.insert(userId, kind, jsonMapper.writeValueAsString(payload), clock.instant())

    fun discardPending(userId: Long): Int =
        notifications.deletePending(userId, listOf(NotificationKind.ALERT, NotificationKind.HOOK_UPDATE))

    fun deleteFinishedBefore(cutoff: Instant): Int = notifications.deleteFinishedBefore(cutoff)
}
