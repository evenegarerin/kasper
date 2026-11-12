package de.progeek.kasper.notification

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.LocalDate

data class AffectedBranch(
    val componentId: Long,
    val userId: Long,
    val repositoryId: Long,
    val repoName: String,
    val branchId: Long,
    val branchName: String,
)

@Repository
class FindingsRepository(private val jdbc: JdbcClient) {
    fun findAffectedBranches(componentIds: Collection<Long>): List<AffectedBranch> {
        if (componentIds.isEmpty()) return emptyList()
        return jdbc.sql(
            """
            SELECT bc.component_id, r.user_id, r.id AS repository_id, r.normalized_remote_url,
                   b.id AS branch_id, b.name AS branch_name
            FROM component c
            JOIN branch_component bc ON bc.component_id = c.id
            JOIN branch b ON b.id = bc.branch_id
            JOIN repository r ON r.id = b.repository_id
            WHERE c.id = ANY(CAST(:ids AS bigint[]))
            ORDER BY r.user_id, r.id, b.name, bc.component_id
            """,
        )
            .param("ids", componentIds.toTypedArray())
            .query { rs, _ ->
                AffectedBranch(
                    componentId = rs.getLong("component_id"),
                    userId = rs.getLong("user_id"),
                    repositoryId = rs.getLong("repository_id"),
                    repoName = repoDisplayName(rs.getString("normalized_remote_url")),
                    branchId = rs.getLong("branch_id"),
                    branchName = rs.getString("branch_name"),
                )
            }
            .list()
    }

    fun findComponents(ids: Collection<Long>): Map<Long, ComponentRef> {
        if (ids.isEmpty()) return emptyMap()
        return jdbc.sql("SELECT id, type, ecosystem, full_name, version FROM component WHERE id = ANY(CAST(:ids AS bigint[]))")
            .param("ids", ids.toTypedArray())
            .query { rs, _ -> rs.componentRef() }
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

    fun findEol(componentIds: Collection<Long>): Map<Long, EolRef> {
        if (componentIds.isEmpty()) return emptyMap()
        return jdbc.sql("SELECT component_id, product, cycle, eol_date FROM component_eol WHERE component_id = ANY(CAST(:ids AS bigint[]))")
            .param("ids", componentIds.toTypedArray())
            .query { rs, _ -> rs.getLong("component_id") to checkNotNull(rs.eolRefOrNull()) }
            .list()
            .toMap()
    }

    private fun ResultSet.componentRef() = ComponentRef(
        id = getLong("id"),
        type = getString("type"),
        ecosystem = getString("ecosystem"),
        fullName = getString("full_name"),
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
