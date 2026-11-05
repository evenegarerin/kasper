package de.progeek.kasper.matching

import de.progeek.kasper.ingest.ScanIngestedEvent
import de.progeek.kasper.notification.NotificationKind
import de.progeek.kasper.notification.NotificationMode
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScanIngestedListenerIntegrationTest : TechnologyGraphTest() {

    private data class Fixture(
        val user: TestUser,
        val repositoryId: Long,
        val branchId: Long,
        val vulnerable: Long,
        val clean: Long,
        val eolRuntime: Long,
        val advisoryId: String,
    )

    /** A branch with a vulnerable package, a clean package and an EOL runtime, all new to Kasper. */
    private fun fixture(mode: NotificationMode?, perRepository: Boolean = true): Fixture {
        val user = createUser()
        val repositoryId = createRepository(user.id, "github.com/acme/${unique("web")}")
        val branchId = createBranch(repositoryId, "main")
        val name = unique("pkg")
        val vulnerable = npm(name, "1.0.0")
        val clean = npm(unique("clean"), "1.0.0")
        val eolRuntime = technology("runtime", "runtime", "python", "2.7.${Random.nextInt(1_000_000, 9_999_999)}")
        use(branchId, vulnerable, clean, eolRuntime)
        if (mode != null) setMode(user.id, if (perRepository) repositoryId else null, mode)

        val advisoryId = "GHSA-${unique("l")}"
        serveQueryBatch { pkg, _ -> if (pkg == name) listOf(advisoryId to "2026-06-01T00:00:00Z") else emptyList() }
        serveVulns(mapOf(advisoryId to vulnJson(advisoryId, name, severity = "HIGH")))
        stub.on("GET", "/eol/python.json") { stub.json("""[{"cycle":"3.12","eol":"2028-10-31"},{"cycle":"2.7","eol":"2020-01-01"}]""") }
        return Fixture(user, repositoryId, branchId, vulnerable, clean, eolRuntime, advisoryId)
    }

    private fun ingest(fixture: Fixture, newTechnologies: List<Long>): Long {
        val scanId = createScan(fixture.branchId)
        publishIngested(ScanIngestedEvent(scanId, fixture.branchId, fixture.user.id, newTechnologies))
        return scanId
    }

    private fun awaitMatched(vararg technologyIds: Long) = awaitUntil { technologyIds.all { lastCheckedAt(it) != null } }

    @Test
    fun `FINDINGS_ONLY reports new findings once and dedups by fingerprint`() {
        val f = fixture(mode = null) // no settings row: default FINDINGS_ONLY
        val scanId = ingest(f, listOf(f.vulnerable, f.clean, f.eolRuntime))
        awaitUntil { notificationsOf(f.user.id).isNotEmpty() }

        val report = notificationsOf(f.user.id).single()
        assertEquals(NotificationKind.SCAN_REPORT, report.kind)
        val payload = report.payload
        assertEquals(scanId, payload.path("scanId").asLong())
        assertEquals(f.repositoryId, payload.path("repositoryId").asLong())
        assertTrue(payload.path("repoName").asString().startsWith("acme/web-"))
        assertEquals("main", payload.path("branchName").asString())
        assertEquals("abcdef0123456789", payload.path("commit").asString())
        assertEquals(3, payload.path("technologyCount").asInt())
        val findings = payload.path("findings")
        assertEquals(setOf(f.vulnerable, f.eolRuntime), findings.values().map { node: JsonNode -> node.path("technology").path("id").asLong() }.toSet())
        val vulnerableFinding = findings.single { it.path("technology").path("id").asLong() == f.vulnerable }
        assertEquals(f.advisoryId, vulnerableFinding.path("advisories").single().path("id").asString())
        assertEquals("HIGH", vulnerableFinding.path("advisories").single().path("severity").asString())
        val eolFinding = findings.single { it.path("technology").path("id").asLong() == f.eolRuntime }
        assertEquals("2.7", eolFinding.path("eol").path("cycle").asString())

        // Same findings on the next push (with one more clean technology): no second report.
        val another = npm(unique("clean"), "3.0.0")
        use(f.branchId, another)
        ingest(f, listOf(another))
        awaitMatched(another)
        assertEquals(1, assertStable { notificationsOf(f.user.id).size })

        // A new finding changes the fingerprint: reported again.
        val name = unique("late")
        val lateVulnerable = npm(name, "0.1.0")
        use(f.branchId, lateVulnerable)
        val lateAdvisory = "GHSA-${unique("m")}"
        serveQueryBatch { pkg, _ -> if (pkg == name) listOf(lateAdvisory to "2026-06-01T00:00:00Z") else emptyList() }
        serveVulns(mapOf(lateAdvisory to vulnJson(lateAdvisory, name)))
        ingest(f, listOf(lateVulnerable))
        awaitUntil { notificationsOf(f.user.id).size == 2 }
        assertEquals(3, notificationsOf(f.user.id).last().payload.path("findings").size())
    }

    @Test
    fun `FINDINGS_ONLY without findings sends nothing`() {
        val f = fixture(NotificationMode.FINDINGS_ONLY)
        val clean = npm(unique("solo"), "1.0.0")
        val branchId = createBranch(f.repositoryId, "feature/clean")
        use(branchId, clean)
        val scanId = createScan(branchId)
        publishIngested(ScanIngestedEvent(scanId, branchId, f.user.id, listOf(clean)))
        awaitMatched(clean)
        assertEquals(0, assertStable { notificationsOf(f.user.id).size })
    }

    @Test
    fun `EVERY_SCAN reports every scan, also without changes`() {
        val f = fixture(NotificationMode.EVERY_SCAN)
        ingest(f, listOf(f.vulnerable, f.clean, f.eolRuntime))
        awaitUntil { notificationsOf(f.user.id).size == 1 }
        ingest(f, emptyList())
        awaitUntil { notificationsOf(f.user.id).size == 2 }
        assertEquals(listOf(NotificationKind.SCAN_REPORT, NotificationKind.SCAN_REPORT), notificationsOf(f.user.id).map { it.kind })
        assertEquals(2, notificationsOf(f.user.id).last().payload.path("findings").size())
    }

    @Test
    fun `DAILY_DIGEST queues a digest item when the fingerprint changes`() {
        val f = fixture(NotificationMode.DAILY_DIGEST, perRepository = false)
        ingest(f, listOf(f.vulnerable, f.clean, f.eolRuntime))
        awaitUntil { notificationsOf(f.user.id).isNotEmpty() }
        val item = notificationsOf(f.user.id).single()
        assertEquals(NotificationKind.DIGEST_ITEM, item.kind)
        assertEquals(2, item.payload.path("scanReport").path("findings").size())

        ingest(f, emptyList())
        assertEquals(1, assertStable(java.time.Duration.ofMillis(800)) { notificationsOf(f.user.id).size })
    }

    @Test
    fun `OFF sends nothing but still matches`() {
        val f = fixture(NotificationMode.OFF)
        ingest(f, listOf(f.vulnerable, f.clean, f.eolRuntime))
        awaitMatched(f.vulnerable, f.clean)
        awaitUntil { advisoryLinks(f.vulnerable).isNotEmpty() }
        assertEquals(0, assertStable { notificationsOf(f.user.id).size })
    }
}
