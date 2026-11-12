package de.progeek.kasper.matching

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.databind.JsonNode
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class OsvJobsFeedFailureIntegrationTest : TechnologyGraphTest() {

    @Autowired
    lateinit var jobs: OsvJobs

    private val unavailable = ExternalApiStub.Response(503, """{"error":"unavailable"}""")

    private fun cursor(): String? =
        jdbc.sql("SELECT value FROM job_cursor WHERE name = 'osv:crates.io'").query(String::class.java).list().firstOrNull()

    private fun startCursorAt(value: String) {
        jdbc.sql(
            """
            INSERT INTO job_cursor (name, value, updated_at) VALUES ('osv:crates.io', :value, now())
            ON CONFLICT (name) DO UPDATE SET value = EXCLUDED.value, updated_at = EXCLUDED.updated_at
            """,
        ).param("value", value).update()
    }

    private fun serveFeed(vararg lines: String) {
        stub.on("GET", "/osv-feed/crates.io/modified_id.csv") {
            ExternalApiStub.Response(200, lines.joinToString("\n", postfix = "\n"), "text/csv")
        }
    }

    private fun alertedAdvisories(user: TestUser): List<String> =
        notificationsOf(user.id).flatMap { notification ->
            notification.payload.path("items").values().map { item: JsonNode -> item.path("advisory").path("id").asString() }
        }

    @Test
    fun `an advisory that still fails after the retries is skipped and picked up by the next run`() {
        val crate = unique("crate")
        val technologyId = technology("package", "crates.io", crate, "1.0.0")
        val user = createUser()
        use(createBranch(createRepository(user.id)), technologyId)
        markChecked(technologyId)
        val before = "RUSTSEC-${unique("before")}"
        val failing = "RUSTSEC-${unique("failing")}"
        val after = "RUSTSEC-${unique("after")}"
        startCursorAt("2026-11-01T00:00:00Z")
        serveFeed("2026-11-06T00:00:00Z,$after", "2026-11-05T00:00:00Z,$failing", "2026-11-04T00:00:00Z,$before")
        serveVulns(
            mapOf(
                before to vulnJson(before, crate, ecosystem = "crates.io"),
                after to vulnJson(after, crate, ecosystem = "crates.io"),
            ),
        )
        stub.on("GET", "/osv/v1/vulns/$failing") { unavailable }
        serveQueryBatch { pkg, _ ->
            if (pkg == crate) listOf(before to "2026-11-04T00:00:00Z", after to "2026-11-06T00:00:00Z") else emptyList()
        }

        jobs.processFeed("crates.io")

        assertEquals(4, requestsTo("GET", "/osv/v1/vulns/$failing").size)
        assertEquals(listOf(after, before).sorted(), advisoryLinks(technologyId))
        assertEquals(listOf(after, before).sorted(), alertedAdvisories(user).sorted())
        assertEquals("2026-11-04T00:00:00Z", cursor())

        serveVulns(mapOf(failing to vulnJson(failing, crate, ecosystem = "crates.io")))
        serveQueryBatch { pkg, _ ->
            if (pkg == crate) {
                listOf(before to "2026-11-04T00:00:00Z", failing to "2026-11-05T00:00:00Z", after to "2026-11-06T00:00:00Z")
            } else {
                emptyList()
            }
        }

        jobs.processFeed("crates.io")

        assertEquals(listOf(after, before, failing).sorted(), advisoryLinks(technologyId))
        assertEquals(listOf(after, before, failing).sorted(), alertedAdvisories(user).sorted())
        assertEquals("2026-11-06T00:00:00Z", cursor())
    }

    @Test
    fun `an unavailable OSV API stops fetching after the circuit opens and keeps the cursor`() {
        val ids = List(5) { "RUSTSEC-${unique("down$it")}" }
        startCursorAt("2026-11-01T00:00:00Z")
        serveFeed(*ids.mapIndexed { index, id -> "2026-11-0${index + 2}T00:00:00Z,$id" }.toTypedArray())
        ids.forEach { id -> stub.on("GET", "/osv/v1/vulns/$id") { unavailable } }

        jobs.processFeed("crates.io")

        assertEquals(listOf(4, 4, 4, 0, 0), ids.map { requestsTo("GET", "/osv/v1/vulns/$it").size })
        assertEquals("2026-11-01T00:00:00Z", cursor())
    }

    @Test
    fun `a recheck that still fails leaves the technologies stale for the next run`() {
        val technologyId = npm(unique("stale"), "1.0.0")
        val checkedAt = Instant.now().minus(Duration.ofDays(8))
        markChecked(technologyId, at = checkedAt)
        stub.on("POST", "/osv/v1/querybatch") { unavailable }

        jobs.recheckStaleTechnologies(100_000)

        assertEquals(checkedAt.epochSecond, assertNotNull(lastCheckedAt(technologyId)).toEpochSecond())

        stub.reset()
        feedCircuits.closeAll()

        jobs.recheckStaleTechnologies(100_000)

        assertTrue(assertNotNull(lastCheckedAt(technologyId)).toInstant() > checkedAt.plus(Duration.ofDays(1)))
    }
}
