package de.progeek.kasper.notification

import de.progeek.kasper.auth.PasswordResetService
import de.progeek.kasper.config.KasperProperties
import de.progeek.kasper.mail.MailCategory
import de.progeek.kasper.mail.MailDeliveryException
import de.progeek.kasper.mail.MailFailure
import de.progeek.kasper.mail.MailService
import de.progeek.kasper.user.EmailVerificationService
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
import java.time.Instant

data class AlertGroup(val repoName: String, val branchName: String, val link: String, val items: List<AlertItem>)

@Component
class OutboxMailer(
    private val notifications: NotificationRepository,
    private val mailService: MailService,
    private val userService: UserService,
    private val emailVerification: EmailVerificationService,
    private val passwordReset: PasswordResetService,
    private val jsonMapper: JsonMapper,
    private val properties: KasperProperties,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(cron = "\${kasper.jobs.mail-cron}")
    @SchedulerLock(name = "mail-outbox")
    fun sendPending() {
        val now = clock.instant()
        val singles = notifications.findUnsent(SINGLE_ROW_KINDS, now, BATCH_SIZE).map { listOf(it) }
        val alertGroups = notifications.findDueRetries(NotificationKind.ALERT, now, BATCH_SIZE).groupBy { it.userId }.values
        DeliveryRun().run {
            singles.forEach { rows -> deliverOrPostpone(rows) }
            alertGroups.forEach { rows -> deliverOrPostpone(rows) }
        }
    }

    fun deliverQueued(id: Long) {
        val row = notifications.findPending(id) ?: return
        DeliveryRun().deliverOrPostpone(listOf(row))
    }

    fun sendDailyWarnings(): Int {
        val userIds = notifications.findUsersWithFirstAttemptPending(NotificationKind.ALERT)
        val run = DeliveryRun()
        userIds.forEach { userId ->
            val rows = notifications.findFirstAttemptPending(userId, NotificationKind.ALERT)
            if (rows.isNotEmpty()) run.deliverOrPostpone(rows)
        }
        if (userIds.isNotEmpty()) log.info("Sent daily warning mails to {} users", userIds.size)
        return userIds.size
    }

    private inner class DeliveryRun {
        private var serverUnavailable = false

        fun deliverOrPostpone(rows: List<OutboxRow>) {
            if (serverUnavailable) {
                recordFailure(rows, MailFailure.SERVER_UNAVAILABLE)
                return
            }
            if (deliver(rows) == MailFailure.SERVER_UNAVAILABLE) serverUnavailable = true
        }
    }

    private fun deliver(rows: List<OutboxRow>): MailFailure? {
        val ids = rows.map { it.id }
        return try {
            send(rows)
            notifications.markSent(ids, clock.instant())
            null
        } catch (ex: NotFoundException) {
            rows.forEach { log.warn("Giving up on notification {} ({}): no recipient", it.id, it.kind) }
            notifications.markFailed(ids, clock.instant())
            null
        } catch (ex: Exception) {
            val failure = (ex as? MailDeliveryException)?.failure ?: MailFailure.TRANSIENT
            log.warn("Delivery of notifications {} failed ({}): {}", ids, failure, ex.javaClass.simpleName)
            recordFailure(rows, failure)
            failure
        }
    }

    private fun send(rows: List<OutboxRow>) {
        val first = rows.first()
        when (first.kind) {
            NotificationKind.ALERT -> sendWarning(userService.findNotificationRecipient(first.userId), rows)
            NotificationKind.HOOK_UPDATE -> sendHookUpdate(userService.findNotificationRecipient(first.userId), first)
            NotificationKind.EMAIL_VERIFICATION -> emailVerification.sendVerification(accountMailPayload(first).userEmailId)
            NotificationKind.PASSWORD_RESET -> passwordReset.sendResetMail(accountMailPayload(first).userEmailId)
            else -> error("Unknown notification kind ${first.kind}")
        }
    }

    private fun recordFailure(rows: List<OutboxRow>, failure: MailFailure) {
        val ids = rows.map { it.id }
        val attempts = notifications.recordFailedAttempt(ids)
        val now = clock.instant()
        val (givenUp, retried) = rows.partition { failure == MailFailure.PERMANENT || retriesExhausted(it, now) }
        givenUp.forEach { log.warn("Giving up on notification {} ({}) after {} failed attempts ({})", it.id, it.kind, it.attempts + 1, failure) }
        notifications.markFailed(givenUp.map { it.id }, now)
        notifications.scheduleRetry(retried.map { it.id }, now.plus(retryDelay(attempts)))
    }

    private fun retriesExhausted(row: OutboxRow, now: Instant): Boolean =
        row.attempts + 1 >= MAX_ATTEMPTS && !row.createdAt.plus(RETRY_PERIOD).isAfter(now)

    private fun accountMailPayload(row: OutboxRow): AccountMailPayload =
        jsonMapper.readValue(row.payload, AccountMailPayload::class.java)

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

    companion object {
        const val MAX_ATTEMPTS = 5
        val RETRY_PERIOD: Duration = Duration.ofDays(2)
        private val SINGLE_ROW_KINDS = listOf(NotificationKind.HOOK_UPDATE) + NotificationKind.ACCOUNT_MAILS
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
