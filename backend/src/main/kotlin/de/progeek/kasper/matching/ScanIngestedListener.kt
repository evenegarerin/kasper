package de.progeek.kasper.matching

import de.progeek.kasper.ingest.ScanIngestedEvent
import org.slf4j.LoggerFactory
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation

@Component
class ScanIngestedListener(
    private val matching: MatchingService,
    private val eol: EolService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    fun onScanIngested(event: ScanIngestedEvent) {
        val ids = event.newTechnologyIds
        if (ids.isEmpty()) return
        runStep("OSV matching", event) { matching.matchTechnologies(ids) }
        runStep("EOL check", event) { eol.checkTechnologies(ids) }
    }

    private fun runStep(step: String, event: ScanIngestedEvent, block: () -> Unit) {
        try {
            block()
        } catch (ex: Exception) {
            log.error("Post-ingest {} failed for scan {} (branch {})", step, event.scanId, event.branchId, ex)
        }
    }
}
