package de.progeek.kasper.repo

import tools.jackson.databind.JsonNode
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

data class ComponentGraph(val components: List<ComponentView>, val dependencies: List<DependencyView>)

data class ComponentView(
    val id: Long,
    val type: String,
    val group: String?,
    val name: String,
    val fullName: String,
    val version: String?,
    val purl: String?,
    val ecosystem: String,
    val direct: Boolean,
    val location: String?,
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

data class DependencyView(val ref: Long, val dependsOn: List<Long>)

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
    val bom: JsonNode,
)

data class BranchExportRow(
    val id: Long,
    val name: String,
    val lastCommit: String?,
    val lastScanAt: Instant?,
)

data class ComponentExport(
    val id: Long,
    val type: String,
    val group: String?,
    val name: String,
    val fullName: String,
    val version: String?,
    val purl: String?,
    val ecosystem: String,
    val direct: Boolean,
    val location: String?,
)

data class ScanExport(
    val repositoryId: Long,
    val branch: String,
    val commit: String,
    val receivedAt: Instant,
    val scannerVersion: String,
)
