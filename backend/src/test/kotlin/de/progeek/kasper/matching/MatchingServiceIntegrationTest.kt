package de.progeek.kasper.matching

import de.progeek.kasper.notification.NewAdvisoryMatch
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.OffsetDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MatchingServiceIntegrationTest : TechnologyGraphTest() {

    @Autowired
    lateinit var matching: MatchingService

    private data class AdvisoryRow(
        val source: String,
        val ecosystem: String,
        val packageName: String,
        val summary: String,
        val severity: String?,
        val url: String?,
        val modifiedAt: OffsetDateTime,
        val rawId: String,
    )

    private fun advisory(id: String): AdvisoryRow =
        jdbc.sql("SELECT source, ecosystem, package, summary, severity, url, modified_at, raw->>'id' AS raw_id FROM advisory WHERE id = :id")
            .param("id", id)
            .query { rs, _ ->
                AdvisoryRow(
                    rs.getString("source"), rs.getString("ecosystem"), rs.getString("package"), rs.getString("summary"),
                    rs.getString("severity"), rs.getString("url"), rs.getObject("modified_at", OffsetDateTime::class.java),
                    rs.getString("raw_id"),
                )
            }
            .single()

    @Test
    fun `matches technologies, follows pagination and upserts advisories`() {
        val name = unique("left-pad")
        val vulnerable = npm(name, "1.0.0")
        val safe = npm(name, "2.0.0")
        val noVersion = npm(name, "")
        val runtime = technology("runtime", "runtime", "nodejs", "20.${System.nanoTime() % 100000}.0")
        val ghsa = "GHSA-${unique("a")}"
        val pysec = "OSV-${unique("b")}"

        // Page 1 returns one vuln and a token; page 2 (requested with that token) returns the second.
        stub.on("POST", "/osv/v1/querybatch") { request ->
            val queries = jsonMapper.readTree(request.body).path("queries")
            val results = queries.joinToString(",") { query ->
                val version = query.path("version").asString()
                val token = query.path("page_token").asString("")
                when {
                    version != "1.0.0" -> "{}"
                    token.isEmpty() -> """{"vulns":[{"id":"$ghsa","modified":"2026-01-01T00:00:00Z"}],"next_page_token":"page-2"}"""
                    token == "page-2" -> """{"vulns":[{"id":"$pysec","modified":"2026-02-01T00:00:00Z"}]}"""
                    else -> error("unexpected token $token")
                }
            }
            stub.json("""{"results":[$results]}""")
        }
        serveVulns(
            mapOf(
                ghsa to vulnJson(ghsa, name, severity = "moderate", extraAffected = listOf("other-$name")),
                pysec to vulnJson(pysec, name, modified = "2026-02-01T00:00:00Z", severity = null),
            ),
        )

        val matches = matching.matchTechnologies(listOf(vulnerable, safe, noVersion, runtime))

        assertEquals(setOf(NewAdvisoryMatch(vulnerable, ghsa), NewAdvisoryMatch(vulnerable, pysec)), matches.toSet())
        assertEquals(listOf(ghsa, pysec).sorted(), advisoryLinks(vulnerable))
        assertEquals(emptyList(), advisoryLinks(safe))

        val batches = requestsTo("POST", "/osv/v1/querybatch").filter { name in it.body }
        assertEquals(2, batches.size)
        val firstQueries = jsonMapper.readTree(batches[0].body).path("queries")
        assertEquals(2, firstQueries.size(), "only technologies with an OSV ecosystem and a version are queried")
        assertEquals("npm", firstQueries[0].path("package").path("ecosystem").asString())
        val secondQueries = jsonMapper.readTree(batches[1].body).path("queries")
        assertEquals(1, secondQueries.size())
        assertEquals("page-2", secondQueries[0].path("page_token").asString())

        val stored = advisory(ghsa)
        assertEquals("GHSA", stored.source)
        assertEquals("npm", stored.ecosystem)
        assertEquals(name, stored.packageName)
        assertEquals("Summary of $ghsa", stored.summary)
        assertEquals("MODERATE", stored.severity)
        assertEquals("https://example.test/advisory/$ghsa", stored.url)
        assertEquals(ghsa, stored.rawId)
        assertEquals("OSV", advisory(pysec).source)
        assertEquals(null, advisory(pysec).severity)

        assertNotNull(lastCheckedAt(vulnerable))
        assertNotNull(lastCheckedAt(safe))
    }

    @Test
    fun `details are fetched only for unknown or modified advisories`() {
        val name = unique("lib")
        val first = npm(name, "1.0.0")
        val ghsa = "GHSA-${unique("c")}"
        var modified = "2026-03-01T00:00:00Z"
        serveQueryBatch { pkg, _ -> if (pkg == name) listOf(ghsa to modified) else emptyList() }
        stub.on("GET", "/osv/v1/vulns/$ghsa") { stub.json(vulnJson(ghsa, name, modified = modified, summary = "v-$modified")) }

        assertEquals(1, matching.matchTechnologies(listOf(first)).size)
        assertEquals(1, requestsTo("GET", "/osv/v1/vulns/$ghsa").size)

        // Known and unchanged: no detail fetch, no new pair.
        val second = npm(name, "1.0.1")
        assertEquals(listOf(NewAdvisoryMatch(second, ghsa)), matching.matchTechnologies(listOf(first, second)))
        assertEquals(1, requestsTo("GET", "/osv/v1/vulns/$ghsa").size)

        // Modified upstream: fetched again and updated.
        modified = "2026-04-01T00:00:00Z"
        assertEquals(emptyList(), matching.matchTechnologies(listOf(first)))
        assertEquals(2, requestsTo("GET", "/osv/v1/vulns/$ghsa").size)
        assertEquals("v-2026-04-01T00:00:00Z", advisory(ghsa).summary)
    }

    @Test
    fun `splits more than 1000 queries into several batches`() {
        val name = unique("bulk")
        val ids = jdbc.sql(
            """
            INSERT INTO technology (kind, ecosystem, name, version)
            SELECT 'package', 'npm', :name, '1.0.' || g FROM generate_series(1, 1001) g
            RETURNING id
            """,
        ).param("name", name).query(Long::class.javaObjectType).list().filterNotNull()

        matching.matchTechnologies(ids)

        val sizes = requestsTo("POST", "/osv/v1/querybatch").filter { name in it.body }.map { jsonMapper.readTree(it.body).path("queries").size() }
        assertEquals(listOf(1000, 1), sizes)
        assertTrue(ids.all { lastCheckedAt(it) != null })
    }
}
