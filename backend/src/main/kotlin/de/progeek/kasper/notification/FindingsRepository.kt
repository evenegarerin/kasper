package de.progeek.kasper.notification

import de.progeek.kasper.common.toDb
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate

data class BranchContext(
    val branchId: Long,
    val branchName: String,
    val repositoryId: Long,
    val userId: Long,
    val repoName: String,
)

/** A (technology, branch) usage with the owning user and repository. */
data class AffectedBranch(
    val technologyId: Long,
    val userId: Long,
    val repositoryId: Long,
    val repoName: String,
    val branchId: Long,
    val branchName: String,
)

/** Read access to the technology graph and findings, plus the per-branch report state. */
@Repository
class FindingsRepository(private val jdbc: JdbcClient) {

    fun findBranch(branchId: Long): BranchContext? =
        jdbc.sql(
            """
            SELECT b.id, b.name, r.id AS repository_id, r.user_id, r.normalized_remote_url
            FROM branch b JOIN repository r ON r.id = b.repository_id
            WHERE b.id = :branchId
            """,
        )
            .param("branchId", branchId)
            .query { rs, _ ->
                BranchContext(
                    branchId = rs.getLong("id"),
                    branchName = rs.getString("name"),
                    repositoryId = rs.getLong("repository_id"),
                    userId = rs.getLong("user_id"),
                    repoName = repoDisplayName(rs.getString("normalized_remote_url")),
                )
            }
            .optional()
            .orElse(null)

    fun findScanCommit(scanId: Long): String? =
        jdbc.sql("SELECT commit FROM scan WHERE id = :scanId")
            .param("scanId", scanId)
            .query(String::class.java)
            .optional()
            .orElse(null)

    fun countBranchTechnologies(branchId: Long): Int =
        jdbc.sql("SELECT count(*) FROM branch_technology WHERE branch_id = :branchId")
            .param("branchId", branchId)
            .query(Int::class.javaObjectType)
            .single()

    /** All technologies of the branch that have advisories or are end-of-life, ordered by name. */
    fun findBranchFindings(branchId: Long): List<Finding> {
        val rows = jdbc.sql(
            """
            SELECT t.id, t.kind, t.ecosystem, t.name, t.version,
                   a.id AS advisory_id, a.severity, a.summary, a.url,
                   e.product, e.cycle, e.eol_date
            FROM branch_technology bt
            JOIN technology t ON t.id = bt.technology_id
            LEFT JOIN technology_advisory ta ON ta.technology_id = t.id
            LEFT JOIN advisory a ON a.id = ta.advisory_id
            LEFT JOIN technology_eol e ON e.technology_id = t.id AND e.is_eol
            WHERE bt.branch_id = :branchId AND (a.id IS NOT NULL OR e.technology_id IS NOT NULL)
            ORDER BY t.name, t.version, t.id, a.id
            """,
        )
            .param("branchId", branchId)
            .query { rs, _ -> Triple(rs.technologyRef(), rs.advisoryRefOrNull(), rs.eolRefOrNull()) }
            .list()
        return rows.groupBy { it.first.id }.values.map { group ->
            Finding(
                technology = group.first().first,
                advisories = group.mapNotNull { it.second },
                eol = group.first().third,
            )
        }
    }

    /** Every branch (with user and repository) that uses one of the technologies. */
    fun findAffectedBranches(technologyIds: Collection<Long>): List<AffectedBranch> {
        if (technologyIds.isEmpty()) return emptyList()
        return jdbc.sql(
            """
            SELECT bt.technology_id, r.user_id, r.id AS repository_id, r.normalized_remote_url,
                   b.id AS branch_id, b.name AS branch_name
            FROM technology t
            JOIN branch_technology bt ON bt.technology_id = t.id
            JOIN branch b ON b.id = bt.branch_id
            JOIN repository r ON r.id = b.repository_id
            WHERE t.id IN (:ids)
            ORDER BY r.user_id, r.id, b.name, bt.technology_id
            """,
        )
            .param("ids", technologyIds)
            .query { rs, _ ->
                AffectedBranch(
                    technologyId = rs.getLong("technology_id"),
                    userId = rs.getLong("user_id"),
                    repositoryId = rs.getLong("repository_id"),
                    repoName = repoDisplayName(rs.getString("normalized_remote_url")),
                    branchId = rs.getLong("branch_id"),
                    branchName = rs.getString("branch_name"),
                )
            }
            .list()
    }

    fun findTechnologies(ids: Collection<Long>): Map<Long, TechnologyRef> {
        if (ids.isEmpty()) return emptyMap()
        return jdbc.sql("SELECT id, kind, ecosystem, name, version FROM technology WHERE id IN (:ids)")
            .param("ids", ids)
            .query { rs, _ -> rs.technologyRef() }
            .list()
            .associateBy { it.id }
    }

    fun findAdvisories(ids: Collection<String>): Map<String, AdvisoryRef> {
        if (ids.isEmpty()) return emptyMap()
        return jdbc.sql("SELECT id AS advisory_id, severity, summary, url FROM advisory WHERE id IN (:ids)")
            .param("ids", ids)
            .query { rs, _ -> checkNotNull(rs.advisoryRefOrNull()) }
            .list()
            .associateBy { it.id }
    }

    fun findEol(technologyIds: Collection<Long>): Map<Long, EolRef> {
        if (technologyIds.isEmpty()) return emptyMap()
        return jdbc.sql("SELECT technology_id, product, cycle, eol_date FROM technology_eol WHERE technology_id IN (:ids)")
            .param("ids", technologyIds)
            .query { rs, _ -> rs.getLong("technology_id") to checkNotNull(rs.eolRefOrNull()) }
            .list()
            .toMap()
    }

    fun findReportFingerprint(branchId: Long): String? =
        jdbc.sql("SELECT fingerprint FROM branch_report_state WHERE branch_id = :branchId")
            .param("branchId", branchId)
            .query(String::class.java)
            .optional()
            .orElse(null)

    fun saveReportFingerprint(branchId: Long, fingerprint: String, now: Instant) {
        jdbc.sql(
            """
            INSERT INTO branch_report_state (branch_id, fingerprint, reported_at) VALUES (:branchId, :fingerprint, :now)
            ON CONFLICT (branch_id) DO UPDATE SET fingerprint = EXCLUDED.fingerprint, reported_at = EXCLUDED.reported_at
            """,
        )
            .param("branchId", branchId)
            .param("fingerprint", fingerprint)
            .param("now", now.toDb())
            .update()
    }

    private fun ResultSet.technologyRef() = TechnologyRef(
        id = getLong("id"),
        kind = getString("kind"),
        ecosystem = getString("ecosystem"),
        name = getString("name"),
        version = getString("version"),
    )

    private fun ResultSet.advisoryRefOrNull(): AdvisoryRef? {
        val id = getString("advisory_id") ?: return null
        return AdvisoryRef(id = id, severity = getString("severity"), summary = getString("summary"), url = getString("url"))
    }

    private fun ResultSet.eolRefOrNull(): EolRef? {
        val product = getString("product") ?: return null
        return EolRef(
            product = product,
            cycle = getString("cycle"),
            eolDate = getObject("eol_date", LocalDate::class.java)?.toString(),
        )
    }
}
