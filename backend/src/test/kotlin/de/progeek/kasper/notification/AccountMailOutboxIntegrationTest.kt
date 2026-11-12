package de.progeek.kasper.notification

import de.progeek.kasper.IntegrationTest
import de.progeek.kasper.MutableClock
import de.progeek.kasper.SmtpFailures
import de.progeek.kasper.auth.PasswordResetService
import de.progeek.kasper.config.KasperProperties
import de.progeek.kasper.htmlBody
import de.progeek.kasper.mail.MailService
import de.progeek.kasper.user.EmailVerificationService
import de.progeek.kasper.user.UserService
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.ApplicationContext
import org.springframework.core.task.TaskExecutor
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.web.servlet.post
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.time.Instant
import java.time.OffsetDateTime
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccountMailOutboxIntegrationTest : IntegrationTest() {

    @Autowired
    lateinit var jdbc: JdbcClient

    @Autowired
    lateinit var mailer: OutboxMailer

    @Autowired
    lateinit var notifications: NotificationRepository

    @Autowired
    lateinit var mailService: MailService

    @Autowired
    lateinit var userService: UserService

    @Autowired
    lateinit var emailVerification: EmailVerificationService

    @Autowired
    lateinit var passwordReset: PasswordResetService

    @Autowired
    lateinit var jsonMapper: JsonMapper

    @Autowired
    lateinit var properties: KasperProperties

    @Autowired
    lateinit var applicationContext: ApplicationContext

    private data class Row(
        val id: Long,
        val kind: String,
        val userEmailId: Long,
        val attempts: Int,
        val sent: Boolean,
        val failed: Boolean,
        val nextAttemptAt: Instant?,
    )

    private fun rowsTo(email: String): List<Row> =
        jdbc.sql(
            """
            SELECT n.id, n.kind, (n.payload ->> 'userEmailId')::bigint AS user_email_id, n.attempts,
                   n.sent_at IS NOT NULL AS sent, n.failed_at IS NOT NULL AS failed, n.next_attempt_at
            FROM notification n JOIN user_email e ON e.id = (n.payload ->> 'userEmailId')::bigint
            WHERE n.kind IN ('email_verification', 'password_reset') AND e.email = :email
            ORDER BY n.id
            """,
        )
            .param("email", email)
            .query { rs, _ ->
                Row(
                    id = rs.getLong("id"),
                    kind = rs.getString("kind"),
                    userEmailId = rs.getLong("user_email_id"),
                    attempts = rs.getInt("attempts"),
                    sent = rs.getBoolean("sent"),
                    failed = rs.getBoolean("failed"),
                    nextAttemptAt = rs.getObject("next_attempt_at", OffsetDateTime::class.java)?.toInstant(),
                )
            }
            .list()
            .filterNotNull()

    private fun mailerWith(testClock: Clock) =
        OutboxMailer(notifications, mailService, userService, emailVerification, passwordReset, jsonMapper, properties, testClock)

    private fun requestReset(email: String) {
        mockMvc.post("/api/auth/password-reset/request") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email"}"""
        }.andExpect { status { isNoContent() } }
    }

    private fun addEmail(session: MockHttpSession, email: String) {
        mockMvc.post("/api/me/emails") {
            this.session = session
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email"}"""
        }.andExpect { status { isCreated() } }
    }

    @Test
    fun `registration only enqueues the verification mail and the outbox delivers it after the request`() {
        val email = uniqueEmail()
        deliveryExecutor.deferring = true

        register(email)

        assertEquals(0, mailSender.attemptsTo(email), "the request does not talk to the mail server")
        val queued = rowsTo(email).single()
        assertEquals(NotificationKind.EMAIL_VERIFICATION, queued.kind)
        assertFalse(queued.sent || queued.failed)
        assertTrue(assertNotNull(queued.nextAttemptAt).isAfter(Instant.now()), "leased to the immediate delivery")

        mailer.sendPending()
        assertEquals(0, mailSender.attemptsTo(email), "the outbox job leaves leased rows to the immediate delivery")

        assertEquals(1, deliveryExecutor.runDeferred())
        assertTrue(rowsTo(email).single().sent)
        assertEquals("Verify your email address for Kasper", mailSender.lastMessageTo(email).subject)
        verifyFromMail(email)
        login(email)
    }

    @Test
    fun `registering a new and an existing address both return without contacting the mail server`() {
        val existing = uniqueEmail()
        register(existing)
        verifyFromMail(existing)
        val attemptsBefore = mailSender.attemptsTo(existing)
        val fresh = uniqueEmail()
        deliveryExecutor.deferring = true

        register(existing, "another long password")
        register(fresh)

        assertEquals(attemptsBefore, mailSender.attemptsTo(existing))
        assertEquals(0, mailSender.attemptsTo(fresh))
        assertEquals(1, deliveryExecutor.pendingTasks(), "only the new account gets a verification mail")
        deliveryExecutor.runDeferred()
        assertEquals(attemptsBefore, mailSender.attemptsTo(existing))
        assertEquals(1, mailSender.messagesTo(fresh).size)
    }

    @Test
    fun `password reset requests for known and unknown addresses both return without contacting the mail server`() {
        val known = uniqueEmail()
        register(known)
        verifyFromMail(known)
        val mailsBefore = mailSender.messagesTo(known).size
        val unknown = uniqueEmail()
        deliveryExecutor.deferring = true

        requestReset(unknown)
        requestReset(known)

        assertEquals(0, mailSender.attemptsTo(unknown))
        assertEquals(mailsBefore, mailSender.messagesTo(known).size)
        assertEquals(NotificationKind.PASSWORD_RESET, rowsTo(known).last().kind)
        assertEquals(1, deliveryExecutor.runDeferred())

        val mail = mailSender.lastMessageTo(known)
        assertEquals("Reset your Kasper password", mail.subject)
        assertContains(mail.htmlBody(), "http://localhost:5173/reset-password/confirm?token=")
        assertTrue(rowsTo(known).last().sent)
        mockMvc.post("/api/auth/password-reset/confirm") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"token":"${mailSender.lastTokenSentTo(known)}","password":"a brand new password"}"""
        }.andExpect { status { isNoContent() } }
        login(known, "a brand new password")
    }

    @Test
    fun `the add-email verification mail goes through the outbox`() {
        val session = registerVerifiedAndLogin()
        val extra = uniqueEmail()
        deliveryExecutor.deferring = true

        addEmail(session, extra)

        assertEquals(0, mailSender.attemptsTo(extra))
        assertEquals(NotificationKind.EMAIL_VERIFICATION, rowsTo(extra).single().kind)
        deliveryExecutor.runDeferred()
        verifyFromMail(extra)
    }

    @Test
    fun `a verification mail that fails during an SMTP outage is delivered by the outbox job later`() {
        val email = uniqueEmail()
        mailSender.failFor(email) { SmtpFailures.connectionRefused() }

        register(email)

        val failed = rowsTo(email).single()
        assertEquals(1, failed.attempts)
        assertFalse(failed.sent || failed.failed)
        assertTrue(mailSender.messagesTo(email).isEmpty())

        mailSender.stopFailingFor(email)
        val testClock = MutableClock(Instant.now().plus(OutboxMailer.retryDelay(1)).plusSeconds(1))
        mailerWith(testClock).sendPending()

        assertTrue(rowsTo(email).single().sent)
        verifyFromMail(email)
    }

    @Test
    fun `a verification mail rejected by the mail server is not retried`() {
        val email = uniqueEmail()
        mailSender.failFor(email) { SmtpFailures.recipientRejected(email, 550) }

        register(email)

        val row = rowsTo(email).single()
        assertTrue(row.failed && !row.sent)
        assertEquals(1, mailSender.attemptsTo(email))
        mailSender.stopFailingFor(email)
    }

    @Test
    fun `a queued verification mail is dropped once the address no longer awaits verification`() {
        val email = uniqueEmail()
        deliveryExecutor.deferring = true
        register(email)
        val row = rowsTo(email).single()
        jdbc.sql("UPDATE user_email SET verified_at = now() WHERE id = :id").param("id", row.userEmailId).update()

        deliveryExecutor.runDeferred()

        val dropped = rowsTo(email).single()
        assertTrue(dropped.failed && !dropped.sent)
        assertEquals(0, mailSender.attemptsTo(email))
    }

    @Test
    fun `a queued mail of a deleted account is gone with the account`() {
        val email = uniqueEmail()
        deliveryExecutor.deferring = true
        register(email)
        val userId = assertNotNull(userService.findEmail(email)).userId
        userService.deleteUser(userId)

        deliveryExecutor.runDeferred()

        assertNull(userService.findEmail(email))
        assertEquals(0, mailSender.attemptsTo(email))
        val leftovers = jdbc.sql("SELECT count(*) FROM notification WHERE user_id = :id").param("id", userId)
            .query(Long::class.javaObjectType).single()
        assertEquals(0L, leftovers)
    }

    @Test
    fun `the production delivery executor runs deliveries on the application task executor, off the calling thread`() {
        val taskExecutor = applicationContext.getBean("applicationTaskExecutor", TaskExecutor::class.java)
        val executor = OutboxDeliveryConfig().outboxDeliveryExecutor(taskExecutor)
        val ran = CompletableFuture<Thread>()

        executor.execute { ran.complete(Thread.currentThread()) }

        assertNotEquals(Thread.currentThread(), ran.get(10, TimeUnit.SECONDS))
    }
}
