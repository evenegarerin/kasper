package de.progeek.kasper.repo

import de.progeek.kasper.common.getInstant
import de.progeek.kasper.common.getInstantOrNull
import de.progeek.kasper.ingest.RemoteUrlNormalizer
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate

data class RepoRecord(val id: Long, val remoteUrl: String, val normalizedRemoteUrl: String)

@Repository
class RepoRepository(private val jdbc: JdbcClient) {

    fun findSummaries(userId: Long): List<RepoSummary> =
        jdbc.sql(
            """
            WITH user_branch AS (
                SELECT b.id, b.repository_id, b.name, b.last_scan_at,
                       row_number() OVER (PARTITION BY b.repository_id ORDER BY $DEFAULT_BRANCH_ORDER) AS rank,
                       count(*) OVER (PARTITION BY b.repository_id) AS branch_count,
                       max(b.last_scan_at) OVER (PARTITION BY b.repository_id) AS repo_last_scan_at
                FROM branch b
                JOIN repository r ON r.id = b.repository_id
                WHERE r.user_id = :userId
            )
            SELECT r.id, r.remote_url, r.normalized_remote_url,
                   d.name AS default_branch,
                   coalesce(d.branch_count, 0) AS branch_count,
                   d.repo_last_scan_at AS last_scan_at,
                   coalesce(f.vulnerable, 0) AS vulnerable,
                   coalesce(f.eol, 0) AS eol
            FROM repository r
            LEFT JOIN user_branch d ON d.repository_id = r.id AND d.rank = 1
            LEFT JOIN LATERAL (${findingsOfBranch("d.id")}) f ON true
            WHERE r.user_id = :userId
            ORDER BY d.repo_last_scan_at DESC NULLS LAST, r.id DESC
            """,
        )
            .param("userId", userId)
            .query { rs, _ ->
                val normalized = rs.getString("normalized_remote_url")
                RepoSummary(
                    id = rs.getLong("id"),
                    remoteUrl = rs.getString("remote_url"),
                    displayName = RemoteUrlNormalizer.displayName(normalized),
                    defaultBranch = rs.getString("default_branch"),
                    branchCount = rs.getInt("branch_count"),
                    lastScanAt = rs.getInstantOrNull("last_scan_at"),
                    findings = findings(rs),
                )
            }
            .list()

    fun findRepo(userId: Long, repositoryId: Long): RepoRecord? =
        jdbc.sql("SELECT id, remote_url, normalized_remote_url FROM repository WHERE id = :id AND user_id = :userId")
            .param("id", repositoryId)
            .param("userId", userId)
            .query { rs, _ -> RepoRecord(rs.getLong("id"), rs.getString("remote_url"), rs.getString("normalized_remote_url")) }
            .optional()
            .orElse(null)

    fun findBranches(repositoryId: Long): List<BranchSummary> =
        jdbc.sql(
            """
            SELECT b.id, b.name, b.last_commit, b.last_scan_at, f.vulnerable, f.eol
            FROM branch b
            CROSS JOIN LATERAL (${findingsOfBranch("b.id")}) f
            WHERE b.repository_id = :repositoryId
            ORDER BY $DEFAULT_BRANCH_ORDER
            """,
        )
            .param("repositoryId", repositoryId)
            .query { rs, _ ->
                BranchSummary(
                    id = rs.getLong("id"),
                    name = rs.getString("name"),
                    lastCommit = rs.getString("last_commit"),
                    lastScanAt = rs.getInstantOrNull("last_scan_at"),
                    findings = findings(rs),
                )
            }
            .list()

    fun branchBelongsTo(userId: Long, repositoryId: Long, branchId: Long): Boolean =
        jdbc.sql(
            """
            SELECT EXISTS (
                SELECT 1 FROM branch b JOIN repository r ON r.id = b.repository_id
                WHERE b.id = :branchId AND r.id = :repositoryId AND r.user_id = :userId
            )
            """,
        )
            .param("branchId", branchId)
            .param("repositoryId", repositoryId)
            .param("userId", userId)
            .query(Boolean::class.javaObjectType)
            .single()

    fun deleteRepo(userId: Long, repositoryId: Long): Int =
        jdbc.sql("DELETE FROM repository WHERE id = :id AND user_id = :userId")
            .param("id", repositoryId)
            .param("userId", userId)
            .update()

    fun deleteBranch(userId: Long, repositoryId: Long, branchId: Long): Int =
        jdbc.sql(
            """
            DELETE FROM branch b USING repository r
            WHERE b.id = :branchId AND b.repository_id = r.id AND r.id = :repositoryId AND r.user_id = :userId
            """,
        )
            .param("branchId", branchId)
            .param("repositoryId", repositoryId)
            .param("userId", userId)
            .update()

    fun findTechnologies(branchId: Long): List<TechnologyNodeView> =
        jdbc.sql(
            """
            SELECT t.id, t.kind, t.ecosystem, t.name, t.version, t.purl, bt.direct,
                   e.technology_id AS eol_technology_id, e.is_eol, e.eol_date, e.product, e.cycle
            FROM branch_technology bt
            JOIN technology t ON t.id = bt.technology_id
            LEFT JOIN technology_eol e ON e.technology_id = t.id
            WHERE bt.branch_id = :branchId
            ORDER BY t.kind, t.ecosystem, t.name, t.version, t.id
            """,
        )
            .param("branchId", branchId)
            .query { rs, _ ->
                val hasEol = rs.getObject("eol_technology_id") != null
                TechnologyNodeView(
                    id = rs.getLong("id"),
                    kind = rs.getString("kind"),
                    ecosystem = rs.getString("ecosystem"),
                    name = rs.getString("name"),
                    version = rs.getString("version").ifEmpty { null },
                    purl = rs.getString("purl"),
                    direct = rs.getBoolean("direct"),
                    advisories = emptyList(),
                    eol = if (hasEol) {
                        EolView(
                            isEol = rs.getBoolean("is_eol"),
                            eolDate = rs.getObject("eol_date", LocalDate::class.java),
                            product = rs.getString("product"),
                            cycle = rs.getString("cycle"),
                        )
                    } else {
                        null
                    },
                )
            }
            .list()

    fun findAdvisories(branchId: Long): Map<Long, List<AdvisoryView>> {
        val result = LinkedHashMap<Long, MutableList<AdvisoryView>>()
        jdbc.sql(
            """
            SELECT ta.technology_id, a.id, a.source, a.summary, a.severity, a.url
            FROM branch_technology bt
            JOIN technology_advisory ta ON ta.technology_id = bt.technology_id
            JOIN advisory a ON a.id = ta.advisory_id
            WHERE bt.branch_id = :branchId
            ORDER BY ta.technology_id, a.id
            """,
        )
            .param("branchId", branchId)
            .query { rs ->
                val id = rs.getString("id")
                result.getOrPut(rs.getLong("technology_id")) { mutableListOf() }.add(
                    AdvisoryView(
                        id = id,
                        source = rs.getString("source"),
                        summary = rs.getString("summary"),
                        severity = rs.getString("severity"),
                        url = rs.getString("url") ?: "$OSV_VULNERABILITY_URL$id",
                    ),
                )
            }
        return result
    }

    fun findEdges(branchId: Long): List<EdgeView> =
        jdbc.sql(
            """
            SELECT parent_technology_id, child_technology_id FROM branch_edge
            WHERE branch_id = :branchId
            ORDER BY parent_technology_id, child_technology_id
            """,
        )
            .param("branchId", branchId)
            .query { rs, _ -> EdgeView(rs.getLong("parent_technology_id"), rs.getLong("child_technology_id")) }
            .list()

    fun findReposForExport(userId: Long): List<Triple<Long, String, Instant>> =
        jdbc.sql("SELECT id, remote_url, created_at FROM repository WHERE user_id = :userId ORDER BY id")
            .param("userId", userId)
            .query { rs, _ -> Triple(rs.getLong("id"), rs.getString("remote_url"), rs.getInstant("created_at")) }
            .list()

    fun findBranchesForExport(userId: Long): Map<Long, List<BranchExport>> =
        jdbc.sql(
            """
            SELECT b.id, b.repository_id, b.name, b.last_commit, b.last_scan_at
            FROM branch b JOIN repository r ON r.id = b.repository_id
            WHERE r.user_id = :userId
            ORDER BY b.repository_id, b.name, b.id
            """,
        )
            .param("userId", userId)
            .query { rs, _ ->
                rs.getLong("repository_id") to BranchExport(
                    id = rs.getLong("id"),
                    name = rs.getString("name"),
                    lastCommit = rs.getString("last_commit"),
                    lastScanAt = rs.getInstantOrNull("last_scan_at"),
                    technologies = emptyList(),
                    edges = emptyList(),
                )
            }
            .list()
            .groupBy({ it.first }, { it.second })

    fun findTechnologiesForExport(userId: Long): Map<Long, List<TechnologyExport>> =
        jdbc.sql(
            """
            SELECT bt.branch_id, t.id, t.kind, t.ecosystem, t.name, t.version, t.purl, bt.direct
            FROM branch_technology bt
            JOIN branch b ON b.id = bt.branch_id
            JOIN repository r ON r.id = b.repository_id
            JOIN technology t ON t.id = bt.technology_id
            WHERE r.user_id = :userId
            ORDER BY bt.branch_id, t.kind, t.ecosystem, t.name, t.version, t.id
            """,
        )
            .param("userId", userId)
            .query { rs, _ ->
                rs.getLong("branch_id") to TechnologyExport(
                    id = rs.getLong("id"),
                    kind = rs.getString("kind"),
                    ecosystem = rs.getString("ecosystem"),
                    name = rs.getString("name"),
                    version = rs.getString("version").ifEmpty { null },
                    purl = rs.getString("purl"),
                    direct = rs.getBoolean("direct"),
                )
            }
            .list()
            .groupBy({ it.first }, { it.second })

    fun findEdgesForExport(userId: Long): Map<Long, List<EdgeView>> =
        jdbc.sql(
            """
            SELECT be.branch_id, be.parent_technology_id, be.child_technology_id
            FROM branch_edge be
            JOIN branch b ON b.id = be.branch_id
            JOIN repository r ON r.id = b.repository_id
            WHERE r.user_id = :userId
            ORDER BY be.branch_id, be.parent_technology_id, be.child_technology_id
            """,
        )
            .param("userId", userId)
            .query { rs, _ -> rs.getLong("branch_id") to EdgeView(rs.getLong("parent_technology_id"), rs.getLong("child_technology_id")) }
            .list()
            .groupBy({ it.first }, { it.second })

    fun findScansForExport(userId: Long): List<ScanExport> =
        jdbc.sql(
            """
            SELECT r.id AS repository_id, b.name AS branch_name, s.commit, s.received_at, s.scanner_version
            FROM scan s
            JOIN branch b ON b.id = s.branch_id
            JOIN repository r ON r.id = b.repository_id
            WHERE r.user_id = :userId
            ORDER BY s.received_at DESC, s.id DESC
            """,
        )
            .param("userId", userId)
            .query { rs, _ ->
                ScanExport(
                    repositoryId = rs.getLong("repository_id"),
                    branch = rs.getString("branch_name"),
                    commit = rs.getString("commit"),
                    receivedAt = rs.getInstant("received_at"),
                    scannerVersion = rs.getString("scanner_version"),
                )
            }
            .list()

    private fun findings(rs: ResultSet) = Findings(vulnerable = rs.getInt("vulnerable"), eol = rs.getInt("eol"))

    private companion object {
        const val OSV_VULNERABILITY_URL = "https://osv.dev/vulnerability/"

        const val DEFAULT_BRANCH_ORDER =
            "CASE b.name WHEN 'main' THEN 0 WHEN 'master' THEN 1 ELSE 2 END, b.last_scan_at DESC NULLS LAST, b.id DESC"

        fun findingsOfBranch(branchIdColumn: String) = """
            SELECT count(*) FILTER (
                       WHERE EXISTS (SELECT 1 FROM technology_advisory ta WHERE ta.technology_id = bt.technology_id)
                   ) AS vulnerable,
                   count(*) FILTER (WHERE e.is_eol) AS eol
            FROM branch_technology bt
            LEFT JOIN technology_eol e ON e.technology_id = bt.technology_id
            WHERE bt.branch_id = $branchIdColumn
        """
    }
}
