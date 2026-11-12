package de.progeek.kasper.ingest

import de.progeek.kasper.common.toDb
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.PreparedStatement
import java.time.Instant

data class TechnologyKey(val kind: String, val ecosystem: String, val name: String, val version: String)

data class TechnologyIds(val idsByKey: Map<TechnologyKey, Long>, val createdIds: List<Long>)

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

    fun upsertTechnologies(keys: List<TechnologyKey>, purls: Map<TechnologyKey, String?>, now: Instant): TechnologyIds {
        if (keys.isEmpty()) return TechnologyIds(emptyMap(), emptyList())
        val sorted = keys.distinct().sortedWith(compareBy({ it.kind }, { it.ecosystem }, { it.name }, { it.version }))
        val idsByKey = HashMap<TechnologyKey, Long>(sorted.size * 2)
        val createdIds = ArrayList<Long>()
        var missing = sorted
        repeat(MAX_UPSERT_ROUNDS) {
            if (missing.isEmpty()) return@repeat
            createdIds += insertMissingTechnologies(missing, purls, now)
            idsByKey += lockTechnologies(missing)
            missing = missing.filterNot { it in idsByKey }
        }
        check(missing.isEmpty()) { "Technology upsert resolved ${idsByKey.size} of ${sorted.size} ids" }
        return TechnologyIds(idsByKey, createdIds)
    }

    private fun insertMissingTechnologies(sorted: List<TechnologyKey>, purls: Map<TechnologyKey, String?>, now: Instant): List<Long> =
        jdbcTemplate.query(
            """
            INSERT INTO technology (kind, ecosystem, name, version, purl, created_at)
            SELECT k.kind, k.ecosystem, k.name, k.version, k.purl, ?
            FROM unnest(?::text[], ?::text[], ?::text[], ?::text[], ?::text[]) WITH ORDINALITY
                AS k(kind, ecosystem, name, version, purl, ord)
            ORDER BY k.ord
            ON CONFLICT (kind, ecosystem, name, version) DO NOTHING
            RETURNING id
            """,
            { ps: PreparedStatement ->
                ps.setObject(1, now.toDb())
                ps.setArray(2, ps.connection.createArrayOf("text", sorted.map { it.kind }.toTypedArray()))
                ps.setArray(3, ps.connection.createArrayOf("text", sorted.map { it.ecosystem }.toTypedArray()))
                ps.setArray(4, ps.connection.createArrayOf("text", sorted.map { it.name }.toTypedArray()))
                ps.setArray(5, ps.connection.createArrayOf("text", sorted.map { it.version }.toTypedArray()))
                ps.setArray(6, ps.connection.createArrayOf("text", sorted.map { purls[it] }.toTypedArray()))
            },
            { rs, _ -> rs.getLong("id") },
        )

    private fun lockTechnologies(sorted: List<TechnologyKey>): Map<TechnologyKey, Long> {
        val idsByKey = HashMap<TechnologyKey, Long>(sorted.size * 2)
        jdbcTemplate.query(
            """
            SELECT t.id, t.kind, t.ecosystem, t.name, t.version
            FROM technology t
            JOIN unnest(?::text[], ?::text[], ?::text[], ?::text[]) AS k(kind, ecosystem, name, version)
                ON t.kind = k.kind AND t.ecosystem = k.ecosystem AND t.name = k.name AND t.version = k.version
            ORDER BY t.id
            FOR KEY SHARE OF t
            """,
            { ps: PreparedStatement ->
                ps.setArray(1, ps.connection.createArrayOf("text", sorted.map { it.kind }.toTypedArray()))
                ps.setArray(2, ps.connection.createArrayOf("text", sorted.map { it.ecosystem }.toTypedArray()))
                ps.setArray(3, ps.connection.createArrayOf("text", sorted.map { it.name }.toTypedArray()))
                ps.setArray(4, ps.connection.createArrayOf("text", sorted.map { it.version }.toTypedArray()))
            },
        ) { rs ->
            val key = TechnologyKey(rs.getString("kind"), rs.getString("ecosystem"), rs.getString("name"), rs.getString("version"))
            idsByKey[key] = rs.getLong("id")
        }
        return idsByKey
    }

    fun replaceBranchTechnologies(branchId: Long, directByTechnologyId: Map<Long, Boolean>) {
        jdbc.sql("DELETE FROM branch_technology WHERE branch_id = :branchId").param("branchId", branchId).update()
        if (directByTechnologyId.isEmpty()) return
        val entries = directByTechnologyId.entries.sortedBy { it.key }
        jdbcTemplate.update(
            """
            INSERT INTO branch_technology (branch_id, technology_id, direct)
            SELECT ?, k.technology_id, k.direct FROM unnest(?::bigint[], ?::boolean[]) AS k(technology_id, direct)
            """,
        ) { ps ->
            ps.setLong(1, branchId)
            ps.setArray(2, ps.connection.createArrayOf("bigint", entries.map { it.key }.toTypedArray()))
            ps.setArray(3, ps.connection.createArrayOf("boolean", entries.map { it.value }.toTypedArray()))
        }
    }

    fun replaceBranchEdges(branchId: Long, edges: Set<Pair<Long, Long>>) {
        jdbc.sql("DELETE FROM branch_edge WHERE branch_id = :branchId").param("branchId", branchId).update()
        if (edges.isEmpty()) return
        jdbcTemplate.update(
            """
            INSERT INTO branch_edge (branch_id, parent_technology_id, child_technology_id)
            SELECT ?, k.parent, k.child FROM unnest(?::bigint[], ?::bigint[]) AS k(parent, child)
            """,
        ) { ps ->
            ps.setLong(1, branchId)
            ps.setArray(2, ps.connection.createArrayOf("bigint", edges.map { it.first }.toTypedArray()))
            ps.setArray(3, ps.connection.createArrayOf("bigint", edges.map { it.second }.toTypedArray()))
        }
    }

    fun insertScan(branchId: Long, commit: String, schemaVersion: Int, scannerVersion: String, now: Instant): Long =
        jdbc.sql(
            """
            INSERT INTO scan (branch_id, commit, schema_version, scanner_version, received_at)
            VALUES (:branchId, :commit, :schemaVersion, :scannerVersion, :now)
            RETURNING id
            """,
        )
            .param("branchId", branchId)
            .param("commit", commit)
            .param("schemaVersion", schemaVersion)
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

    fun lockOrphanedTechnologies(limit: Int): List<Long> =
        jdbc.sql(
            """
            SELECT t.id FROM technology t
            WHERE $TECHNOLOGY_IS_ORPHANED
            ORDER BY t.id
            LIMIT :limit
            FOR UPDATE OF t SKIP LOCKED
            """,
        )
            .param("limit", limit)
            .query(Long::class.javaObjectType)
            .list()
            .filterNotNull()

    fun deleteOrphanedTechnologies(ids: Collection<Long>): Int {
        if (ids.isEmpty()) return 0
        return jdbc.sql("DELETE FROM technology t WHERE t.id = ANY(CAST(:ids AS bigint[])) AND $TECHNOLOGY_IS_ORPHANED")
            .param("ids", ids.toTypedArray())
            .update()
    }

    private companion object {
        const val MAX_UPSERT_ROUNDS = 3
        const val TECHNOLOGY_IS_ORPHANED = """
            NOT EXISTS (SELECT 1 FROM branch_technology bt WHERE bt.technology_id = t.id)
            AND NOT EXISTS (SELECT 1 FROM branch_edge be WHERE be.parent_technology_id = t.id)
            AND NOT EXISTS (SELECT 1 FROM branch_edge be WHERE be.child_technology_id = t.id)
        """
    }
}
