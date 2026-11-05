package de.progeek.kasper.notification

import de.progeek.kasper.config.KasperProperties
import de.progeek.kasper.mail.MailCategory
import de.progeek.kasper.mail.MailService
import de.progeek.kasper.user.UserService
import de.progeek.kasper.web.NotFoundException
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import java.time.Clock

/** Mail model: alert items of one repository branch. */
data class AlertGroup(val repoName: String, val branchName: String, val link: String, val items: List<AlertItem>)

/** Mail model: a scan report with its dashboard link. */
data class ReportView(val report: ScanReportPayload, val link: String)

/**
 * Sends the `notification` outbox. Each mail is sent outside any transaction; rows are marked sent afterwards.
 * Failed deliveries increment `attempts` and are retried on the next run, up to [MAX_ATTEMPTS].
 * Recipient addresses are never logged.
 */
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

    /** Sends unsent scan reports, alerts (grouped into one mail per user) and hook-update notices. */
    @Scheduled(cron = "\${kasper.jobs.mail-cron}")
    @SchedulerLock(name = "mail-outbox")
    fun sendPending() {
        val rows = notifications.findUnsent(
            listOf(NotificationKind.SCAN_REPORT, NotificationKind.ALERT, NotificationKind.HOOK_UPDATE),
            BATCH_SIZE,
        )
        rows.filter { it.kind == NotificationKind.SCAN_REPORT }.forEach { row ->
            deliver(row.userId, listOf(row)) { email -> sendScanReport(email, row) }
        }
        rows.filter { it.kind == NotificationKind.ALERT }.groupBy { it.userId }.forEach { (userId, userRows) ->
            deliver(userId, userRows) { email -> sendAlerts(email, userRows) }
        }
        rows.filter { it.kind == NotificationKind.HOOK_UPDATE }.forEach { row ->
            deliver(row.userId, listOf(row)) { email -> sendHookUpdate(email, row) }
        }
    }

    /** Sends one digest mail per user with all unsent digest items. */
    @Scheduled(cron = "\${kasper.jobs.digest-cron}")
    @SchedulerLock(name = "mail-digest")
    fun sendDigests() {
        notifications.findUnsent(listOf(NotificationKind.DIGEST_ITEM), DIGEST_BATCH_SIZE)
            .groupBy { it.userId }
            .forEach { (userId, userRows) -> deliver(userId, userRows) { email -> sendDigest(email, userRows) } }
    }

    private fun sendScanReport(email: String, row: OutboxRow) {
        val report = jsonMapper.readValue(row.payload, ScanReportPayload::class.java)
        val count = report.findings.size
        val subject = "Kasper scan report: ${report.repoName} (${report.branchName}) - " +
            if (count == 0) "no findings" else "$count affected ${if (count == 1) "technology" else "technologies"}"
        mailService.send(
            email,
            subject,
            "scan-report",
            mapOf("report" to report, "link" to repoLink(report.repositoryId, report.branchId)),
            MailCategory.NOTIFICATION,
        )
    }

    private fun sendAlerts(email: String, rows: List<OutboxRow>) {
        val items = rows.flatMap { jsonMapper.readValue(it.payload, AlertPayload::class.java).items }
        val subject = "Kasper alert: ${items.size} new ${if (items.size == 1) "finding" else "findings"} in your repositories"
        mailService.send(
            email,
            subject,
            "vulnerability-alert",
            mapOf("groups" to groupAlerts(items), "count" to items.size),
            MailCategory.NOTIFICATION,
        )
    }

    private fun sendDigest(email: String, rows: List<OutboxRow>) {
        val payloads = rows.map { jsonMapper.readValue(it.payload, DigestItemPayload::class.java) }
        val reports = payloads.mapNotNull { it.scanReport }
            .map { ReportView(it, repoLink(it.repositoryId, it.branchId)) }
        val alerts = groupAlerts(payloads.flatMap { it.alerts })
        mailService.send(
            email,
            "Kasper daily digest",
            "daily-digest",
            mapOf("reports" to reports, "alertGroups" to alerts),
            MailCategory.NOTIFICATION,
        )
    }

    private fun sendHookUpdate(email: String, row: OutboxRow) {
        val payload = jsonMapper.readValue(row.payload, HookUpdatePayload::class.java)
        mailService.send(
            email,
            "Kasper: pre-push hook v${payload.version} is available",
            "hook-update",
            mapOf("version" to payload.version),
            MailCategory.NOTIFICATION,
        )
    }

    private fun groupAlerts(items: List<AlertItem>): List<AlertGroup> =
        items.groupBy { Triple(it.repositoryId, it.branchId, it.repoName to it.branchName) }
            .map { (key, groupItems) ->
                AlertGroup(key.third.first, key.third.second, repoLink(key.first, key.second), groupItems)
            }

    private fun repoLink(repositoryId: Long, branchId: Long) = properties.link("/app/repos/$repositoryId?branch=$branchId")

    private fun deliver(userId: Long, rows: List<OutboxRow>, send: (String) -> Unit) {
        val ids = rows.map { it.id }
        try {
            send(userService.findPrimaryEmail(userId))
            notifications.markSent(ids, clock.instant())
        } catch (ex: NotFoundException) {
            log.warn("Dropping notifications {}: user {} has no primary email", ids, userId)
            notifications.markSent(ids, clock.instant())
        } catch (ex: Exception) {
            // MailDeliveryException or an unreadable payload. Never log the exception message (may contain addresses).
            val attempts = notifications.recordFailedAttempt(ids)
            if (attempts >= MAX_ATTEMPTS) {
                log.error("Giving up on notifications {} for user {} after {} failed attempts ({})", ids, userId, attempts, ex.javaClass.simpleName)
                notifications.markSent(ids, clock.instant())
            } else {
                log.warn("Delivery of notifications {} for user {} failed (attempt {}): {}", ids, userId, attempts, ex.javaClass.simpleName)
            }
        }
    }

    companion object {
        const val MAX_ATTEMPTS = 5
        private const val BATCH_SIZE = 500
        private const val DIGEST_BATCH_SIZE = 5000
    }
}
