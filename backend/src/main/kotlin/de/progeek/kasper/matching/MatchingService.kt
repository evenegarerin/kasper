package de.progeek.kasper.matching

import de.progeek.kasper.notification.NewAdvisoryMatch
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Clock

@Service
class MatchingService(
    private val osv: OsvClient,
    private val repository: MatchingRepository,
    private val jsonMapper: JsonMapper,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun matchComponents(ids: Collection<Long>): List<NewAdvisoryMatch> {
        val components = repository.findComponents(ids.toSet())
            .filter { it.ecosystem in OsvEcosystems.ALL && it.version.isNotEmpty() }
        if (components.isEmpty()) return emptyList()

        val results = osv.queryBatch(components.map { OsvQuery(it.ecosystem, OsvEcosystems.queryName(it.ecosystem, it.fullName), queriedVersion(it)) })
        val refsByComponent = components.zip(results)
        val stored = repository.findAdvisoryModifiedAt(results.flatten().map { it.id }.toSet())
        val available = stored.keys.toMutableSet()
        refsByComponent
            .flatMap { (component, refs) -> refs.map { component to it } }
            .distinctBy { (_, ref) -> ref.id }
            .filter { (_, ref) -> needsFetch(ref, stored[ref.id]) }
            .forEach { (component, ref) ->
                val vuln = osv.fetchVulnerability(ref.id)
                if (vuln == null) {
                    log.warn("OSV returned no details for {}", ref.id)
                } else {
                    storeAdvisory(vuln, component.ecosystem, component.fullName)
                    available += ref.id
                }
            }

        val locallyEvaluated = loadLocallyEvaluated(refsByComponent, available)
        val now = clock.instant()
        val newMatches = refsByComponent.flatMap { (component, refs) ->
            val returnedIds = refs.map { it.id }.distinct()
            val affectedIds = if (OsvVersionRanges.evaluatesLocally(component.ecosystem)) {
                val affected = returnedIds.filter { id ->
                    locallyEvaluated[id]?.let { OsvVersionRanges.affects(it, component.ecosystem, component.fullName, component.version) } == true
                }
                val unlinked = repository.unlinkAdvisoriesExcept(component.id, affected + returnedIds.filter { it !in available })
                if (unlinked > 0) log.info("Unlinked {} advisories that no longer affect component {}", unlinked, component.id)
                affected
            } else {
                returnedIds.filter { it in available }
            }
            affectedIds
                .filter { repository.linkAdvisory(component.id, it, now) }
                .map { NewAdvisoryMatch(component.id, it) }
        }
        repository.markChecked(components.map { it.id }, now)
        if (newMatches.isNotEmpty()) log.info("Linked {} new advisory matches for {} components", newMatches.size, components.size)
        return newMatches
    }

    fun storeAdvisory(vuln: JsonNode, ecosystem: String, packageName: String?) {
        repository.upsertAdvisory(
            OsvAdvisories.toRecord(vuln, jsonMapper.writeValueAsString(vuln), ecosystem, packageName, clock.instant()),
        )
    }

    private fun queriedVersion(component: StoredComponent): String? =
        component.version.takeUnless { OsvVersionRanges.evaluatesLocally(component.ecosystem) }

    private fun loadLocallyEvaluated(refsByComponent: List<Pair<StoredComponent, List<OsvVulnRef>>>, available: Set<String>): Map<String, JsonNode> {
        val ids = refsByComponent.filter { (component, _) -> OsvVersionRanges.evaluatesLocally(component.ecosystem) }
            .flatMap { (_, refs) -> refs.map { it.id } }
            .filter { it in available }
            .toSet()
        return repository.findAdvisoryRaw(ids).mapValues { (_, raw) -> jsonMapper.readTree(raw) }
    }

    private fun needsFetch(ref: OsvVulnRef, storedModified: java.time.Instant?): Boolean =
        storedModified == null || (ref.modified != null && ref.modified > storedModified)
}
