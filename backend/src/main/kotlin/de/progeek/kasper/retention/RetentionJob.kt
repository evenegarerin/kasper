package de.progeek.kasper.retention

import de.progeek.kasper.auth.PasswordResetService
import de.progeek.kasper.config.KasperProperties
import de.progeek.kasper.ingest.IngestRetentionService
import de.progeek.kasper.notification.NotificationOutbox
import de.progeek.kasper.user.UserService
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Clock

@Component
class RetentionJob(
    private val userService: UserService,
    private val passwordResets: PasswordResetService,
    private val outbox: NotificationOutbox,
    private val ingestRetention: IngestRetentionService,
    private val eventPublications: EventPublicationRepository,
    private val properties: KasperProperties,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(cron = "\${kasper.jobs.retention-cron}")
    @SchedulerLock(name = "retention", lockAtMostFor = "PT1H")
    fun run() {
        val retention = properties.retention
        val now = clock.instant()
        runStep("expired email verification tokens") { userService.deleteExpiredVerificationTokens() }
        runStep("expired password reset tokens") { passwordResets.deleteExpiredTokens() }
        runStep("unverified accounts") { userService.deleteUnverifiedUsersCreatedBefore(now.minus(retention.unverifiedAccounts)) }
        runStep("unverified extra emails") { userService.deleteUnverifiedExtraEmailsCreatedBefore(now.minus(retention.unverifiedAccounts)) }
        runStep("finished notifications") { outbox.deleteFinishedBefore(now.minus(retention.notifications)) }
        runStep("scan history") { ingestRetention.deleteScansReceivedBefore(now.minus(retention.scans)) }
        runStep("orphaned technologies") { ingestRetention.deleteOrphanedTechnologies() }
        runStep("completed event publications") { eventPublications.deleteCompletedBefore(now.minus(retention.eventPublications)) }
    }

    private fun runStep(step: String, block: () -> Int) {
        try {
            log.info("Retention: deleted {} {}", block(), step)
        } catch (ex: Exception) {
            log.error("Retention step {} failed", step, ex)
        }
    }
}
