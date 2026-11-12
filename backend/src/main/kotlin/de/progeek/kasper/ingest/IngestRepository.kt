package de.progeek.kasper.ingest

import de.progeek.kasper.common.toDb
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.PreparedStatement
import java.time.Instant

data class ComponentKey(val ecosystem: String, val fullName: String, val version: String)

data class ComponentRow(val key: ComponentKey, val type: String, val group: String?, val name: String, val purl: String?)

data class ComponentIds(val idsByKey: Map<ComponentKey, Long>, val createdIds: List<Long>)

data class BranchComponentUsage(val direct: Boolean, val location: String?)

@Repository
class IngestRepository(
    private val jdbc: JdbcClient,
    private val jdbcTemplate: JdbcTemplate,
) {

    fun upsertRepository(userId: Long, normalizedRemoteUrl: String, remoteUrl: String, now: Instant): Long =
        jdbc.sql(
            """
            INSERT INTO repository (user_id, normalized_remote_url, remote_url, created_at)
            VALUES (:userId, :normalized, :remoteUrl, :now)
            ON CONFLICT (user_id, normalized_remote_url) DO UPDATE SET remote_url = EXCLUDED.remote_url
            RETURNING id
            """,
        )
            .param("userId", userId)
            .param("normalized", normalizedRemoteUrl)
            .param("remoteUrl", remoteUrl)
            .param("now", now.toDb())
            .query(Long::class.javaObjectType)
            .single()

    fun upsertBranch(repositoryId: Long, name: String): Long =
        jdbc.sql(
            """
            INSERT INTO branch (repository_id, name) VALUES (:repositoryId, :name)
            ON CONFLICT (repository_id, name) DO UPDATE SET name = EXCLUDED.name
            RETURNING id
            """,
        )
            .param("repositoryId", repositoryId)
            .param("name", name)
            .query(Long::class.javaObjectType)
            .single()

    fun upsertComponents(rows: List<ComponentRow>, now: Instant): ComponentIds {
        if (rows.isEmpty()) return ComponentIds(emptyMap(), emptyList())
        val sorted = rows.distinctBy { it.key }
            .sortedWith(compareBy({ it.key.ecosystem }, { it.key.fullName }, { it.key.version }))
        val idsByKey = HashMap<ComponentKey, Long>(sorted.size * 2)
        val createdIds = ArrayList<Long>()
        var missing = sorted
        repeat(MAX_UPSERT_ROUNDS) {
            if (missing.isEmpty()) return@repeat
            createdIds += insertMissingComponents(missing, now)
            idsByKey += lockComponents(missing.map { it.key })
            missing = missing.filterNot { it.key in idsByKey }
        }
        check(missing.isEmpty()) { "Component upsert resolved ${idsByKey.size} of ${sorted.size} ids" }
        return ComponentIds(idsByKey, createdIds)
    }

    private fun insertMissingComponents(sorted: List<ComponentRow>, now: Instant): List<Long> =
        jdbcTemplate.query(
            """
            INSERT INTO component (type, group_name, name, version, purl, ecosystem, full_name, created_at)
            SELECT k.type, k.group_name, k.name, k.version, k.purl, k.ecosystem, k.full_name, ?
            FROM unnest(?::text[], ?::text[], ?::text[], ?::text[], ?::text[], ?::text[], ?::text[]) WITH ORDINALITY
                AS k(type, group_name, name, version, purl, ecosystem, full_name, ord)
            ORDER BY k.ord
            ON CONFLICT (ecosystem, full_name, version) DO NOTHING
            RETURNING id
            """,
            { ps: PreparedStatement ->
                ps.setObject(1, now.toDb())
                ps.setArray(2, ps.connection.createArrayOf("text", sorted.map { it.type }.toTypedArray()))
                ps.setArray(3, ps.connection.createArrayOf("text", sorted.map { it.group }.toTypedArray()))
                ps.setArray(4, ps.connection.createArrayOf("text", sorted.map { it.name }.toTypedArray()))
                ps.setArray(5, ps.connection.createArrayOf("text", sorted.map { it.key.version }.toTypedArray()))
                ps.setArray(6, ps.connection.createArrayOf("text", sorted.map { it.purl }.toTypedArray()))
                ps.setArray(7, ps.connection.createArrayOf("text", sorted.map { it.key.ecosystem }.toTypedArray()))
                ps.setArray(8, ps.connection.createArrayOf("text", sorted.map { it.key.fullName }.toTypedArray()))
            },
            { rs, _ -> rs.getLong("id") },
        )

    private fun lockComponents(sorted: List<ComponentKey>): Map<ComponentKey, Long> {
        val idsByKey = HashMap<ComponentKey, Long>(sorted.size * 2)
        jdbcTemplate.query(
            """
            SELECT c.id, c.ecosystem, c.full_name, c.version
            FROM component c
            JOIN unnest(?::text[], ?::text[], ?::text[]) AS k(ecosystem, full_name, version)
                ON c.ecosystem = k.ecosystem AND c.full_name = k.full_name AND c.version = k.version
            ORDER BY c.id
            FOR KEY SHARE OF c
            """,
            { ps: PreparedStatement ->
                ps.setArray(1, ps.connection.createArrayOf("text", sorted.map { it.ecosystem }.toTypedArray()))
                ps.setArray(2, ps.connection.createArrayOf("text", sorted.map { it.fullName }.toTypedArray()))
                ps.setArray(3, ps.connection.createArrayOf("text", sorted.map { it.version }.toTypedArray()))
            },
        ) { rs ->
            val key = ComponentKey(rs.getString("ecosystem"), rs.getString("full_name"), rs.getString("version"))
            idsByKey[key] = rs.getLong("id")
        }
        return idsByKey
    }

    fun replaceBranchComponents(branchId: Long, usageByComponentId: Map<Long, BranchComponentUsage>) {
        jdbc.sql("DELETE FROM branch_component WHERE branch_id = :branchId").param("branchId", branchId).update()
        if (usageByComponentId.isEmpty()) return
        val entries = usageByComponentId.entries.sortedBy { it.key }
        jdbcTemplate.update(
            """
            INSERT INTO branch_component (branch_id, component_id, direct, location)
            SELECT ?, k.component_id, k.direct, k.location
            FROM unnest(?::bigint[], ?::boolean[], ?::text[]) AS k(component_id, direct, location)
            """,
        ) { ps ->
            ps.setLong(1, branchId)
            ps.setArray(2, ps.connection.createArrayOf("bigint", entries.map { it.key }.toTypedArray()))
            ps.setArray(3, ps.connection.createArrayOf("boolean", entries.map { it.value.direct }.toTypedArray()))
            ps.setArray(4, ps.connection.createArrayOf("text", entries.map { it.value.location }.toTypedArray()))
        }
    }

    fun replaceBranchDependencies(branchId: Long, dependencies: Set<Pair<Long, Long>>) {
        jdbc.sql("DELETE FROM branch_dependency WHERE branch_id = :branchId").param("branchId", branchId).update()
        if (dependencies.isEmpty()) return
        jdbcTemplate.update(
            """
            INSERT INTO branch_dependency (branch_id, parent_component_id, child_component_id)
            SELECT ?, k.parent, k.child FROM unnest(?::bigint[], ?::bigint[]) AS k(parent, child)
            """,
        ) { ps ->
            ps.setLong(1, branchId)
            ps.setArray(2, ps.connection.createArrayOf("bigint", dependencies.map { it.first }.toTypedArray()))
            ps.setArray(3, ps.connection.createArrayOf("bigint", dependencies.map { it.second }.toTypedArray()))
        }
    }

    fun insertScan(branchId: Long, commit: String, specVersion: String, scannerVersion: String, now: Instant): Long =
        jdbc.sql(
            """
            INSERT INTO scan (branch_id, commit, spec_version, scanner_version, received_at)
            VALUES (:branchId, :commit, :specVersion, :scannerVersion, :now)
            RETURNING id
            """,
        )
            .param("branchId", branchId)
            .param("commit", commit)
            .param("specVersion", specVersion)
            .param("scannerVersion", scannerVersion)
            .param("now", now.toDb())
            .query(Long::class.javaObjectType)
            .single()

    fun markBranchScanned(branchId: Long, commit: String, now: Instant) {
        jdbc.sql("UPDATE branch SET last_commit = :commit, last_scan_at = :now WHERE id = :branchId")
            .param("commit", commit)
            .param("now", now.toDb())
            .param("branchId", branchId)
            .update()
    }

    fun deleteScansReceivedBefore(cutoff: Instant): Int =
        jdbc.sql(
            """
            DELETE FROM scan s
            WHERE s.received_at < :cutoff
              AND EXISTS (
                  SELECT 1 FROM scan newer
                  WHERE newer.branch_id = s.branch_id
                    AND (newer.received_at > s.received_at OR (newer.received_at = s.received_at AND newer.id > s.id))
              )
            """,
        )
            .param("cutoff", cutoff.toDb())
            .update()

    fun lockOrphanedComponents(limit: Int): List<Long> =
        jdbc.sql(
            """
            SELECT c.id FROM component c
            WHERE $COMPONENT_IS_ORPHANED
            ORDER BY c.id
            LIMIT :limit
            FOR UPDATE OF c SKIP LOCKED
            """,
        )
            .param("limit", limit)
            .query(Long::class.javaObjectType)
            .list()
            .filterNotNull()

    fun deleteOrphanedComponents(ids: Collection<Long>): Int {
        if (ids.isEmpty()) return 0
        return jdbc.sql("DELETE FROM component c WHERE c.id = ANY(CAST(:ids AS bigint[])) AND $COMPONENT_IS_ORPHANED")
            .param("ids", ids.toTypedArray())
            .update()
    }

    private companion object {
        const val MAX_UPSERT_ROUNDS = 3
        const val COMPONENT_IS_ORPHANED = """
            NOT EXISTS (SELECT 1 FROM branch_component bc WHERE bc.component_id = c.id)
            AND NOT EXISTS (SELECT 1 FROM branch_dependency bd WHERE bd.parent_component_id = c.id)
            AND NOT EXISTS (SELECT 1 FROM branch_dependency bd WHERE bd.child_component_id = c.id)
        """
    }
}
