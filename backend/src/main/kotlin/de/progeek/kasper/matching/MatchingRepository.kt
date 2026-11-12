package de.progeek.kasper.matching

import de.progeek.kasper.common.getInstant
import de.progeek.kasper.common.toDb
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate

data class StoredComponent(
    val id: Long,
    val type: String,
    val ecosystem: String,
    val fullName: String,
    val version: String,
)

@Repository
class MatchingRepository(private val jdbc: JdbcClient) {

    fun findComponents(ids: Collection<Long>): List<StoredComponent> {
        if (ids.isEmpty()) return emptyList()
        return jdbc.sql("SELECT $STORED_COMPONENT_COLUMNS FROM component WHERE id = ANY(CAST(:ids AS bigint[])) ORDER BY id")
            .param("ids", ids.toTypedArray())
            .query { rs, _ -> rs.storedComponent() }
            .list()
    }

    fun findCheckedIds(ids: Collection<Long>): Set<Long> {
        if (ids.isEmpty()) return emptySet()
        return jdbc.sql("SELECT id FROM component WHERE id = ANY(CAST(:ids AS bigint[])) AND last_checked_at IS NOT NULL")
            .param("ids", ids.toTypedArray())
            .query(Long::class.javaObjectType)
            .list()
            .filterNotNull()
            .toSet()
    }

    fun findMatchableIds(ecosystem: String, names: Collection<String>): List<Long> {
        if (names.isEmpty()) return emptyList()
        val lookupNames = names.flatMap { OsvEcosystems.storedNameCandidates(ecosystem, it) }
            .map { OsvEcosystems.foldName(ecosystem, it) }
            .distinct()
        return jdbc.sql(matchableIdsSql(ecosystem))
            .param("ecosystem", ecosystem)
            .param("names", lookupNames)
            .query(Long::class.javaObjectType)
            .list().filterNotNull()
    }

    internal fun matchableIdsSql(ecosystem: String): String {
        val nameKey = when (OsvEcosystems.nameFolding(ecosystem)) {
            OsvNameFolding.EXACT -> "full_name"
            OsvNameFolding.LOWERCASE -> "lower(full_name)"
            OsvNameFolding.PEP_503 -> "regexp_replace(lower(full_name), '[-_.]+', '-', 'g')"
        }
        return "SELECT id FROM component WHERE ecosystem = :ecosystem AND $nameKey IN (:names) AND version <> '' ORDER BY id"
    }

    fun findStaleMatchableIds(before: Instant, limit: Int): List<Long> =
        jdbc.sql(
            """
            SELECT id FROM component
            WHERE ecosystem IN (:ecosystems) AND version <> ''
              AND (last_checked_at IS NULL OR last_checked_at < :before)
            ORDER BY last_checked_at NULLS FIRST, id
            LIMIT :limit
            """,
        )
            .param("ecosystems", OsvEcosystems.ALL)
            .param("before", before.toDb())
            .param("limit", limit)
            .query(Long::class.javaObjectType)
            .list().filterNotNull()

    fun findOsvEcosystemsInUse(): List<String> =
        jdbc.sql("SELECT DISTINCT ecosystem FROM component WHERE ecosystem IN (:ecosystems) ORDER BY ecosystem")
            .param("ecosystems", OsvEcosystems.ALL)
            .query(String::class.java)
            .list().filterNotNull()

    fun findAdvisoryModifiedAt(ids: Collection<String>): Map<String, Instant> {
        if (ids.isEmpty()) return emptyMap()
        return jdbc.sql("SELECT id, modified_at FROM advisory WHERE id = ANY(CAST(:ids AS text[]))")
            .param("ids", ids.toTypedArray())
            .query { rs, _ -> rs.getString("id") to rs.getInstant("modified_at") }
            .list()
            .toMap()
    }

    fun findAdvisoryRaw(ids: Collection<String>): Map<String, String> {
        if (ids.isEmpty()) return emptyMap()
        return jdbc.sql("SELECT id, raw::text AS raw FROM advisory WHERE id = ANY(CAST(:ids AS text[]))")
            .param("ids", ids.toTypedArray())
            .query { rs, _ -> rs.getString("id") to rs.getString("raw") }
            .list()
            .toMap()
    }

    fun upsertAdvisory(record: AdvisoryRecord) {
        jdbc.sql(
            """
            INSERT INTO advisory (id, source, ecosystem, package, summary, severity, url, modified_at, raw)
            VALUES (:id, :source, :ecosystem, :package, :summary, :severity, :url, :modifiedAt, CAST(:raw AS jsonb))
            ON CONFLICT (id) DO UPDATE SET
                source = EXCLUDED.source, ecosystem = EXCLUDED.ecosystem, package = EXCLUDED.package,
                summary = EXCLUDED.summary, severity = EXCLUDED.severity, url = EXCLUDED.url,
                modified_at = EXCLUDED.modified_at, raw = EXCLUDED.raw
            WHERE advisory.modified_at <= EXCLUDED.modified_at
            """,
        )
            .param("id", record.id)
            .param("source", record.source)
            .param("ecosystem", record.ecosystem)
            .param("package", record.packageName)
            .param("summary", record.summary)
            .param("severity", record.severity)
            .param("url", record.url)
            .param("modifiedAt", record.modifiedAt.toDb())
            .param("raw", record.rawJson)
            .update()
    }

    fun linkAdvisory(componentId: Long, advisoryId: String, now: Instant): Boolean =
        jdbc.sql(
            """
            INSERT INTO component_advisory (component_id, advisory_id, first_seen_at) VALUES (:componentId, :advisoryId, :now)
            ON CONFLICT DO NOTHING
            RETURNING component_id
            """,
        )
            .param("componentId", componentId)
            .param("advisoryId", advisoryId)
            .param("now", now.toDb())
            .query(Long::class.javaObjectType)
            .optional()
            .isPresent

    fun unlinkAdvisoriesExcept(componentId: Long, keptAdvisoryIds: Collection<String>): Int =
        if (keptAdvisoryIds.isEmpty()) {
            jdbc.sql("DELETE FROM component_advisory WHERE component_id = :componentId")
                .param("componentId", componentId)
                .update()
        } else {
            jdbc.sql("DELETE FROM component_advisory WHERE component_id = :componentId AND advisory_id <> ALL(CAST(:kept AS text[]))")
                .param("componentId", componentId)
                .param("kept", keptAdvisoryIds.toTypedArray())
                .update()
        }

    fun markChecked(ids: Collection<Long>, now: Instant) {
        if (ids.isEmpty()) return
        jdbc.sql("UPDATE component SET last_checked_at = :now WHERE id = ANY(CAST(:ids AS bigint[]))")
            .param("now", now.toDb())
            .param("ids", ids.toTypedArray())
            .update()
    }

    fun findComponentsAfter(afterId: Long, limit: Int): List<StoredComponent> =
        jdbc.sql("SELECT $STORED_COMPONENT_COLUMNS FROM component WHERE id > :afterId ORDER BY id LIMIT :limit")
            .param("afterId", afterId)
            .param("limit", limit)
            .query { rs, _ -> rs.storedComponent() }
            .list()

    fun upsertEol(componentId: Long, product: String, cycle: String, eolDate: LocalDate?, isEol: Boolean, now: Instant): Boolean? =
        jdbc.sql(
            """
            WITH previous AS (SELECT is_eol FROM component_eol WHERE component_id = :componentId)
            INSERT INTO component_eol (component_id, product, cycle, eol_date, is_eol, checked_at)
            VALUES (:componentId, :product, :cycle, CAST(:eolDate AS date), :isEol, :now)
            ON CONFLICT (component_id) DO UPDATE SET
                product = EXCLUDED.product, cycle = EXCLUDED.cycle, eol_date = EXCLUDED.eol_date,
                is_eol = EXCLUDED.is_eol, checked_at = EXCLUDED.checked_at
            RETURNING (SELECT is_eol FROM previous) AS previous_eol
            """,
        )
            .param("componentId", componentId)
            .param("product", product)
            .param("cycle", cycle)
            .param("eolDate", eolDate)
            .param("isEol", isEol)
            .param("now", now.toDb())
            .query { rs, _ -> rs.getObject("previous_eol") as Boolean? }
            .list()
            .firstOrNull()

    fun deleteEol(componentIds: Collection<Long>) {
        if (componentIds.isEmpty()) return
        jdbc.sql("DELETE FROM component_eol WHERE component_id = ANY(CAST(:ids AS bigint[]))")
            .param("ids", componentIds.toTypedArray())
            .update()
    }

    fun findCursor(name: String): String? =
        jdbc.sql("SELECT value FROM job_cursor WHERE name = :name")
            .param("name", name)
            .query(String::class.java)
            .optional()
            .orElse(null)

    fun saveCursor(name: String, value: String, now: Instant) {
        jdbc.sql(
            """
            INSERT INTO job_cursor (name, value, updated_at) VALUES (:name, :value, :now)
            ON CONFLICT (name) DO UPDATE SET value = EXCLUDED.value, updated_at = EXCLUDED.updated_at
            """,
        )
            .param("name", name)
            .param("value", value)
            .param("now", now.toDb())
            .update()
    }

    private fun ResultSet.storedComponent() = StoredComponent(
        id = getLong("id"),
        type = getString("type"),
        ecosystem = getString("ecosystem"),
        fullName = getString("full_name"),
        version = getString("version"),
    )

    private companion object {
        const val STORED_COMPONENT_COLUMNS = "id, type, ecosystem, full_name, version"
    }
}
