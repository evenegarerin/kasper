package de.progeek.kasper.notification

import de.progeek.kasper.config.KasperProperties
import de.progeek.kasper.mail.MailCategory
import de.progeek.kasper.mail.MailService
import de.progeek.kasper.user.MailRecipient
import de.progeek.kasper.user.UserService
import de.progeek.kasper.web.NotFoundException
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.time.Duration

data class AlertGroup(val repoName: String, val branchName: String, val link: String, val items: List<AlertItem>)

@Component
class OutboxMailer(
    private val notifications: NotificationRepository,
    private val mailService: MailService,
    private val userService: UserService,
    private val jsonMapper: JsonMapper,
    private val properties: KasperProperties,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(cron = "\${kasper.jobs.mail-cron}")
    @SchedulerLock(name = "mail-outbox")
    fun sendPending() {
        val now = clock.instant()
        notifications.findUnsent(listOf(NotificationKind.HOOK_UPDATE), now, BATCH_SIZE).forEach { row ->
            deliver(row.userId, listOf(row)) { recipient -> sendHookUpdate(recipient, row) }
        }
        notifications.findDueRetries(NotificationKind.ALERT, now, BATCH_SIZE).groupBy { it.userId }.forEach { (userId, userRows) ->
            deliver(userId, userRows) { recipient -> sendWarning(recipient, userRows) }
        }
    }

    fun sendDailyWarnings(): Int {
        val userIds = notifications.findUsersWithFirstAttemptPending(NotificationKind.ALERT)
        userIds.forEach { userId ->
            val rows = notifications.findFirstAttemptPending(userId, NotificationKind.ALERT)
            if (rows.isNotEmpty()) deliver(userId, rows) { recipient -> sendWarning(recipient, rows) }
        }
        if (userIds.isNotEmpty()) log.info("Sent daily warning mails to {} users", userIds.size)
        return userIds.size
    }

    private fun sendWarning(recipient: MailRecipient, rows: List<OutboxRow>) {
        val items = rows.flatMap { jsonMapper.readValue(it.payload, AlertPayload::class.java).items }
        mailService.send(
            recipient.email,
            recipient.language.locale,
            "mail.alert.subject",
            listOf(items.size),
            "vulnerability-alert",
            mapOf("groups" to groupAlerts(items), "count" to items.size),
            MailCategory.NOTIFICATION,
            recipient.unsubscribeToken,
        )
    }

    private fun sendHookUpdate(recipient: MailRecipient, row: OutboxRow) {
        val payload = jsonMapper.readValue(row.payload, HookUpdatePayload::class.java)
        mailService.send(
            recipient.email,
            recipient.language.locale,
            "mail.hookUpdate.subject",
            listOf("v${payload.version}"),
            "hook-update",
            mapOf("version" to payload.version),
            MailCategory.NOTIFICATION,
            recipient.unsubscribeToken,
        )
    }

    private fun groupAlerts(items: List<AlertItem>): List<AlertGroup> =
        items.groupBy { Triple(it.repositoryId, it.branchId, it.repoName to it.branchName) }
            .map { (key, groupItems) ->
                AlertGroup(key.third.first, key.third.second, repoLink(key.first, key.second), groupItems)
            }

    private fun repoLink(repositoryId: Long, branchId: Long) = properties.link("/app/repos/$repositoryId?branch=$branchId")

    private fun deliver(userId: Long, rows: List<OutboxRow>, send: (MailRecipient) -> Unit) {
        val ids = rows.map { it.id }
        try {
            send(userService.findNotificationRecipient(userId))
            notifications.markSent(ids, clock.instant())
        } catch (ex: NotFoundException) {
            rows.forEach { log.warn("Giving up on notification {} ({}): no primary email", it.id, it.kind) }
            notifications.markFailed(ids, clock.instant())
        } catch (ex: Exception) {
            val attempts = notifications.recordFailedAttempt(ids)
            if (attempts >= MAX_ATTEMPTS) {
                rows.forEach { log.warn("Giving up on notification {} ({}) after {} failed attempts", it.id, it.kind, attempts) }
                notifications.markFailed(ids, clock.instant())
            } else {
                val nextAttemptAt = clock.instant().plus(retryDelay(attempts))
                notifications.scheduleRetry(ids, nextAttemptAt)
                log.warn(
                    "Delivery of notifications {} for user {} failed (attempt {}, next attempt at {}): {}",
                    ids, userId, attempts, nextAttemptAt, ex.javaClass.simpleName,
                )
            }
        }
    }

    companion object {
        const val MAX_ATTEMPTS = 5
        private const val BATCH_SIZE = 500
        val RETRY_DELAYS: List<Duration> = listOf(
            Duration.ofMinutes(1),
            Duration.ofMinutes(5),
            Duration.ofMinutes(30),
            Duration.ofMinutes(120),
        )

        fun retryDelay(failedAttempts: Int): Duration = RETRY_DELAYS[(failedAttempts - 1).coerceIn(0, RETRY_DELAYS.lastIndex)]
    }
}
