package de.progeek.kasper.matching

import de.progeek.kasper.notification.AlertService
import de.progeek.kasper.notification.NewAdvisoryMatch
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant

@Component
class OsvJobs(
    private val osv: OsvClient,
    private val matching: MatchingService,
    private val repository: MatchingRepository,
    private val alerts: AlertService,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun processFeeds() {
        repository.findOsvEcosystemsInUse().forEach { ecosystem ->
            try {
                processFeed(ecosystem)
            } catch (ex: Exception) {
                log.warn("OSV feed processing for {} failed; cursor not advanced", ecosystem, ex)
            }
        }
    }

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
        val failedIds = mutableSetOf<String>()
        for ((index, id) in ids.withIndex()) {
            try {
                val vuln = osv.fetchVulnerability(id) ?: continue
                val names = OsvAdvisories.affectedPackageNames(vuln, ecosystem)
                matching.storeAdvisory(vuln, ecosystem, names.firstOrNull())
                affectedNames += names
            } catch (ex: FeedUnavailableException) {
                failedIds += ids.subList(index, ids.size)
                log.warn("Skipping the remaining {} OSV ids for {} until the next run: {}", ids.size - index, ecosystem, ex.message)
                break
            } catch (ex: Exception) {
                failedIds += id
                log.warn("Skipping OSV id {} for {} until the next run", id, ecosystem, ex)
            }
        }
        val technologyIds = affectedNames.chunked(NAME_CHUNK).flatMap { repository.findMatchableIds(ecosystem, it) }
        val newMatches = technologyIds.chunked(MATCH_CHUNK).flatMap { matchNewSinceUpload(it) }
        alerts.alertNewAdvisories(newMatches)

        cursorBefore(changes.entries, failedIds)?.let { repository.saveCursor(cursorName, it.toString(), clock.instant()) }
        log.info(
            "Processed {} changed OSV ids for {} ({} skipped, {} technologies, {} new matches)",
            ids.size, ecosystem, failedIds.size, technologyIds.size, newMatches.size,
        )
    }

    private fun cursorBefore(entries: List<OsvFeedEntry>, failedIds: Set<String>): Instant? {
        val earliestFailure = entries.filter { it.id in failedIds }.minOfOrNull { it.modified }
            ?: return entries.maxOf { it.modified }
        return entries.filter { it.modified < earliestFailure }.maxOfOrNull { it.modified }
    }

    fun recheckStale() {
        recheckStaleTechnologies(RECHECK_LIMIT)
    }

    fun recheckStaleTechnologies(limit: Int): List<NewAdvisoryMatch> {
        val before: Instant = clock.instant().minus(RECHECK_AFTER)
        val ids = repository.findStaleMatchableIds(before, limit)
        if (ids.isEmpty()) return emptyList()
        val newMatches = mutableListOf<NewAdvisoryMatch>()
        var skipped = 0
        for ((index, chunk) in ids.chunked(MATCH_CHUNK).withIndex()) {
            try {
                newMatches += matchNewSinceUpload(chunk)
            } catch (ex: FeedUnavailableException) {
                skipped += ids.size - index * MATCH_CHUNK
                log.warn("Skipping the recheck of {} technologies until the next run: {}", skipped, ex.message)
                break
            } catch (ex: Exception) {
                skipped += chunk.size
                log.warn("Skipping the recheck of {} technologies until the next run", chunk.size, ex)
            }
        }
        alerts.alertNewAdvisories(newMatches)
        log.info("Rechecked {} technologies against OSV ({} skipped, {} new matches)", ids.size, skipped, newMatches.size)
        return newMatches
    }

    private fun matchNewSinceUpload(technologyIds: List<Long>): List<NewAdvisoryMatch> {
        val checkedBefore = repository.findCheckedIds(technologyIds)
        return matching.matchTechnologies(technologyIds).filter { it.technologyId in checkedBefore }
    }

    companion object {
        val RECHECK_AFTER: Duration = Duration.ofDays(7)
        const val RECHECK_LIMIT = 5000
        private const val MATCH_CHUNK = OsvClient.MAX_BATCH
        private const val NAME_CHUNK = 1000
    }
}
