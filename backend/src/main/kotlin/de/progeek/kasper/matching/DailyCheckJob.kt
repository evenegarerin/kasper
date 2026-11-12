package de.progeek.kasper.matching

import de.progeek.kasper.notification.OutboxMailer
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
class DailyCheckJob(
    private val osvJobs: OsvJobs,
    private val eol: EolService,
    private val mailer: OutboxMailer,
    private val feedCircuits: FeedCircuits,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(cron = "\${kasper.jobs.daily-cron}")
    @SchedulerLock(name = "daily-check", lockAtMostFor = "PT6H")
    fun run() {
        feedCircuits.closeAll()
        runStep("OSV feed") { osvJobs.processFeeds() }
        runStep("OSV recheck") { osvJobs.recheckStale() }
        runStep("EOL refresh") { eol.refreshAll() }
        runStep("warning mails") { mailer.sendDailyWarnings() }
    }

    private fun runStep(step: String, block: () -> Unit) {
        try {
            block()
        } catch (ex: Exception) {
            log.error("Daily check step {} failed", step, ex)
        }
    }
}
