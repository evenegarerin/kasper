package de.progeek.kasper.repo

import java.time.Instant
import java.time.LocalDate

data class Findings(val vulnerable: Int, val eol: Int)

data class RepoSummary(
    val id: Long,
    val remoteUrl: String,
    val displayName: String,
    val defaultBranch: String?,
    val branchCount: Int,
    val lastScanAt: Instant?,
    val findings: Findings,
)

data class RepoDetail(
    val id: Long,
    val remoteUrl: String,
    val displayName: String,
    val defaultBranch: String?,
    val branches: List<BranchSummary>,
)

data class BranchSummary(
    val id: Long,
    val name: String,
    val lastCommit: String?,
    val lastScanAt: Instant?,
    val findings: Findings,
)

data class TechnologyGraph(val nodes: List<TechnologyNodeView>, val edges: List<EdgeView>)

data class TechnologyNodeView(
    val id: Long,
    val kind: String,
    val ecosystem: String,
    val name: String,
    val version: String?,
    val purl: String?,
    val direct: Boolean,
    val advisories: List<AdvisoryView>,
    val eol: EolView?,
)

data class AdvisoryView(
    val id: String,
    val source: String,
    val summary: String,
    val severity: String?,
    val url: String,
)

data class EolView(val isEol: Boolean, val eolDate: LocalDate?, val product: String, val cycle: String)

data class EdgeView(val parent: Long, val child: Long)

data class RepoExport(
    val id: Long,
    val remoteUrl: String,
    val createdAt: Instant,
    val branches: List<BranchExport>,
)

data class BranchExport(
    val id: Long,
    val name: String,
    val lastCommit: String?,
    val lastScanAt: Instant?,
    val technologies: List<TechnologyExport>,
    val edges: List<EdgeView>,
)

data class TechnologyExport(
    val id: Long,
    val kind: String,
    val ecosystem: String,
    val name: String,
    val version: String?,
    val purl: String?,
    val direct: Boolean,
)

data class ScanExport(
    val repositoryId: Long,
    val branch: String,
    val commit: String,
    val receivedAt: Instant,
    val scannerVersion: String,
)
