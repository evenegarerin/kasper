package de.progeek.kasper.repo

import java.time.Instant
import java.time.LocalDate

/** Counts of a branch's technologies with at least one advisory (`vulnerable`) or past end of life (`eol`). */
data class Findings(val vulnerable: Int, val eol: Int)

data class RepoSummary(
    val id: Long,
    val remoteUrl: String,
    val displayName: String,
    /** Name of the default branch, null if the repository has no branches. */
    val defaultBranch: String?,
    val branchCount: Int,
    val lastScanAt: Instant?,
    /** Findings of the default branch. */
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
