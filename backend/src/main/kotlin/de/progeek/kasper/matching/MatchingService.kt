package de.progeek.kasper.matching

import de.progeek.kasper.notification.NewAdvisoryMatch
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Clock

/**
 * Matches stored technologies against OSV.dev. Deliberately not transactional: it makes remote calls, and every
 * write is a single idempotent statement (advisory upsert, `technology_advisory ... ON CONFLICT DO NOTHING`), so
 * concurrent runs (ingest listener and jobs) detect each new pair exactly once.
 */
@Service
class MatchingService(
    private val osv: OsvClient,
    private val repository: MatchingRepository,
    private val jsonMapper: JsonMapper,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * Queries OSV for the technologies with an OSV ecosystem and a known version, stores unknown or updated
     * advisories, links them and sets `last_checked_at`. Returns the newly linked pairs.
     */
    fun matchTechnologies(ids: Collection<Long>): List<NewAdvisoryMatch> {
        val technologies = repository.findTechnologies(ids.toSet())
            .filter { it.ecosystem in OsvEcosystems.ALL && it.version.isNotEmpty() }
        if (technologies.isEmpty()) return emptyList()

        val results = osv.queryBatch(technologies.map { OsvQuery(it.ecosystem, OsvEcosystems.queryName(it.ecosystem, it.name), it.version) })
        val refsByTechnology = technologies.zip(results)
        val stored = repository.findAdvisoryModifiedAt(results.flatten().map { it.id }.toSet())

        // Fetch details only for advisories that are unknown or modified since they were stored.
        val available = stored.keys.toMutableSet()
        refsByTechnology
            .flatMap { (technology, refs) -> refs.map { technology to it } }
            .distinctBy { (_, ref) -> ref.id }
            .filter { (_, ref) -> needsFetch(ref, stored[ref.id]) }
            .forEach { (technology, ref) ->
                val vuln = osv.fetchVulnerability(ref.id)
                if (vuln == null) {
                    log.warn("OSV returned no details for {}", ref.id)
                } else {
                    storeAdvisory(vuln, technology.ecosystem, technology.name)
                    available += ref.id
                }
            }

        val now = clock.instant()
        val newMatches = refsByTechnology.flatMap { (technology, refs) ->
            refs.map { it.id }.distinct()
                .filter { it in available && repository.linkAdvisory(technology.id, it, now) }
                .map { NewAdvisoryMatch(technology.id, it) }
        }
        repository.markChecked(technologies.map { it.id }, now)
        if (newMatches.isNotEmpty()) log.info("Linked {} new advisory matches for {} technologies", newMatches.size, technologies.size)
        return newMatches
    }

    /** Stores an OSV vulnerability record as advisory, attributed to [packageName] in [ecosystem] where possible. */
    fun storeAdvisory(vuln: JsonNode, ecosystem: String, packageName: String?) {
        repository.upsertAdvisory(
            OsvAdvisories.toRecord(vuln, jsonMapper.writeValueAsString(vuln), ecosystem, packageName, clock.instant()),
        )
    }

    private fun needsFetch(ref: OsvVulnRef, storedModified: java.time.Instant?): Boolean =
        storedModified == null || (ref.modified != null && ref.modified > storedModified)
}
