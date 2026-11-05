package de.progeek.kasper.matching

import de.progeek.kasper.notification.AlertService
import de.progeek.kasper.notification.NewAdvisoryMatch
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * Keeps OSV matches current after ingest:
 * - hourly: follows the OSV export's `modified_id.csv` per ecosystem and re-matches affected technologies;
 * - daily: re-matches technologies not checked for [RECHECK_AFTER] (safety net for missed feed entries).
 * Newly linked pairs are fanned out as alerts.
 */
@Component
class OsvJobs(
    private val osv: OsvClient,
    private val matching: MatchingService,
    private val repository: MatchingRepository,
    private val alerts: AlertService,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(cron = "\${kasper.jobs.osv-cron}")
    @SchedulerLock(name = "osv-feed")
    fun processFeeds() {
        repository.findOsvEcosystemsInUse().forEach { ecosystem ->
            try {
                processFeed(ecosystem)
            } catch (ex: Exception) {
                log.warn("OSV feed processing for {} failed; cursor not advanced", ecosystem, ex)
            }
        }
    }

    /**
     * Processes one ecosystem's feed. The first run only stores the newest timestamp as cursor (existing
     * technologies were matched at ingest). The cursor advances only after all changed ids were processed.
     */
    fun processFeed(ecosystem: String) {
        val cursorName = "osv:$ecosystem"
        val cursor = repository.findCursor(cursorName)?.let(::parseInstantOrNull)
        val changes = osv.modifiedSince(ecosystem, cursor)
        if (cursor == null) {
            changes.newest?.let { repository.saveCursor(cursorName, it.toString(), clock.instant()) }
            log.info("Initialized OSV feed cursor for {} without backfill", ecosystem)
            return
        }
        if (changes.entries.isEmpty()) return

        val ids = changes.entries.map { it.id }.distinct()
        val affectedNames = mutableSetOf<String>()
        ids.forEach { id ->
            val vuln = osv.fetchVulnerability(id) ?: return@forEach
            val names = OsvAdvisories.affectedPackageNames(vuln, ecosystem)
            matching.storeAdvisory(vuln, ecosystem, names.firstOrNull())
            affectedNames += names
        }
        val technologyIds = affectedNames.chunked(NAME_CHUNK).flatMap { repository.findMatchableIds(ecosystem, it) }
        val newMatches = technologyIds.chunked(MATCH_CHUNK).flatMap { matching.matchTechnologies(it) }
        alerts.alertNewAdvisories(newMatches)

        val newest = changes.entries.maxOf { it.modified }
        repository.saveCursor(cursorName, newest.toString(), clock.instant())
        log.info(
            "Processed {} changed OSV ids for {} ({} technologies, {} new matches)",
            ids.size, ecosystem, technologyIds.size, newMatches.size,
        )
    }

    @Scheduled(cron = "\${kasper.jobs.eol-cron}")
    @SchedulerLock(name = "osv-recheck")
    fun recheckStale() {
        recheckStaleTechnologies(RECHECK_LIMIT)
    }

    /** Re-matches up to [limit] technologies whose last check is missing or older than [RECHECK_AFTER]. */
    fun recheckStaleTechnologies(limit: Int): List<NewAdvisoryMatch> {
        val before: Instant = clock.instant().minus(RECHECK_AFTER)
        val ids = repository.findStaleMatchableIds(before, limit)
        if (ids.isEmpty()) return emptyList()
        val newMatches = ids.chunked(MATCH_CHUNK).flatMap { matching.matchTechnologies(it) }
        alerts.alertNewAdvisories(newMatches)
        log.info("Rechecked {} technologies against OSV ({} new matches)", ids.size, newMatches.size)
        return newMatches
    }

    companion object {
        val RECHECK_AFTER: Duration = Duration.ofDays(7)
        const val RECHECK_LIMIT = 5000
        private const val MATCH_CHUNK = OsvClient.MAX_BATCH
        private const val NAME_CHUNK = 1000
    }
}
