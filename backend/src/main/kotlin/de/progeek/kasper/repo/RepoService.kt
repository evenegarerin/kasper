package de.progeek.kasper.repo

import de.progeek.kasper.ingest.RemoteUrlNormalizer
import de.progeek.kasper.web.NotFoundException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class RepoService(private val repos: RepoRepository, private val bomWriter: BranchBomWriter) {

    @Transactional(readOnly = true)
    fun list(userId: Long): List<RepoSummary> = repos.findSummaries(userId)

    @Transactional(readOnly = true)
    fun detail(userId: Long, repositoryId: Long): RepoDetail {
        val repo = repos.findRepo(userId, repositoryId) ?: throw NotFoundException("Repository not found")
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
    fun components(userId: Long, repositoryId: Long, branchId: Long): ComponentGraph {
        if (!repos.branchBelongsTo(userId, repositoryId, branchId)) throw NotFoundException("Branch not found")
        val advisories = repos.findAdvisories(branchId)
        val components = repos.findComponents(branchId).map { component ->
            component.copy(advisories = advisories[component.id].orEmpty())
        }
        return ComponentGraph(components = components, dependencies = repos.findDependencies(branchId))
    }

    @Transactional(readOnly = true)
    fun export(userId: Long): List<RepoExport> {
        val branches = repos.findBranchesForExport(userId)
        val components = repos.findComponentsForExport(userId)
        val dependencies = repos.findDependenciesForExport(userId)
        return repos.findReposForExport(userId).map { (id, remoteUrl, createdAt) ->
            RepoExport(
                id = id,
                remoteUrl = remoteUrl,
                createdAt = createdAt,
                branches = branches[id].orEmpty().map { branch ->
                    BranchExport(
                        id = branch.id,
                        name = branch.name,
                        lastCommit = branch.lastCommit,
                        lastScanAt = branch.lastScanAt,
                        bom = bomWriter.write(
                            remoteUrl,
                            branch,
                            components[branch.id].orEmpty(),
                            dependencies[branch.id].orEmpty(),
                        ),
                    )
                },
            )
        }
    }

    @Transactional(readOnly = true)
    fun exportScans(userId: Long): List<ScanExport> = repos.findScansForExport(userId)

    @Transactional
    fun deleteRepo(userId: Long, repositoryId: Long) {
        if (repos.deleteRepo(userId, repositoryId) == 0) throw NotFoundException("Repository not found")
    }

    @Transactional
    fun deleteBranch(userId: Long, repositoryId: Long, branchId: Long) {
        if (repos.deleteBranch(userId, repositoryId, branchId) == 0) throw NotFoundException("Branch not found")
    }
}
