package de.progeek.kasper.ingest

import de.progeek.kasper.web.ApiException
import org.springframework.context.ApplicationEventPublisher
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class ScanIngestService(
    private val ingest: IngestRepository,
    private val events: ApplicationEventPublisher,
    private val clock: Clock,
) {

    @Transactional
    fun ingest(userId: Long, scan: ComponentScan): Long {
        scan.components.firstNotNullOfOrNull { ComponentIdentity.limitViolation(it.type, it.ecosystem, it.fullName, it.version) }
            ?.let { throw ApiException(HttpStatus.CONTENT_TOO_LARGE, "payload_too_large", "Payload exceeds a size limit: $it") }
        val now = clock.instant()
        val repo = scan.repository
        val repositoryId = ingest.upsertRepository(
            userId = userId,
            normalizedRemoteUrl = RemoteUrlNormalizer.normalize(repo.remoteUrl),
            remoteUrl = RemoteUrlNormalizer.redactCredentials(repo.remoteUrl),
            now = now,
        )
        val branchId = ingest.upsertBranch(repositoryId, repo.branch)

        val rowsByKey = LinkedHashMap<ComponentKey, ComponentRow>()
        val keys = scan.components.map { component ->
            val key = ComponentKey(component.ecosystem, component.fullName, component.version)
            val existing = rowsByKey[key]
            if (existing == null || existing.purl == null) {
                rowsByKey[key] = ComponentRow(
                    key = key,
                    type = existing?.type ?: component.type,
                    group = existing?.group ?: component.group,
                    name = existing?.name ?: component.name,
                    purl = existing?.purl ?: component.purl,
                )
            }
            key
        }
        val keyByRef = scan.components.zip(keys).mapNotNull { (component, key) -> component.ref?.let { it to key } }.toMap()
        val components = ingest.upsertComponents(rowsByKey.values.toList(), now)
        val componentIdOf = { key: ComponentKey -> components.idsByKey.getValue(key) }

        val usageByComponentId = LinkedHashMap<Long, BranchComponentUsage>()
        scan.components.zip(keys).forEach { (component, key) ->
            val usage = BranchComponentUsage(component.direct, component.location)
            usageByComponentId.merge(componentIdOf(key), usage) { first, second ->
                BranchComponentUsage(first.direct || second.direct, first.location ?: second.location)
            }
        }
        ingest.replaceBranchComponents(branchId, usageByComponentId)

        val dependencies = LinkedHashSet<Pair<Long, Long>>()
        scan.dependencies.forEach { dependency ->
            val parent = componentIdOf(keyByRef.getValue(dependency.ref))
            dependency.dependsOn.forEach { childRef ->
                val child = componentIdOf(keyByRef.getValue(childRef))
                if (child != parent) dependencies.add(parent to child)
            }
        }
        ingest.replaceBranchDependencies(branchId, dependencies)

        val scanId = ingest.insertScan(branchId, repo.commit, scan.specVersion, scan.scannerVersion, now)
        ingest.markBranchScanned(branchId, repo.commit, now)

        events.publishEvent(
            ScanIngestedEvent(
                scanId = scanId,
                branchId = branchId,
                userId = userId,
                newComponentIds = components.createdIds.sorted(),
            ),
        )
        return scanId
    }
}
