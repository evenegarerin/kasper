package de.progeek.kasper.matching

import de.progeek.kasper.ingest.ScanIngestedEvent
import de.progeek.kasper.notification.NotificationMode
import de.progeek.kasper.notification.OutboxMailer
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScanIngestedListenerIntegrationTest : TechnologyGraphTest() {

    @Autowired
    lateinit var mailer: OutboxMailer

    private data class Fixture(
        val user: TestUser,
        val repositoryId: Long,
        val branchId: Long,
        val vulnerable: Long,
        val clean: Long,
        val eolRuntime: Long,
        val advisoryId: String,
    )

    private fun fixture(mode: NotificationMode?): Fixture {
        val user = createUser()
        val repositoryId = createRepository(user.id, "github.com/acme/${unique("web")}")
        val branchId = createBranch(repositoryId, "main")
        val name = unique("pkg")
        val vulnerable = npm(name, "1.0.0")
        val clean = npm(unique("clean"), "1.0.0")
        val eolRuntime = technology("runtime", "runtime", "python", "2.7.${Random.nextInt(1_000_000, 9_999_999)}")
        use(branchId, vulnerable, clean, eolRuntime)
        if (mode != null) setMode(user.id, null, mode)

        val advisoryId = "GHSA-${unique("l")}"
        serveQueryBatch { pkg, _ -> if (pkg == name) listOf(advisoryId to "2026-06-01T00:00:00Z") else emptyList() }
        serveVulns(mapOf(advisoryId to vulnJson(advisoryId, name, severity = "HIGH")))
        stub.on("GET", "/eol/python.json") { stub.json("""[{"cycle":"3.12","eol":"2028-10-31"},{"cycle":"2.7","eol":"2020-01-01"}]""") }
        return Fixture(user, repositoryId, branchId, vulnerable, clean, eolRuntime, advisoryId)
    }

    private fun ingest(fixture: Fixture, newTechnologies: List<Long>) {
        val scanId = createScan(fixture.branchId)
        publishIngested(ScanIngestedEvent(scanId, fixture.branchId, fixture.user.id, newTechnologies))
    }

    private fun isEol(technologyId: Long): Boolean? =
        jdbc.sql("SELECT is_eol FROM technology_eol WHERE technology_id = :t")
            .param("t", technologyId)
            .query(Boolean::class.javaObjectType)
            .list()
            .firstOrNull()

    @Test
    fun `ingest matches silently and queues nothing for an already vulnerable or end-of-life technology`() {
        val f = fixture(mode = null)
        ingest(f, listOf(f.vulnerable, f.clean, f.eolRuntime))

        awaitUntil { lastCheckedAt(f.vulnerable) != null && lastCheckedAt(f.clean) != null && isEol(f.eolRuntime) != null }
        assertEquals(listOf(f.advisoryId), advisoryLinks(f.vulnerable))
        assertEquals(true, isEol(f.eolRuntime))
        assertEquals(0, assertStable { notificationsOf(f.user.id).size })

        mailer.sendPending()
        mailer.sendDailyWarnings()
        assertTrue(mailSender.messagesTo(f.user.email).isEmpty())
    }

    @Test
    fun `ingest sends nothing on repeated pushes either`() {
        val f = fixture(NotificationMode.ON)
        ingest(f, listOf(f.vulnerable, f.clean, f.eolRuntime))
        awaitUntil { lastCheckedAt(f.vulnerable) != null && isEol(f.eolRuntime) != null }
        ingest(f, emptyList())
        assertEquals(0, assertStable { notificationsOf(f.user.id).size })
        assertTrue(mailSender.messagesTo(f.user.email).isEmpty())
    }

    @Test
    fun `OFF still matches at ingest`() {
        val f = fixture(NotificationMode.OFF)
        ingest(f, listOf(f.vulnerable, f.clean, f.eolRuntime))
        awaitUntil { advisoryLinks(f.vulnerable).isNotEmpty() }
        assertEquals(0, assertStable { notificationsOf(f.user.id).size })
    }
}
