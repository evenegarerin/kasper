package de.progeek.kasper.matching

import de.progeek.kasper.htmlBody
import de.progeek.kasper.ingest.ScanIngestedEvent
import de.progeek.kasper.notification.NotificationKind
import de.progeek.kasper.notification.NotificationMode
import de.progeek.kasper.user.MailLanguage
import de.progeek.kasper.user.UserService
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.databind.JsonNode
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.random.Random
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DailyCheckJobIntegrationTest : TechnologyGraphTest() {

    @Autowired
    lateinit var dailyCheck: DailyCheckJob

    @Autowired
    lateinit var userService: UserService

    private val today = LocalDate.now(ZoneOffset.UTC)

    private data class Stack(val packageName: String, val pkg: Long, val runtime: Long, val advisoryId: String)

    private fun newStack(): Stack {
        val name = unique("daily")
        return Stack(
            packageName = name,
            pkg = npm(name, "1.0.0"),
            runtime = technology("runtime", "runtime", "nodejs", "16.${Random.nextInt(1_000_000, 9_999_999)}.0"),
            advisoryId = "GHSA-${unique("d")}",
        )
    }

    private fun pushedBranch(user: TestUser, stack: Stack): Long {
        val repositoryId = createRepository(user.id, "github.com/acme/${unique("daily")}")
        val branchId = createBranch(repositoryId, "main")
        use(branchId, stack.pkg, stack.runtime)
        return repositoryId
    }

    private fun serveNode(cycle16Eol: LocalDate) {
        stub.on("GET", "/eol/nodejs.json") {
            stub.json("""[{"cycle":"18","eol":"2025-04-30"},{"cycle":"16","eol":"$cycle16Eol","lts":true}]""")
        }
    }

    private fun serveAdvisory(stack: Stack) {
        serveQueryBatch { pkg, _ -> if (pkg == stack.packageName) listOf(stack.advisoryId to "2026-11-10T00:00:00Z") else emptyList() }
        serveVulns(mapOf(stack.advisoryId to vulnJson(stack.advisoryId, stack.packageName, severity = "HIGH")))
    }

    private fun serveNpmFeedWith(advisoryId: String) {
        jdbc.sql(
            """
            INSERT INTO job_cursor (name, value, updated_at) VALUES ('osv:npm', '2026-01-01T00:00:00Z', now())
            ON CONFLICT (name) DO UPDATE SET value = EXCLUDED.value, updated_at = EXCLUDED.updated_at
            """,
        ).update()
        stub.on("GET", "/osv-feed/npm/modified_id.csv") {
            ExternalApiStub.Response(200, "2026-11-10T00:00:00Z,$advisoryId\n", "text/csv")
        }
    }

    private fun eolState(technologyId: Long): Boolean? =
        jdbc.sql("SELECT is_eol FROM technology_eol WHERE technology_id = :t")
            .param("t", technologyId)
            .query(Boolean::class.javaObjectType)
            .list()
            .firstOrNull()

    private fun ingest(user: TestUser, stack: Stack) {
        val branchId = jdbc.sql(
            """
            SELECT bt.branch_id FROM branch_technology bt
            JOIN branch b ON b.id = bt.branch_id JOIN repository r ON r.id = b.repository_id
            WHERE r.user_id = :u AND bt.technology_id = :t LIMIT 1
            """,
        ).param("u", user.id).param("t", stack.pkg).query(Long::class.javaObjectType).single()
        publishIngested(ScanIngestedEvent(createScan(branchId), branchId, user.id, listOf(stack.pkg, stack.runtime)))
        awaitUntil { lastCheckedAt(stack.pkg) != null && eolState(stack.runtime) != null }
    }

    @Test
    fun `matches recorded at ingest are not reported as new by the daily run`() {
        val stack = newStack()
        val user = createUser()
        pushedBranch(user, stack)
        serveAdvisory(stack)
        serveNode(today.minusDays(10))
        ingest(user, stack)
        assertEquals(listOf(stack.advisoryId), advisoryLinks(stack.pkg))
        assertEquals(true, eolState(stack.runtime))

        serveNpmFeedWith(stack.advisoryId)
        dailyCheck.run()

        assertEquals(emptyList(), notificationsOf(user.id))
        assertTrue(mailSender.messagesTo(user.email).isEmpty())
    }

    @Test
    fun `a new advisory and a new end-of-life date found by the daily run produce exactly one combined mail`() {
        val stack = newStack()
        val user = createUser()
        val repositoryId = pushedBranch(user, stack)
        serveQueryBatch { _, _ -> emptyList() }
        serveNode(today.plusDays(30))
        ingest(user, stack)
        assertEquals(emptyList(), advisoryLinks(stack.pkg))
        assertEquals(false, eolState(stack.runtime))

        serveAdvisory(stack)
        serveNpmFeedWith(stack.advisoryId)
        serveNode(today.minusDays(1))
        dailyCheck.run()

        assertEquals(listOf(stack.advisoryId), advisoryLinks(stack.pkg))
        val message = mailSender.messagesTo(user.email).single()
        assertEquals("Kasper warning: 2 new findings in your repositories", message.subject)
        val html = message.htmlBody()
        assertContains(html, stack.advisoryId)
        assertContains(html, stack.packageName)
        assertContains(html, "Reached end of life: nodejs 16")
        assertContains(html, "/app/repos/$repositoryId?branch=")
        val rows = notificationsOf(user.id)
        assertTrue(rows.all { it.kind == NotificationKind.ALERT && it.sent })
        assertEquals(
            setOf("vulnerability", "eol"),
            rows.flatMap { row -> row.payload.path("items").values().map { n: JsonNode -> n.path("type").asString() } }.toSet(),
        )

        dailyCheck.run()
        assertEquals(1, mailSender.messagesTo(user.email).size)
    }

    @Test
    fun `OFF and per-repository overrides decide who gets the daily warning, in the user's language`() {
        val stack = newStack()
        val off = createUser()
        pushedBranch(off, stack)
        setMode(off.id, null, NotificationMode.OFF)
        val overriddenOff = createUser()
        val overriddenRepo = pushedBranch(overriddenOff, stack)
        setMode(overriddenOff.id, null, NotificationMode.ON)
        setMode(overriddenOff.id, overriddenRepo, NotificationMode.OFF)
        val optedIn = createUser()
        val optedInRepo = pushedBranch(optedIn, stack)
        setMode(optedIn.id, null, NotificationMode.OFF)
        setMode(optedIn.id, optedInRepo, NotificationMode.ON)
        userService.updateMailLanguage(optedIn.id, MailLanguage.DE)

        serveQueryBatch { _, _ -> emptyList() }
        serveNode(today.plusDays(30))
        ingest(optedIn, stack)

        serveAdvisory(stack)
        serveNpmFeedWith(stack.advisoryId)
        serveNode(today.minusDays(1))
        dailyCheck.run()

        assertEquals(emptyList(), notificationsOf(off.id))
        assertEquals(emptyList(), notificationsOf(overriddenOff.id))
        assertTrue(mailSender.messagesTo(off.email).isEmpty())
        assertTrue(mailSender.messagesTo(overriddenOff.email).isEmpty())
        val message = mailSender.messagesTo(optedIn.email).single()
        assertEquals("Kasper-Warnung: 2 neue Befunde in deinen Repositories", message.subject)
        assertContains(message.htmlBody(), "End of Life erreicht: nodejs 16")
    }
}
