package de.progeek.kasper.matching

import de.progeek.kasper.config.KasperProperties
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.time.format.DateTimeParseException

/** OSV package ecosystems Kasper matches. Ingest writes these exact names into `technology.ecosystem`. */
object OsvEcosystems {
    const val GITHUB_ACTIONS = "GitHub Actions"

    val ALL: Set<String> = setOf("npm", "Maven", "PyPI", "Go", "crates.io", "Packagist", "RubyGems", "NuGet", "SwiftURL", "Pub", GITHUB_ACTIONS)

    private val PYPI_NAME_SEPARATORS = Regex("[-_.]+")
    private val GITHUB_URL_PREFIX = Regex("^https?://github\\.com/", RegexOption.IGNORE_CASE)

    private val QUERY_NAME_ALIASES: Map<Pair<String, String>, String> = mapOf(
        ("Packagist" to "magento/product-community-edition") to "magento/community-edition",
        ("SwiftURL" to "github.com/marmelroy/zip") to "github.com/marmelroy/Zip",
        ("SwiftURL" to "github.com/migueldeicaza/swiftterm") to "github.com/migueldeicaza/SwiftTerm",
        ("SwiftURL" to "github.com/sparkle-project/sparkle") to "github.com/sparkle-project/Sparkle",
        ("SwiftURL" to "github.com/weichsel/zipfoundation") to "github.com/weichsel/ZIPFoundation",
        (GITHUB_ACTIONS to "azure/setup-kubectl") to "Azure/setup-kubectl",
        (GITHUB_ACTIONS to "boldestdungeon/steam-workshop-deploy") to "BoldestDungeon/steam-workshop-deploy",
        (GITHUB_ACTIONS to "ozi-project/publish") to "OZI-Project/publish",
        (GITHUB_ACTIONS to "rageagainstthepixel/setup-steamcmd") to "RageAgainstThePixel/setup-steamcmd",
        (GITHUB_ACTIONS to "shadd0wtaka/zen-ai-pentest") to "SHAdd0WTAka/Zen-Ai-Pentest",
        (GITHUB_ACTIONS to "sonarsource/sonarqube-scan-action") to "SonarSource/sonarqube-scan-action",
        (GITHUB_ACTIONS to "tiryoh/actions-mkdocs") to "Tiryoh/actions-mkdocs",
    )

    private val LOWERCASE_QUERY_ECOSYSTEMS = setOf("Packagist", "Pub", GITHUB_ACTIONS)

    fun nameFolding(ecosystem: String): OsvNameFolding = when (ecosystem) {
        "PyPI" -> OsvNameFolding.PEP_503
        "Packagist", "NuGet", "SwiftURL", "Pub", GITHUB_ACTIONS -> OsvNameFolding.LOWERCASE
        else -> OsvNameFolding.EXACT
    }

    fun foldName(ecosystem: String, name: String): String = when (nameFolding(ecosystem)) {
        OsvNameFolding.PEP_503 -> normalizePypiName(name)
        OsvNameFolding.LOWERCASE -> name.lowercase()
        OsvNameFolding.EXACT -> name
    }

    fun normalizePypiName(name: String): String = name.lowercase().replace(PYPI_NAME_SEPARATORS, "-")

    fun queryName(ecosystem: String, name: String): String =
        QUERY_NAME_ALIASES[ecosystem to foldName(ecosystem, name)]
            ?: if (ecosystem in LOWERCASE_QUERY_ECOSYSTEMS) name.lowercase() else name

    fun storedNamesQueriedAs(ecosystem: String, osvName: String): List<String> {
        val folded = foldName(ecosystem, osvName)
        return QUERY_NAME_ALIASES.filter { (stored, alias) -> stored.first == ecosystem && foldName(ecosystem, alias) == folded }
            .map { (stored, _) -> stored.second }
    }

    fun storedNameCandidates(ecosystem: String, osvName: String): List<String> =
        (listOf(osvName) + storedNamesQueriedAs(ecosystem, osvName) + listOfNotNull(actionRepository(ecosystem, osvName))).distinct()

    fun affectsStoredName(ecosystem: String, osvName: String, storedName: String): Boolean =
        storedNameCandidates(ecosystem, osvName).any { sameName(ecosystem, it, storedName) }

    private fun actionRepository(ecosystem: String, osvName: String): String? {
        if (ecosystem != GITHUB_ACTIONS) return null
        val segments = osvName.replaceFirst(GITHUB_URL_PREFIX, "").split('/')
        return if (segments.size >= 2 && segments[0].isNotEmpty() && segments[1].isNotEmpty()) "${segments[0]}/${segments[1]}" else null
    }

    fun sameName(ecosystem: String, left: String, right: String?): Boolean =
        right != null && foldName(ecosystem, queryName(ecosystem, left)) == foldName(ecosystem, queryName(ecosystem, right))
}

enum class OsvNameFolding { EXACT, LOWERCASE, PEP_503 }

data class OsvQuery(val ecosystem: String, val name: String, val version: String?)

/** A vulnerability reference from `querybatch` (only id and modification time). */
data class OsvVulnRef(val id: String, val modified: Instant?)

/** A line of `<ecosystem>/modified_id.csv`. */
data class OsvFeedEntry(val modified: Instant, val id: String)

/**
 * Thin adapter for the OSV.dev API (`kasper.osv.base-url`) and the GCS vulnerability export
 * (`kasper.osv.feed-base-url`). Timeouts come from `spring.http.clients.*`.
 */
@Component
class OsvClient(
    builder: RestClient.Builder,
    properties: KasperProperties,
    private val jsonMapper: JsonMapper,
) {
    private val api = builder.clone().baseUrl(properties.osv.baseUrl.trimEnd('/')).build()
    private val feed = builder.clone().baseUrl(properties.osv.feedBaseUrl.trimEnd('/')).build()

    /**
     * Runs `POST /v1/querybatch` for all [queries] (at most [MAX_BATCH] per request), following each query's
     * `next_page_token`. Returns the vulnerability references per query, in query order.
     */
    fun queryBatch(queries: List<OsvQuery>): List<List<OsvVulnRef>> {
        val results = List(queries.size) { mutableListOf<OsvVulnRef>() }
        queries.indices.chunked(MAX_BATCH).forEach { chunk ->
            var pending: List<Pair<Int, String?>> = chunk.map { it to null }
            var pages = 0
            while (pending.isNotEmpty()) {
                check(pages++ < MAX_PAGES) { "OSV querybatch returned more than $MAX_PAGES pages" }
                val body = mapOf(
                    "queries" to pending.map { (index, pageToken) ->
                        val query = queries[index]
                        buildMap {
                            put("package", mapOf("ecosystem" to query.ecosystem, "name" to query.name))
                            if (query.version != null) put("version", query.version)
                            if (pageToken != null) put("page_token", pageToken)
                        }
                    },
                )
                val response = api.post()
                    .uri("/v1/querybatch")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(jsonMapper.writeValueAsString(body))
                    .retrieve()
                    .body(String::class.java)
                    ?: throw RestClientException("Empty OSV querybatch response")
                val resultNodes = jsonMapper.readTree(response).path("results")
                val next = mutableListOf<Pair<Int, String?>>()
                pending.forEachIndexed { position, (index, _) ->
                    val result = resultNodes.path(position)
                    result.path("vulns").forEach { vuln ->
                        val id = vuln.path("id").textOrNull() ?: return@forEach
                        results[index] += OsvVulnRef(id, parseInstantOrNull(vuln.path("modified").textOrNull()))
                    }
                    result.path("next_page_token").textOrNull()?.takeIf { it.isNotBlank() }?.let { next += index to it }
                }
                pending = next
            }
        }
        return results
    }

    /** `GET /v1/vulns/{id}`; null if OSV doesn't know the id (404). */
    fun fetchVulnerability(id: String): JsonNode? {
        val body = try {
            api.get().uri("/v1/vulns/{id}", id).accept(MediaType.APPLICATION_JSON).retrieve().body(String::class.java)
        } catch (ex: HttpClientErrorException.NotFound) {
            null
        } ?: return null
        return jsonMapper.readTree(body)
    }

    /**
     * Streams `{feed}/{ecosystem}/modified_id.csv` and returns the entries modified after [after].
     *
     * The real feed is ordered newest first (verified 2026-11-05). Reading stops early at the first entry not newer
     * than [after] once at least one newer entry was seen and the order has been non-increasing so far; if any
     * out-of-order line shows up, the whole file is read so either ordering yields the same result.
     * Also returns the newest timestamp seen. With [after] = null (first run) no entries are collected and the
     * whole file is scanned for its newest timestamp.
     */
    fun modifiedSince(ecosystem: String, after: Instant?): OsvFeedChanges =
        feed.get().uri("/{ecosystem}/modified_id.csv", ecosystem).exchange { _, response ->
            if (!response.statusCode.is2xxSuccessful) {
                throw RestClientException("OSV feed for $ecosystem returned ${response.statusCode.value()}")
            }
            val entries = mutableListOf<OsvFeedEntry>()
            var newest: Instant? = null
            var previous: Instant? = null
            var descending = true
            var sawNewer = false
            response.body.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    val entry = parseFeedLine(line) ?: continue
                    if (previous != null && entry.modified > previous) descending = false
                    previous = entry.modified
                    if (newest == null || entry.modified > newest) newest = entry.modified
                    if (after == null) continue // first run: only the newest timestamp is needed
                    if (entry.modified > after) {
                        entries += entry
                        sawNewer = true
                    } else if (descending && sawNewer) {
                        break
                    }
                }
            }
            OsvFeedChanges(entries, newest)
        }

    private fun parseFeedLine(line: String): OsvFeedEntry? {
        val comma = line.indexOf(',')
        if (comma <= 0) return null
        val modified = parseInstantOrNull(line.substring(0, comma).trim()) ?: return null
        val id = line.substring(comma + 1).trim().takeIf { it.isNotEmpty() } ?: return null
        return OsvFeedEntry(modified, id)
    }

    companion object {
        const val MAX_BATCH = 1000
        private const val MAX_PAGES = 100
    }
}

data class OsvFeedChanges(val entries: List<OsvFeedEntry>, val newest: Instant?)

internal fun parseInstantOrNull(value: String?): Instant? =
    value?.let {
        try {
            Instant.parse(it)
        } catch (ex: DateTimeParseException) {
            null
        }
    }

internal fun JsonNode.textOrNull(): String? = when {
    isString -> stringValue()
    isNumber -> asString()
    else -> null
}
