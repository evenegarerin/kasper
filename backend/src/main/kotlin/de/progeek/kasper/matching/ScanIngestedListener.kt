package de.progeek.kasper.matching

import de.progeek.kasper.ingest.ScanIngestedEvent
import de.progeek.kasper.notification.ScanReportService
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/**
 * After an ingest transaction commits: matches the globally new technologies against OSV and endoflife.date,
 * then hands the branch to [ScanReportService], which decides about a scan report. Existing technologies were
 * matched when they were first stored and are kept current by the jobs.
 *
 * Runs asynchronously; failures are logged (never with emails or tokens) and don't propagate.
 */
@Component
class ScanIngestedListener(
    private val matching: MatchingService,
    private val eol: EolService,
    private val scanReports: ScanReportService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun onScanIngested(event: ScanIngestedEvent) {
        val ids = event.newTechnologyIds
        if (ids.isNotEmpty()) {
            runStep("OSV matching", event) { matching.matchTechnologies(ids) }
            runStep("EOL check", event) { eol.checkTechnologies(ids) }
        }
        runStep("scan report", event) { scanReports.reportScan(event.scanId, event.branchId) }
    }

    private fun runStep(step: String, event: ScanIngestedEvent, block: () -> Unit) {
        try {
            block()
        } catch (ex: Exception) {
            // Matching and reporting never handle emails or tokens, so the exception is safe to log.
            log.error("Post-ingest {} failed for scan {} (branch {})", step, event.scanId, event.branchId, ex)
        }
    }
}
