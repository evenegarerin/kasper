package de.progeek.kasper.ingest

import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

/** Stores a validated scan as the technology graph of one repository branch. */
@Service
class ScanIngestService(
    private val ingest: IngestRepository,
    private val events: ApplicationEventPublisher,
    private val clock: Clock,
) {

    /**
     * Upserts repository, branch and the global technology rows, replaces the branch's technologies and edges,
     * records the scan and publishes [ScanIngestedEvent] inside the transaction (listeners run after commit).
     * Returns the scan id.
     */
    @Transactional
    fun ingest(userId: Long, payload: ScanPayload): Long {
        val now = clock.instant()
        val repo = payload.repository
        val repositoryId = ingest.upsertRepository(
            userId = userId,
            normalizedRemoteUrl = RemoteUrlNormalizer.normalize(repo.remoteUrl),
            remoteUrl = RemoteUrlNormalizer.redactCredentials(repo.remoteUrl),
            now = now,
        )
        val branchId = ingest.upsertBranch(repositoryId, repo.branch)

        val keyByNodeId = payload.technologies.associate { node ->
            node.id to TechnologyKey(node.kind, node.ecosystem, node.name, node.version.orEmpty())
        }
        val purls = HashMap<TechnologyKey, String?>()
        payload.technologies.forEach { node ->
            val key = keyByNodeId.getValue(node.id)
            if (purls[key] == null) purls[key] = node.purl
        }
        val technologies = ingest.upsertTechnologies(keyByNodeId.values.toList(), purls, now)
        val technologyIdOf = { nodeId: String -> technologies.idsByKey.getValue(keyByNodeId.getValue(nodeId)) }

        // Several nodes can map to the same technology (e.g. one package found in two lock files).
        val directByTechnologyId = HashMap<Long, Boolean>()
        payload.technologies.forEach { node ->
            directByTechnologyId.merge(technologyIdOf(node.id), node.direct ?: false, Boolean::or)
        }
        ingest.replaceBranchTechnologies(branchId, directByTechnologyId)

        val edges = LinkedHashSet<Pair<Long, Long>>()
        payload.technologies.forEach { node ->
            val parent = technologyIdOf(node.id)
            node.dependsOn.orEmpty().forEach { childNodeId ->
                val child = technologyIdOf(childNodeId)
                if (child != parent) edges.add(parent to child)
            }
        }
        ingest.replaceBranchEdges(branchId, edges)

        val scanId = ingest.insertScan(branchId, repo.commit, payload.schemaVersion, payload.scanner.version, now)
        ingest.markBranchScanned(branchId, repo.commit, now)

        events.publishEvent(
            ScanIngestedEvent(
                scanId = scanId,
                branchId = branchId,
                userId = userId,
                newTechnologyIds = technologies.createdIds.sorted(),
            ),
        )
        return scanId
    }
}
