package de.progeek.kasper.notification

import de.progeek.kasper.htmlBody
import de.progeek.kasper.config.KasperProperties
import de.progeek.kasper.hook.HookInfoService
import de.progeek.kasper.matching.TechnologyGraphTest
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import de.progeek.kasper.mail.MailService
import de.progeek.kasper.SmtpFailures
import de.progeek.kasper.auth.PasswordResetService
import de.progeek.kasper.user.EmailVerificationService
import de.progeek.kasper.user.UserService
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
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
    lateinit var notificationSettings: NotificationSettingsService

    @Autowired
    lateinit var clock: Clock

    private fun hookVersionsFor(dir: Path, version: String) = HookVersionService(
        hookUpdateNotices,
        outbox,
        notificationSettings,
        HookInfoService(properties.copy(hookDir = dir, hookVersion = version, hookSha256 = null)),
        transactionTemplate,
        clock,
    )

    @Autowired
    lateinit var notifications: NotificationRepository

    @Autowired
    lateinit var mailService: MailService

    @Autowired
    lateinit var userService: UserService

    private class MutableClock(private var now: Instant) : Clock() {
        fun advance(duration: Duration) {
            now = now.plus(duration)
        }

        override fun instant(): Instant = now

        override fun getZone(): ZoneId = ZoneOffset.UTC

        override fun withZone(zone: ZoneId): Clock = this
    }

    @Autowired
    lateinit var emailVerification: EmailVerificationService

    @Autowired
    lateinit var passwordReset: PasswordResetService

    private fun mailerWith(testClock: Clock) =
        OutboxMailer(notifications, mailService, userService, emailVerification, passwordReset, jsonMapper, properties, testClock)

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
    fun `transiently failing warnings keep their backoff and are given up only after five attempts and the retry period`() {
        val testClock = MutableClock(clock.instant())
        val mailer = mailerWith(testClock)
        val user = createUser()
        mailSender.failFor(user.email) { SmtpFailures.recipientRejected(user.email, 452) }
        outbox.enqueue(user.id, NotificationKind.ALERT, AlertPayload(listOf(vulnerabilityItem(1, 2, "acme/x", "GHSA-r"))))

        mailer.sendDailyWarnings()
        assertEquals(1, notificationsOf(user.id).single().attempts)
        OutboxMailer.RETRY_DELAYS.forEachIndexed { index, delay ->
            testClock.advance(delay.minusSeconds(1))
            mailer.sendPending()
            assertEquals(index + 1, notificationsOf(user.id).single().attempts, "not retried before its backoff of $delay")

            testClock.advance(Duration.ofSeconds(1))
            mailer.sendPending()
            val row = notificationsOf(user.id).single()
            assertEquals(index + 2, row.attempts, "retried once its backoff of $delay has passed")
            assertFalse(row.failed, "a transient failure within the retry period is retried")
            assertFalse(row.sent)
        }
        assertEquals(OutboxMailer.MAX_ATTEMPTS, notificationsOf(user.id).single().attempts)

        testClock.advance(OutboxMailer.RETRY_PERIOD)
        mailer.sendPending()
        val row = notificationsOf(user.id).single()
        assertEquals(OutboxMailer.MAX_ATTEMPTS + 1, row.attempts)
        assertTrue(row.failed, "given up once five attempts failed and the retry period has passed")
        assertFalse(row.sent, "a given-up notification is failed, not sent")

        testClock.advance(Duration.ofDays(1))
        mailer.sendPending()
        mailer.sendDailyWarnings()
        assertEquals(OutboxMailer.MAX_ATTEMPTS + 1, notificationsOf(user.id).single().attempts, "failed rows are never picked up again")
        mailSender.stopFailingFor(user.email)
    }

    @Test
    fun `an SMTP outage of several hours does not lose mail`() {
        val testClock = MutableClock(clock.instant())
        val mailer = mailerWith(testClock)
        val user = createUser()
        mailSender.failFor(user.email) { SmtpFailures.connectionRefused() }
        val id = outbox.enqueue(user.id, NotificationKind.HOOK_UPDATE, HookUpdatePayload(4))

        repeat(10) {
            mailer.sendPending()
            assertFalse(notificationsOf(user.id).single().failed, "attempt ${it + 1} during the outage")
            testClock.advance(OutboxMailer.retryDelay(it + 1))
        }
        assertEquals(10, notificationsOf(user.id).single().attempts)

        mailSender.stopFailingFor(user.email)
        mailer.sendPending()
        assertTrue(notificationsOf(user.id).single { it.id == id }.sent)
        assertEquals("Kasper: pre-push hook v4 is available", mailSender.messagesTo(user.email).single().subject)
    }

    @Test
    fun `permanently rejected mails are marked failed after the first attempt`() {
        val rejectedRecipient = createUser()
        val rejectedMessage = createUser()
        val malformed = createUser("unterminated <${unique("bad")}@example.com")
        mailSender.failFor(rejectedRecipient.email) { SmtpFailures.recipientRejected(rejectedRecipient.email, 550) }
        mailSender.failFor(rejectedMessage.email) { SmtpFailures.messageRejected(554) }
        val users = listOf(rejectedRecipient, rejectedMessage, malformed)
        users.forEach { outbox.enqueue(it.id, NotificationKind.ALERT, AlertPayload(listOf(vulnerabilityItem(1, 2, "acme/p", "GHSA-x")))) }

        mailer.sendDailyWarnings()

        users.forEach { user ->
            val row = notificationsOf(user.id).single()
            assertTrue(row.failed && !row.sent, "${user.email}: $row")
            assertEquals(1, row.attempts)
        }
        mailer.sendPending()
        mailer.sendDailyWarnings()
        assertEquals(1, mailSender.attemptsTo(rejectedRecipient.email), "never retried")
        assertEquals(1, mailSender.attemptsTo(rejectedMessage.email), "never retried")
        users.forEach { mailSender.stopFailingFor(it.email) }
    }

    @Test
    fun `once the mail server is unavailable the rest of the run is postponed without contacting it`() {
        val first = createUser()
        val second = createUser()
        mailSender.failFor(first.email) { SmtpFailures.readTimeout() }
        outbox.enqueue(first.id, NotificationKind.ALERT, AlertPayload(listOf(vulnerabilityItem(1, 2, "acme/a", "GHSA-1"))))
        outbox.enqueue(second.id, NotificationKind.ALERT, AlertPayload(listOf(vulnerabilityItem(1, 2, "acme/b", "GHSA-2"))))

        mailer.sendDailyWarnings()

        assertEquals(1, mailSender.attemptsTo(first.email))
        assertEquals(0, mailSender.attemptsTo(second.email), "not contacted after the server was found unavailable")
        listOf(first, second).forEach { user ->
            val row = notificationsOf(user.id).single()
            assertEquals(1, row.attempts)
            assertFalse(row.failed || row.sent)
        }
        mailSender.stopFailingFor(first.email)
    }

    @Test
    fun `notifications of a user without a primary email are marked failed, not sent`() {
        val user = createUser()
        outbox.enqueue(user.id, NotificationKind.ALERT, AlertPayload(listOf(vulnerabilityItem(1, 2, "acme/y", "GHSA-p"))))
        outbox.enqueue(user.id, NotificationKind.HOOK_UPDATE, HookUpdatePayload(7))
        jdbc.sql("UPDATE user_email SET is_primary = false WHERE user_id = :userId").param("userId", user.id).update()

        mailer.sendPending()
        mailer.sendDailyWarnings()

        val rows = notificationsOf(user.id)
        assertEquals(2, rows.size)
        assertTrue(rows.all { it.failed && !it.sent }, rows.toString())
        assertTrue(rows.all { it.attempts == 0 })

        mailer.sendPending()
        mailer.sendDailyWarnings()
        assertTrue(mailSender.messagesTo(user.email).isEmpty())
    }

    @Test
    fun `a failed hook update mail waits for its backoff and is delivered on the next due run`() {
        val testClock = MutableClock(clock.instant())
        val mailer = mailerWith(testClock)
        val user = createUser()
        val id = outbox.enqueue(user.id, NotificationKind.HOOK_UPDATE, HookUpdatePayload(9))
        mailSender.failFor(user.email) { SmtpFailures.authenticationFailed() }

        mailer.sendPending()
        assertEquals(1, notificationsOf(user.id).single().attempts)

        mailSender.stopFailingFor(user.email)
        testClock.advance(OutboxMailer.retryDelay(1).minusSeconds(1))
        mailer.sendPending()
        assertTrue(mailSender.messagesTo(user.email).isEmpty(), "not retried before the backoff")
        assertFalse(notificationsOf(user.id).single().sent)

        testClock.advance(Duration.ofSeconds(1))
        mailer.sendPending()
        assertEquals("Kasper: pre-push hook v9 is available", mailSender.messagesTo(user.email).single().subject)
        assertTrue(notificationsOf(user.id).single { it.id == id }.sent)
    }

    @Test
    fun `retry delays grow with each failed attempt and stay at the longest delay`() {
        assertEquals(Duration.ofMinutes(1), OutboxMailer.retryDelay(1))
        assertEquals(Duration.ofMinutes(5), OutboxMailer.retryDelay(2))
        assertEquals(Duration.ofMinutes(30), OutboxMailer.retryDelay(3))
        assertEquals(Duration.ofMinutes(120), OutboxMailer.retryDelay(4))
        assertEquals(Duration.ofMinutes(120), OutboxMailer.retryDelay(9))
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
