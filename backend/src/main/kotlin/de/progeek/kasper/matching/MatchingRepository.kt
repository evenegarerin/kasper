package de.progeek.kasper.matching

import de.progeek.kasper.common.getInstant
import de.progeek.kasper.common.toDb
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant
import java.time.LocalDate

data class StoredTechnology(
    val id: Long,
    val kind: String,
    val ecosystem: String,
    val name: String,
    val version: String,
)

/** Persistence for advisories, technology matches, EOL state and job cursors. */
@Repository
class MatchingRepository(private val jdbc: JdbcClient) {

    fun findTechnologies(ids: Collection<Long>): List<StoredTechnology> {
        if (ids.isEmpty()) return emptyList()
        return jdbc.sql("SELECT id, kind, ecosystem, name, version FROM technology WHERE id IN (:ids) ORDER BY id")
            .param("ids", ids)
            .query { rs, _ ->
                StoredTechnology(rs.getLong("id"), rs.getString("kind"), rs.getString("ecosystem"), rs.getString("name"), rs.getString("version"))
            }
            .list()
    }

    fun findCheckedIds(ids: Collection<Long>): Set<Long> {
        if (ids.isEmpty()) return emptySet()
        return jdbc.sql("SELECT id FROM technology WHERE id IN (:ids) AND last_checked_at IS NOT NULL")
            .param("ids", ids)
            .query(Long::class.javaObjectType)
            .list()
            .filterNotNull()
            .toSet()
    }

    /** Ids of OSV-matchable technologies (OSV ecosystem, known version) with one of the [names] in [ecosystem]. */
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
            OsvNameFolding.EXACT -> "name"
            OsvNameFolding.LOWERCASE -> "lower(name)"
            OsvNameFolding.PEP_503 -> "regexp_replace(lower(name), '[-_.]+', '-', 'g')"
        }
        return "SELECT id FROM technology WHERE ecosystem = :ecosystem AND $nameKey IN (:names) AND version <> '' ORDER BY id"
    }

    /** OSV-matchable technologies never checked or last checked before [before], least recently checked first. */
    fun findStaleMatchableIds(before: Instant, limit: Int): List<Long> =
        jdbc.sql(
            """
            SELECT id FROM technology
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
        jdbc.sql("SELECT DISTINCT ecosystem FROM technology WHERE ecosystem IN (:ecosystems) ORDER BY ecosystem")
            .param("ecosystems", OsvEcosystems.ALL)
            .query(String::class.java)
            .list().filterNotNull()

    fun findAdvisoryModifiedAt(ids: Collection<String>): Map<String, Instant> {
        if (ids.isEmpty()) return emptyMap()
        return jdbc.sql("SELECT id, modified_at FROM advisory WHERE id IN (:ids)")
            .param("ids", ids)
            .query { rs, _ -> rs.getString("id") to rs.getInstant("modified_at") }
            .list()
            .toMap()
    }

    fun findAdvisoryRaw(ids: Collection<String>): Map<String, String> {
        if (ids.isEmpty()) return emptyMap()
        return jdbc.sql("SELECT id, raw::text AS raw FROM advisory WHERE id IN (:ids)")
            .param("ids", ids)
            .query { rs, _ -> rs.getString("id") to rs.getString("raw") }
            .list()
            .toMap()
    }

    /** Inserts or updates an advisory; an older record never overwrites a newer one. */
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

    /** Links a technology to an advisory; true if the pair is new. */
    fun linkAdvisory(technologyId: Long, advisoryId: String, now: Instant): Boolean =
        jdbc.sql(
            """
            INSERT INTO technology_advisory (technology_id, advisory_id, first_seen_at) VALUES (:technologyId, :advisoryId, :now)
            ON CONFLICT DO NOTHING
            RETURNING technology_id
            """,
        )
            .param("technologyId", technologyId)
            .param("advisoryId", advisoryId)
            .param("now", now.toDb())
            .query(Long::class.javaObjectType)
            .optional()
            .isPresent

    fun unlinkAdvisoriesExcept(technologyId: Long, keptAdvisoryIds: Collection<String>): Int =
        if (keptAdvisoryIds.isEmpty()) {
            jdbc.sql("DELETE FROM technology_advisory WHERE technology_id = :technologyId")
                .param("technologyId", technologyId)
                .update()
        } else {
            jdbc.sql("DELETE FROM technology_advisory WHERE technology_id = :technologyId AND advisory_id NOT IN (:kept)")
                .param("technologyId", technologyId)
                .param("kept", keptAdvisoryIds)
                .update()
        }

    fun markChecked(ids: Collection<Long>, now: Instant) {
        if (ids.isEmpty()) return
        jdbc.sql("UPDATE technology SET last_checked_at = :now WHERE id IN (:ids)")
            .param("now", now.toDb())
            .param("ids", ids)
            .update()
    }

    fun findTechnologiesAfter(afterId: Long, limit: Int): List<StoredTechnology> =
        jdbc.sql("SELECT id, kind, ecosystem, name, version FROM technology WHERE id > :afterId ORDER BY id LIMIT :limit")
            .param("afterId", afterId)
            .param("limit", limit)
            .query { rs, _ ->
                StoredTechnology(rs.getLong("id"), rs.getString("kind"), rs.getString("ecosystem"), rs.getString("name"), rs.getString("version"))
            }
            .list()

    /** Upserts the EOL state of a technology and returns the previous `is_eol` (null if there was no row). */
    fun upsertEol(technologyId: Long, product: String, cycle: String, eolDate: LocalDate?, isEol: Boolean, now: Instant): Boolean? =
        jdbc.sql(
            """
            WITH previous AS (SELECT is_eol FROM technology_eol WHERE technology_id = :technologyId)
            INSERT INTO technology_eol (technology_id, product, cycle, eol_date, is_eol, checked_at)
            VALUES (:technologyId, :product, :cycle, CAST(:eolDate AS date), :isEol, :now)
            ON CONFLICT (technology_id) DO UPDATE SET
                product = EXCLUDED.product, cycle = EXCLUDED.cycle, eol_date = EXCLUDED.eol_date,
                is_eol = EXCLUDED.is_eol, checked_at = EXCLUDED.checked_at
            RETURNING (SELECT is_eol FROM previous) AS previous_eol
            """,
        )
            .param("technologyId", technologyId)
            .param("product", product)
            .param("cycle", cycle)
            .param("eolDate", eolDate)
            .param("isEol", isEol)
            .param("now", now.toDb())
            .query { rs, _ -> rs.getObject("previous_eol") as Boolean? }
            .list() // exactly one row; single() would reject the null "no previous row" value
            .firstOrNull()

    fun deleteEol(technologyIds: Collection<Long>) {
        if (technologyIds.isEmpty()) return
        jdbc.sql("DELETE FROM technology_eol WHERE technology_id IN (:ids)")
            .param("ids", technologyIds)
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
}
