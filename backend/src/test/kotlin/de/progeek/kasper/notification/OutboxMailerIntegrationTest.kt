package de.progeek.kasper.notification

import de.progeek.kasper.htmlBody
import de.progeek.kasper.config.KasperProperties
import de.progeek.kasper.hook.HookInfoService
import de.progeek.kasper.matching.TechnologyGraphTest
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Clock
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createFile
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OutboxMailerIntegrationTest : TechnologyGraphTest() {

    @Autowired
    lateinit var outbox: NotificationOutbox

    @Autowired
    lateinit var mailer: OutboxMailer

    @Autowired
    lateinit var hookVersions: HookVersionService

    @Autowired
    lateinit var hookUpdateNotices: HookUpdateNoticeRepository

    @Autowired
    lateinit var properties: KasperProperties

    @Autowired
    lateinit var clock: Clock

    private fun hookVersionsFor(dir: Path, version: String) = HookVersionService(
        hookUpdateNotices,
        outbox,
        HookInfoService(properties.copy(hookDir = dir, hookVersion = version, hookSha256 = null)),
        transactionTemplate,
        clock,
    )

    private val baseUrl = "http://localhost:5173"

    private fun technologyRef(name: String) = TechnologyRef(1, "package", "npm", name, "1.0.0")

    private fun vulnerabilityItem(repositoryId: Long, branchId: Long, repoName: String, advisoryId: String) = AlertItem(
        type = AlertItem.VULNERABILITY,
        repositoryId = repositoryId,
        repoName = repoName,
        branchId = branchId,
        branchName = "main",
        technology = technologyRef("lodash"),
        advisory = AdvisoryRef(advisoryId, "CRITICAL", "Prototype pollution in $advisoryId", "https://example.test/$advisoryId"),
    )

    private fun html(email: String, index: Int = -1): String {
        val messages = mailSender.messagesTo(email)
        val message = if (index < 0) messages.last() else messages[index]
        return message.htmlBody()
    }

    @Test
    fun `the daily run sends all pending warnings of a user in one mail and the outbox job leaves them alone`() {
        val user = createUser()
        outbox.enqueue(user.id, NotificationKind.ALERT, AlertPayload(listOf(vulnerabilityItem(11, 21, "acme/shop", "GHSA-a"))))
        outbox.enqueue(
            user.id,
            NotificationKind.ALERT,
            AlertPayload(
                listOf(
                    vulnerabilityItem(12, 22, "acme/api", "GHSA-b"),
                    AlertItem(
                        type = AlertItem.EOL, repositoryId = 12, repoName = "acme/api", branchId = 22, branchName = "main",
                        technology = TechnologyRef(2, "runtime", "runtime", "nodejs", "16.20.0"),
                        eol = EolRef("nodejs", "16", "2023-09-11"),
                    ),
                ),
            ),
        )

        mailer.sendPending()
        assertTrue(mailSender.messagesTo(user.email).isEmpty())
        assertTrue(notificationsOf(user.id).none { it.sent })

        mailer.sendDailyWarnings()

        val message = mailSender.messagesTo(user.email).single()
        assertEquals("Kasper warning: 3 new findings in your repositories", message.subject)
        val html = message.htmlBody()
        listOf("GHSA-a", "GHSA-b", "acme/shop", "acme/api", "nodejs 16", "Sep 11, 2023", "CRITICAL").forEach { assertContains(html, it) }
        assertContains(html, "$baseUrl/app/repos/11?branch=21")
        assertContains(html, "$baseUrl/app/repos/12?branch=22")
        assertContains(html, "$baseUrl/app/settings")
        assertTrue(notificationsOf(user.id).all { it.sent })

        mailer.sendDailyWarnings()
        mailer.sendPending()
        assertEquals(1, mailSender.messagesTo(user.email).size, "sent rows are not sent again")
    }

    @Test
    fun `failed warnings are retried by the outbox job and given up after five attempts`() {
        val user = createUser("unterminated <${unique("bad")}@example.com")
        outbox.enqueue(user.id, NotificationKind.ALERT, AlertPayload(listOf(vulnerabilityItem(1, 2, "acme/x", "GHSA-r"))))

        mailer.sendDailyWarnings()
        assertEquals(1, notificationsOf(user.id).single().attempts)
        repeat(3) { attempt ->
            mailer.sendPending()
            val row = notificationsOf(user.id).single()
            assertEquals(attempt + 2, row.attempts)
            assertFalse(row.sent)
        }
        mailer.sendPending()
        val row = notificationsOf(user.id).single()
        assertEquals(OutboxMailer.MAX_ATTEMPTS, row.attempts)
        assertTrue(row.sent, "given up after the fifth failed attempt")
    }

    @Test
    fun `hook update notice is sent once per version to users with an outdated hook`() {
        val dir: Path = Files.createTempDirectory("kasper-hooks")
        listOf("v1", "v3", "v4").forEach { dir.resolve(it).createDirectories().resolve("script.sh").createFile() }
        dir.resolve("v5").createDirectories()
        dir.resolve("v6.sh").createFile()
        assertEquals(3, hookVersionsFor(dir, "v3").advertisedVersion())
        assertEquals(null, hookVersionsFor(dir, "v5").advertisedVersion(), "not advertised without its script.sh")
        assertEquals(null, hookVersionsFor(dir, "v6").advertisedVersion(), "a flat v6.sh is not a released version")
        assertEquals(null, hookVersionsFor(dir, "v7").advertisedVersion(), "not advertised while its script is missing")

        val outdated = createUser()
        val outdatedBranch = createBranch(createRepository(outdated.id))
        createScan(outdatedBranch, "hook-v3", java.time.Instant.now().minusSeconds(3600))
        createScan(outdatedBranch, "hook-v2")
        val current = createUser()
        createScan(createBranch(createRepository(current.id)), "hook-v3")
        val newer = createUser()
        createScan(createBranch(createRepository(newer.id)), "hook-v4")
        val unknown = createUser()
        createScan(createBranch(createRepository(unknown.id)), "1.0.0")

        hookVersions.notifyOutdatedUsers(3)
        hookVersions.notifyOutdatedUsers(3)

        assertEquals(listOf(NotificationKind.HOOK_UPDATE), notificationsOf(outdated.id).map { it.kind })
        assertEquals(3, notificationsOf(outdated.id).single().payload.path("version").asInt())
        assertEquals(emptyList(), notificationsOf(current.id))
        assertEquals(emptyList(), notificationsOf(newer.id))
        assertEquals(emptyList(), notificationsOf(unknown.id))

        mailer.sendPending()
        val message = mailSender.messagesTo(outdated.email).single()
        assertEquals("Kasper: pre-push hook v3 is available", message.subject)
        assertContains(html(outdated.email), "$baseUrl/app/settings")
        assertTrue(mailSender.messagesTo(current.email).isEmpty())
    }

    @Test
    fun `a user on hook-v1 is notified only once v2 is the latest version`() {
        val user = createUser()
        createScan(createBranch(createRepository(user.id)), "hook-v1")

        hookVersions.notifyOutdatedUsers(1)
        assertEquals(emptyList(), notificationsOf(user.id))

        hookVersions.notifyOutdatedUsers(2)
        assertEquals(listOf(NotificationKind.HOOK_UPDATE), notificationsOf(user.id).map { it.kind })
        assertEquals(2, notificationsOf(user.id).single().payload.path("version").asInt())

        mailer.sendPending()
        assertEquals("Kasper: pre-push hook v2 is available", mailSender.messagesTo(user.email).single().subject)
    }

    @Test
    fun `scanner versions outside the hook-v format are never treated as outdated`() {
        assertEquals(1, HookVersionService.hookVersionOf("hook-v1"))
        assertEquals(12, HookVersionService.hookVersionOf("hook-v12"))
        listOf("1.0.0", "v1-test", "dev", "hook-v", "hook-vx", "hook-v1-dirty", "Hook-v1", "").forEach { version ->
            assertEquals(null, HookVersionService.hookVersionOf(version), version)
            assertFalse(HookVersionService.isOlderThan(version, 2), version)
        }
        assertTrue(HookVersionService.isOlderThan("hook-v1", 2))
        assertFalse(HookVersionService.isOlderThan("hook-v2", 2))
        assertFalse(HookVersionService.isOlderThan("hook-v3", 2))
    }
}
