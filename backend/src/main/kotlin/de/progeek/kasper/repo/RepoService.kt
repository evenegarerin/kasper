package de.progeek.kasper.repo

import de.progeek.kasper.ingest.RemoteUrlNormalizer
import de.progeek.kasper.web.NotFoundException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * The dashboard's view of a user's repositories. A resource that doesn't exist or belongs to someone else
 * yields [NotFoundException] (404), so ids of other users can't be probed.
 */
@Service
class RepoService(private val repos: RepoRepository) {

    @Transactional(readOnly = true)
    fun list(userId: Long): List<RepoSummary> = repos.findSummaries(userId)

    @Transactional(readOnly = true)
    fun detail(userId: Long, repositoryId: Long): RepoDetail {
        val repo = repos.findRepo(userId, repositoryId) ?: throw NotFoundException("Repository not found")
        // Ordered with the default branch first.
        val branches = repos.findBranches(repo.id)
        return RepoDetail(
            id = repo.id,
            remoteUrl = repo.remoteUrl,
            displayName = RemoteUrlNormalizer.displayName(repo.normalizedRemoteUrl),
            defaultBranch = branches.firstOrNull()?.name,
            branches = branches.sortedWith(compareByDescending<BranchSummary> { it.lastScanAt }.thenBy { it.name }),
        )
    }

    @Transactional(readOnly = true)
    fun technologies(userId: Long, repositoryId: Long, branchId: Long): TechnologyGraph {
        if (!repos.branchBelongsTo(userId, repositoryId, branchId)) throw NotFoundException("Branch not found")
        val advisories = repos.findAdvisories(branchId)
        val nodes = repos.findTechnologies(branchId).map { node ->
            node.copy(advisories = advisories[node.id].orEmpty())
        }
        return TechnologyGraph(nodes = nodes, edges = repos.findEdges(branchId))
    }

    @Transactional
    fun deleteRepo(userId: Long, repositoryId: Long) {
        if (repos.deleteRepo(userId, repositoryId) == 0) throw NotFoundException("Repository not found")
    }

    /** Stops monitoring a branch. The repository is kept even if this was its last branch. */
    @Transactional
    fun deleteBranch(userId: Long, repositoryId: Long, branchId: Long) {
        if (repos.deleteBranch(userId, repositoryId, branchId) == 0) throw NotFoundException("Branch not found")
    }
}
