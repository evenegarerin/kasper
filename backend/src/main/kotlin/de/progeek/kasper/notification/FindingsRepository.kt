package de.progeek.kasper.notification

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.LocalDate

data class AffectedBranch(
    val technologyId: Long,
    val userId: Long,
    val repositoryId: Long,
    val repoName: String,
    val branchId: Long,
    val branchName: String,
)

@Repository
class FindingsRepository(private val jdbc: JdbcClient) {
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
            WHERE t.id = ANY(CAST(:ids AS bigint[]))
            ORDER BY r.user_id, r.id, b.name, bt.technology_id
            """,
        )
            .param("ids", technologyIds.toTypedArray())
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
        return jdbc.sql("SELECT id, kind, ecosystem, name, version FROM technology WHERE id = ANY(CAST(:ids AS bigint[]))")
            .param("ids", ids.toTypedArray())
            .query { rs, _ -> rs.technologyRef() }
            .list()
            .associateBy { it.id }
    }

    fun findAdvisories(ids: Collection<String>): Map<String, AdvisoryRef> {
        if (ids.isEmpty()) return emptyMap()
        return jdbc.sql("SELECT id AS advisory_id, severity, summary, url FROM advisory WHERE id = ANY(CAST(:ids AS text[]))")
            .param("ids", ids.toTypedArray())
            .query { rs, _ -> checkNotNull(rs.advisoryRefOrNull()) }
            .list()
            .associateBy { it.id }
    }

    fun findEol(technologyIds: Collection<Long>): Map<Long, EolRef> {
        if (technologyIds.isEmpty()) return emptyMap()
        return jdbc.sql("SELECT technology_id, product, cycle, eol_date FROM technology_eol WHERE technology_id = ANY(CAST(:ids AS bigint[]))")
            .param("ids", technologyIds.toTypedArray())
            .query { rs, _ -> rs.getLong("technology_id") to checkNotNull(rs.eolRefOrNull()) }
            .list()
            .toMap()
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
