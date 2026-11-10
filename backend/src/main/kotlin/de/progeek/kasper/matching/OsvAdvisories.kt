package de.progeek.kasper.matching

import tools.jackson.databind.JsonNode
import java.time.Instant

/** An `advisory` row derived from an OSV vulnerability record. */
data class AdvisoryRecord(
    val id: String,
    val source: String,
    val ecosystem: String,
    val packageName: String,
    val summary: String,
    val severity: String?,
    val url: String?,
    val modifiedAt: Instant,
    val rawJson: String,
)

/** Pure mapping of OSV vulnerability JSON (https://ossf.github.io/osv-schema/) to Kasper's advisory model. */
object OsvAdvisories {

    private const val SUMMARY_FALLBACK_LENGTH = 300
    private val SEVERITIES = setOf("CRITICAL", "HIGH", "MODERATE", "LOW")

    /**
     * Maps [vuln] to an advisory. `ecosystem`/`package` come from the affected entry matching
     * ([ecosystem], [packageName]), else the first entry of that ecosystem, else the first entry.
     */
    fun toRecord(vuln: JsonNode, rawJson: String, ecosystem: String, packageName: String?, now: Instant): AdvisoryRecord {
        val id = checkNotNull(vuln.path("id").textOrNull()) { "OSV vulnerability without id" }
        val packages = vuln.path("affected").mapNotNull { affected ->
            val pkg = affected.path("package")
            val eco = pkg.path("ecosystem").textOrNull()
            val name = pkg.path("name").textOrNull()
            if (eco != null && name != null) eco to name else null
        }
        val matched = packages.firstOrNull { (eco, name) -> eco.equals(ecosystem, ignoreCase = true) && OsvEcosystems.sameName(ecosystem, name, packageName) }
            ?: packages.firstOrNull { (eco, _) -> eco.equals(ecosystem, ignoreCase = true) }
            ?: packages.firstOrNull()
            ?: (ecosystem to packageName.orEmpty())
        val summary = vuln.path("summary").textOrNull()?.trim().orEmpty()
            .ifEmpty { vuln.path("details").textOrNull()?.trim().orEmpty().take(SUMMARY_FALLBACK_LENGTH) }
        val severity = vuln.path("database_specific").path("severity").textOrNull()?.trim()?.uppercase()
            ?.let { if (it == "MEDIUM") "MODERATE" else it }
            ?.takeIf { it in SEVERITIES }
        val url = vuln.path("references")
            .firstOrNull { it.path("type").textOrNull() == "ADVISORY" && it.path("url").textOrNull() != null }
            ?.path("url")?.textOrNull()
        return AdvisoryRecord(
            id = id,
            source = sourceOf(id),
            ecosystem = matched.first,
            packageName = matched.second,
            summary = summary,
            severity = severity,
            url = url,
            modifiedAt = parseInstantOrNull(vuln.path("modified").textOrNull()) ?: now,
            rawJson = rawJson,
        )
    }

    /** `GHSA`, `CVE`, `PYSEC`, `RUSTSEC`, `GO`, ... from the id prefix. */
    fun sourceOf(id: String): String = id.substringBefore('-', missingDelimiterValue = "OSV").uppercase().ifEmpty { "OSV" }

    /** Names of the affected packages of [vuln] in [ecosystem]. */
    fun affectedPackageNames(vuln: JsonNode, ecosystem: String): Set<String> =
        vuln.path("affected").mapNotNull { affected ->
            val pkg = affected.path("package")
            pkg.path("name").textOrNull()?.takeIf { pkg.path("ecosystem").textOrNull().equals(ecosystem, ignoreCase = true) }
        }.toSet()
}
