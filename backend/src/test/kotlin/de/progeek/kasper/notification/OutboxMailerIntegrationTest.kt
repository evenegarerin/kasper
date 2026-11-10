package de.progeek.kasper.notification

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

    /** A [HookVersionService] whose advertised hook comes from [dir] and `kasper.hook-version` = [version]. */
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

    private fun report(repositoryId: Long, branchId: Long, findings: List<Finding>) = ScanReportPayload(
        scanId = 7,
        repositoryId = repositoryId,
        repoName = "acme/shop",
        branchId = branchId,
        branchName = "main",
        commit = "0123456789abcdef",
        technologyCount = 42,
        findings = findings,
    )

    private fun html(email: String, index: Int = -1): String {
        val messages = mailSender.messagesTo(email)
        val message = if (index < 0) messages.last() else messages[index]
        return message.content as String
    }

    @Test
    fun `sends scan reports and groups alerts per user into one mail`() {
        val user = createUser()
        outbox.enqueue(
            user.id,
            NotificationKind.SCAN_REPORT,
            report(11, 21, listOf(Finding(technologyRef("lodash"), listOf(AdvisoryRef("GHSA-1", "HIGH", "Bad", null)), null))),
        )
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
        outbox.enqueue(user.id, NotificationKind.DIGEST_ITEM, DigestItemPayload(alerts = listOf(vulnerabilityItem(11, 21, "acme/shop", "GHSA-d"))))

        mailer.sendPending()

        val messages = mailSender.messagesTo(user.email)
        assertEquals(2, messages.size)
        val reportMail = messages.single { it.subject.startsWith("Kasper scan report") }
        assertEquals("Kasper scan report: acme/shop (main) - 1 affected technology", reportMail.subject)
        val reportHtml = reportMail.content as String
        assertContains(reportHtml, "GHSA-1")
        assertContains(reportHtml, "$baseUrl/app/repos/11?branch=21")
        assertContains(reportHtml, "$baseUrl/app/settings")
        assertContains(reportHtml, "0123456789ab")

        val alertMail = messages.single { it.subject.startsWith("Kasper alert") }
        assertEquals("Kasper alert: 3 new findings in your repositories", alertMail.subject)
        val alertHtml = alertMail.content as String
        listOf("GHSA-a", "GHSA-b", "acme/shop", "acme/api", "nodejs 16", "Sep 11, 2023", "CRITICAL").forEach { assertContains(alertHtml, it) }
        assertContains(alertHtml, "$baseUrl/app/repos/11?branch=21")
        assertContains(alertHtml, "$baseUrl/app/repos/12?branch=22")
        assertContains(alertHtml, "$baseUrl/app/settings")

        val rows = notificationsOf(user.id)
        assertTrue(rows.filter { it.kind != NotificationKind.DIGEST_ITEM }.all { it.sent })
        assertFalse(rows.single { it.kind == NotificationKind.DIGEST_ITEM }.sent, "digest items wait for the digest job")

        mailer.sendPending()
        assertEquals(2, mailSender.messagesTo(user.email).size, "sent rows are not sent again")
    }

    @Test
    fun `failed deliveries are retried and given up after five attempts`() {
        // An address the mail layer rejects makes MailService throw MailDeliveryException.
        val user = createUser("unterminated <${unique("bad")}@example.com")
        outbox.enqueue(user.id, NotificationKind.ALERT, AlertPayload(listOf(vulnerabilityItem(1, 2, "acme/x", "GHSA-r"))))

        repeat(4) { attempt ->
            mailer.sendPending()
            val row = notificationsOf(user.id).single()
            assertEquals(attempt + 1, row.attempts)
            assertFalse(row.sent)
        }
        mailer.sendPending()
        val row = notificationsOf(user.id).single()
        assertEquals(OutboxMailer.MAX_ATTEMPTS, row.attempts)
        assertTrue(row.sent, "given up after the fifth failed attempt")
    }

    @Test
    fun `digest job sends one mail per user with all digest items`() {
        val user = createUser()
        outbox.enqueue(
            user.id,
            NotificationKind.DIGEST_ITEM,
            DigestItemPayload(scanReport = report(31, 41, listOf(Finding(technologyRef("express"), emptyList(), EolRef("nodejs", "14", null))))),
        )
        outbox.enqueue(user.id, NotificationKind.DIGEST_ITEM, DigestItemPayload(alerts = listOf(vulnerabilityItem(32, 42, "acme/digest", "GHSA-dg"))))
        outbox.enqueue(user.id, NotificationKind.DIGEST_ITEM, DigestItemPayload(scanReport = report(33, 43, emptyList())))

        mailer.sendDigests()

        val message = mailSender.messagesTo(user.email).single()
        assertEquals("Kasper daily digest", message.subject)
        val html = message.content as String
        listOf("express", "nodejs 14", "GHSA-dg", "acme/digest", "All previously reported findings are resolved").forEach { assertContains(html, it) }
        assertContains(html, "$baseUrl/app/repos/31?branch=41")
        assertContains(html, "$baseUrl/app/repos/32?branch=42")
        assertContains(html, "$baseUrl/app/settings")
        assertTrue(notificationsOf(user.id).all { it.sent })

        mailer.sendDigests()
        assertEquals(1, mailSender.messagesTo(user.email).size)
    }

    @Test
    fun `hook update notice is sent once per version to users with an outdated hook`() {
        val dir: Path = Files.createTempDirectory("kasper-hooks")
        listOf("v1", "v3", "v4").forEach { dir.resolve(it).createDirectories().resolve("script.sh").createFile() }
        dir.resolve("v5").createDirectories() // a version directory without script.sh
        dir.resolve("v6.sh").createFile() // a stray file in the old flat layout
        // The configured (advertised) version counts, not the highest version in the hook directory.
        assertEquals(3, hookVersionsFor(dir, "v3").advertisedVersion())
        assertEquals(null, hookVersionsFor(dir, "v5").advertisedVersion(), "not advertised without its script.sh")
        assertEquals(null, hookVersionsFor(dir, "v6").advertisedVersion(), "a flat v6.sh is not a released version")
        assertEquals(null, hookVersionsFor(dir, "v7").advertisedVersion(), "not advertised while its script is missing")

        val outdated = createUser()
        val outdatedBranch = createBranch(createRepository(outdated.id))
        createScan(outdatedBranch, "v3-0123abc", java.time.Instant.now().minusSeconds(3600))
        createScan(outdatedBranch, "v2-89abcde") // most recent scan decides
        val current = createUser()
        createScan(createBranch(createRepository(current.id)), "v3-0123abc")
        val developer = createUser()
        createScan(createBranch(createRepository(developer.id)), "dev")

        hookVersions.notifyOutdatedUsers(3)
        hookVersions.notifyOutdatedUsers(3)

        assertEquals(listOf(NotificationKind.HOOK_UPDATE), notificationsOf(outdated.id).map { it.kind })
        assertEquals(3, notificationsOf(outdated.id).single().payload.path("version").asInt())
        assertEquals(emptyList(), notificationsOf(current.id))
        assertEquals(emptyList(), notificationsOf(developer.id))

        mailer.sendPending()
        val message = mailSender.messagesTo(outdated.email).single()
        assertEquals("Kasper: pre-push hook v3 is available", message.subject)
        assertContains(html(outdated.email), "$baseUrl/app/settings")
        assertTrue(mailSender.messagesTo(current.email).isEmpty())
    }
}
