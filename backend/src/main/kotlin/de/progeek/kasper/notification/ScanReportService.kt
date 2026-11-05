package de.progeek.kasper.notification

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/**
 * Decides, after a scan was ingested and its new technologies were matched, whether the user gets a scan report
 * (immediately or via the daily digest), based on the effective notification mode of the repository.
 */
@Service
class ScanReportService(
    private val findings: FindingsRepository,
    private val settings: NotificationSettingsService,
    private val outbox: NotificationOutbox,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional
    fun reportScan(scanId: Long, branchId: Long) {
        val branch = findings.findBranch(branchId)
        if (branch == null) {
            log.info("Branch {} of scan {} no longer exists; no scan report", branchId, scanId)
            return
        }
        val mode = settings.effectiveMode(branch.userId, branch.repositoryId)
        if (mode == NotificationMode.OFF) return

        val current = findings.findBranchFindings(branchId)
        val fingerprint = FindingsFingerprint.of(current)
        val previous = findings.findReportFingerprint(branchId) ?: FindingsFingerprint.EMPTY
        val changed = fingerprint != previous
        val report by lazy {
            ScanReportPayload(
                scanId = scanId,
                repositoryId = branch.repositoryId,
                repoName = branch.repoName,
                branchId = branchId,
                branchName = branch.branchName,
                commit = findings.findScanCommit(scanId),
                technologyCount = findings.countBranchTechnologies(branchId),
                findings = current,
            )
        }

        when (mode) {
            NotificationMode.EVERY_SCAN -> outbox.enqueue(branch.userId, NotificationKind.SCAN_REPORT, report)
            NotificationMode.FINDINGS_ONLY ->
                if (changed && current.isNotEmpty()) outbox.enqueue(branch.userId, NotificationKind.SCAN_REPORT, report)
            NotificationMode.DAILY_DIGEST ->
                if (changed) outbox.enqueue(branch.userId, NotificationKind.DIGEST_ITEM, DigestItemPayload(scanReport = report))
            NotificationMode.OFF -> Unit
        }
        if (changed) findings.saveReportFingerprint(branchId, fingerprint, clock.instant())
    }
}
