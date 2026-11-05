package de.progeek.kasper.matching

import de.progeek.kasper.notification.NotificationKind
import de.progeek.kasper.notification.NotificationMode
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.random.Random
import kotlin.test.assertEquals

class EolServiceIntegrationTest : TechnologyGraphTest() {

    @Autowired
    lateinit var eolService: EolService

    private data class EolRow(val product: String, val cycle: String, val eolDate: LocalDate?, val isEol: Boolean)

    private fun eolRow(technologyId: Long): EolRow? =
        jdbc.sql("SELECT product, cycle, eol_date, is_eol FROM technology_eol WHERE technology_id = :t")
            .param("t", technologyId)
            .query { rs, _ -> EolRow(rs.getString("product"), rs.getString("cycle"), rs.getObject("eol_date", LocalDate::class.java), rs.getBoolean("is_eol")) }
            .optional().orElse(null)

    private fun serveNode(cycle16Eol: String) {
        stub.on("GET", "/eol/nodejs.json") {
            stub.json("""[{"cycle":"18","eol":"2025-04-30"},{"cycle":"16","eol":$cycle16Eol,"lts":true}]""")
        }
    }

    @Test
    fun `daily refresh alerts on the transition to end-of-life`() {
        val today = LocalDate.now(ZoneOffset.UTC)
        val patch = Random.nextInt(1_000_000, 9_999_999)
        val runtime = technology("runtime", "runtime", "nodejs", "16.$patch.0")
        val image = technology("container-image", "docker", "library/node", "16.$patch-alpine")
        val unknownImage = technology("container-image", "docker", "ghcr.io/acme/${unique("app")}", "1.0")
        val latestImage = technology("container-image", "docker", "node", "latest")

        val alice = createUser()
        val aliceRepo = createRepository(alice.id)
        use(createBranch(aliceRepo), runtime, unknownImage)
        val bob = createUser()
        val bobRepo = createRepository(bob.id)
        use(createBranch(bobRepo, "release"), image, latestImage)
        setMode(bob.id, null, NotificationMode.DAILY_DIGEST)

        // Not yet EOL: rows are stored, no alerts.
        serveNode("\"${today.plusDays(30)}\"")
        eolService.refreshAll()
        assertEquals(EolRow("nodejs", "16", today.plusDays(30), false), eolRow(runtime))
        assertEquals(EolRow("nodejs", "16", today.plusDays(30), false), eolRow(image))
        assertEquals(null, eolRow(unknownImage))
        assertEquals(null, eolRow(latestImage))
        assertEquals(emptyList(), notificationsOf(alice.id))

        // Now EOL: transition alerts (alert for FINDINGS_ONLY, digest item for DAILY_DIGEST).
        serveNode("\"${today.minusDays(1)}\"")
        eolService.refreshAll()
        assertEquals(true, eolRow(runtime)?.isEol)
        val alert = notificationsOf(alice.id).single()
        assertEquals(NotificationKind.ALERT, alert.kind)
        val item = alert.payload.path("items").single()
        assertEquals("eol", item.path("type").asString())
        assertEquals(runtime, item.path("technology").path("id").asLong())
        assertEquals("nodejs", item.path("eol").path("product").asString())
        assertEquals("16", item.path("eol").path("cycle").asString())
        assertEquals(today.minusDays(1).toString(), item.path("eol").path("eolDate").asString())

        val digest = notificationsOf(bob.id).single()
        assertEquals(NotificationKind.DIGEST_ITEM, digest.kind)
        assertEquals(image, digest.payload.path("alerts").single().path("technology").path("id").asLong())
        assertEquals("release", digest.payload.path("alerts").single().path("branchName").asString())

        // Still EOL on the next run: no repeated alert.
        eolService.refreshAll()
        assertEquals(1, notificationsOf(alice.id).size)
        assertEquals(1, notificationsOf(bob.id).size)
    }

    @Test
    fun `ingest-time check stores state for boolean eol without alerting`() {
        val runtime = technology("runtime", "runtime", "python", "2.7.${Random.nextInt(1_000_000, 9_999_999)}")
        val user = createUser()
        use(createBranch(createRepository(user.id)), runtime)
        stub.on("GET", "/eol/python.json") { stub.json("""[{"cycle":"3.12","eol":"2028-10-31"},{"cycle":"2.7","eol":true}]""") }

        assertEquals(listOf(runtime), eolService.checkTechnologies(listOf(runtime)))

        assertEquals(EolRow("python", "2.7", null, true), eolRow(runtime))
        assertEquals(emptyList(), notificationsOf(user.id))
    }
}
