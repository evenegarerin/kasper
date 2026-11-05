package de.progeek.kasper.ingest

import de.progeek.kasper.common.toDb
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.PreparedStatement
import java.time.Instant

/** Identity of a globally shared technology row; `version` is `''` when unknown. */
data class TechnologyKey(val kind: String, val ecosystem: String, val name: String, val version: String)

/** Result of [IngestRepository.upsertTechnologies]: ids of all requested keys and which of them were just created. */
data class TechnologyIds(val idsByKey: Map<TechnologyKey, Long>, val createdIds: List<Long>)

/**
 * Writes of the scan ingest. Bulk statements pass whole columns as PostgreSQL arrays (`unnest`), so a payload
 * with thousands of nodes costs a constant number of round-trips.
 */
@Repository
class IngestRepository(
    private val jdbc: JdbcClient,
    private val jdbcTemplate: JdbcTemplate,
) {

    /** Inserts or updates the user's repository (keeping the latest raw URL) and returns its id. */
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

    /**
     * Inserts the branch if missing and returns its id. The no-op update locks the branch row, which serializes
     * concurrent ingests of the same branch for the rest of the transaction.
     */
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

    /** Inserts missing technologies (two statements in total) and returns the ids of all [keys]. */
    fun upsertTechnologies(keys: List<TechnologyKey>, purls: Map<TechnologyKey, String?>, now: Instant): TechnologyIds {
        if (keys.isEmpty()) return TechnologyIds(emptyMap(), emptyList())
        // A stable order makes concurrent transactions take row locks in the same order (no deadlocks).
        val sorted = keys.distinct().sortedWith(compareBy({ it.kind }, { it.ecosystem }, { it.name }, { it.version }))
        val kinds = sorted.map { it.kind }.toTypedArray()
        val ecosystems = sorted.map { it.ecosystem }.toTypedArray()
        val names = sorted.map { it.name }.toTypedArray()
        val versions = sorted.map { it.version }.toTypedArray()

        val createdIds = jdbcTemplate.query(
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
                ps.setArray(2, ps.connection.createArrayOf("text", kinds))
                ps.setArray(3, ps.connection.createArrayOf("text", ecosystems))
                ps.setArray(4, ps.connection.createArrayOf("text", names))
                ps.setArray(5, ps.connection.createArrayOf("text", versions))
                ps.setArray(6, ps.connection.createArrayOf("text", sorted.map { purls[it] }.toTypedArray()))
            },
            { rs, _ -> rs.getLong("id") },
        )

        val idsByKey = HashMap<TechnologyKey, Long>(sorted.size * 2)
        jdbcTemplate.query(
            """
            SELECT t.id, t.kind, t.ecosystem, t.name, t.version
            FROM technology t
            JOIN unnest(?::text[], ?::text[], ?::text[], ?::text[]) AS k(kind, ecosystem, name, version)
                ON t.kind = k.kind AND t.ecosystem = k.ecosystem AND t.name = k.name AND t.version = k.version
            """,
            { ps: PreparedStatement ->
                ps.setArray(1, ps.connection.createArrayOf("text", kinds))
                ps.setArray(2, ps.connection.createArrayOf("text", ecosystems))
                ps.setArray(3, ps.connection.createArrayOf("text", names))
                ps.setArray(4, ps.connection.createArrayOf("text", versions))
            },
        ) { rs ->
            val key = TechnologyKey(rs.getString("kind"), rs.getString("ecosystem"), rs.getString("name"), rs.getString("version"))
            idsByKey[key] = rs.getLong("id")
        }
        check(idsByKey.size == sorted.size) { "Technology upsert resolved ${idsByKey.size} of ${sorted.size} ids" }
        return TechnologyIds(idsByKey, createdIds)
    }

    /** Replaces the branch's technology links with [directByTechnologyId]. */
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

    /** Replaces the branch's dependency edges with [edges] (pairs of parent and child technology ids). */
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
}
