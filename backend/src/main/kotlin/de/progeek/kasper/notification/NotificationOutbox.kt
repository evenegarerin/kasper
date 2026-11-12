package de.progeek.kasper.notification

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.time.Duration
import java.time.Instant

@Component
class NotificationOutbox(
    private val notifications: NotificationRepository,
    private val jsonMapper: JsonMapper,
    private val mailer: OutboxMailer,
    private val deliveryExecutor: OutboxDeliveryExecutor,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun enqueue(userId: Long, kind: String, payload: Any): Long =
        notifications.insert(userId, kind, jsonMapper.writeValueAsString(payload), clock.instant())

    fun enqueueAccountMail(userId: Long, kind: String, userEmailId: Long): Long {
        require(kind in NotificationKind.ACCOUNT_MAILS) { "Not an account mail kind: $kind" }
        val now = clock.instant()
        val payload = jsonMapper.writeValueAsString(AccountMailPayload(userEmailId))
        val id = notifications.insert(userId, kind, payload, now, nextAttemptAt = now.plus(IMMEDIATE_DELIVERY_LEASE))
        afterCommit { deliveryExecutor.execute { deliverNow(id) } }
        return id
    }

    fun discardPending(userId: Long): Int =
        notifications.deletePending(userId, listOf(NotificationKind.ALERT, NotificationKind.HOOK_UPDATE))

    fun deleteFinishedBefore(cutoff: Instant): Int = notifications.deleteFinishedBefore(cutoff)

    private fun deliverNow(id: Long) {
        try {
            mailer.deliverQueued(id)
        } catch (ex: Exception) {
            log.error("Immediate delivery of notification {} failed; the outbox job retries it", id, ex)
        }
    }

    private fun afterCommit(action: () -> Unit) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action()
            return
        }
        TransactionSynchronizationManager.registerSynchronization(
            object : TransactionSynchronization {
                override fun afterCommit() = action()
            },
        )
    }

    companion object {
        val IMMEDIATE_DELIVERY_LEASE: Duration = Duration.ofMinutes(2)
    }
}
