package de.progeek.kasper.mail

import de.progeek.kasper.matching.TechnologyGraphTest
import de.progeek.kasper.notification.AlertItem
import de.progeek.kasper.notification.AlertPayload
import de.progeek.kasper.notification.EolRef
import de.progeek.kasper.notification.HookUpdatePayload
import de.progeek.kasper.notification.NotificationKind
import de.progeek.kasper.notification.NotificationOutbox
import de.progeek.kasper.notification.OutboxMailer
import de.progeek.kasper.notification.TechnologyRef
import de.progeek.kasper.htmlBody
import de.progeek.kasper.textBody
import de.progeek.kasper.user.MailLanguage
import de.progeek.kasper.user.UserService
import jakarta.mail.internet.MimeMessage
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertNull

class MailHeadersIntegrationTest : TechnologyGraphTest() {

    @Autowired
    lateinit var outbox: NotificationOutbox

    @Autowired
    lateinit var mailer: OutboxMailer

    @Autowired
    lateinit var userService: UserService

    private val baseUrl = "http://localhost:5173"

    private fun MimeMessage.header(name: String): String? = getHeader(name, ",")

    private fun unsubscribeTokenOf(userId: Long): String =
        checkNotNull(
            jdbc.sql("SELECT unsubscribe_token FROM users WHERE id = :id").param("id", userId).query(String::class.java).list().firstOrNull(),
        ) { "user $userId has no unsubscribe token" }

    private fun enqueueBoth(userId: Long) {
        outbox.enqueue(
            userId,
            NotificationKind.ALERT,
            AlertPayload(
                listOf(
                    AlertItem(
                        type = AlertItem.EOL, repositoryId = 31, repoName = "acme/headers", branchId = 41, branchName = "main",
                        technology = TechnologyRef(3, "runtime", "runtime", "nodejs", "16.20.0"),
                        eol = EolRef("nodejs", "16", "2023-09-11"),
                    ),
                ),
            ),
        )
        outbox.enqueue(userId, NotificationKind.HOOK_UPDATE, HookUpdatePayload(2))
    }

    @Test
    fun `warning and hook update mails have one-click List-Unsubscribe headers and Auto-Submitted`() {
        val user = createUser()
        enqueueBoth(user.id)

        mailer.sendPending()
        mailer.sendDailyWarnings()

        val token = unsubscribeTokenOf(user.id)
        assertTrue(token.length >= 43, "the unsubscribe token is a random 256-bit value")
        val messages = mailSender.messagesTo(user.email)
        assertEquals(2, messages.size)
        messages.forEach { message ->
            assertEquals("<$baseUrl/api/unsubscribe/one-click?token=$token>", message.header("List-Unsubscribe"), message.subject)
            assertEquals("List-Unsubscribe=One-Click", message.header("List-Unsubscribe-Post"), message.subject)
            assertEquals("auto-generated", message.header("Auto-Submitted"), message.subject)
            assertNull(message.header("Reply-To"), "no Reply-To without MAIL_REPLY_TO")
        }
    }

    @Test
    fun `the unsubscribe token is stable across mails`() {
        val user = createUser()
        outbox.enqueue(user.id, NotificationKind.HOOK_UPDATE, HookUpdatePayload(2))
        mailer.sendPending()
        val first = mailSender.lastMessageTo(user.email).header("List-Unsubscribe")
        outbox.enqueue(user.id, NotificationKind.HOOK_UPDATE, HookUpdatePayload(3))
        mailer.sendPending()

        assertEquals(first, mailSender.lastMessageTo(user.email).header("List-Unsubscribe"))
        assertEquals("<$baseUrl/api/unsubscribe/one-click?token=${unsubscribeTokenOf(user.id)}>", first)
    }

    @Test
    fun `both notification mails show the unsubscribe and settings links in HTML and text, in English and German`() {
        val expected = mapOf(
            MailLanguage.EN to "Unsubscribe from all notification emails",
            MailLanguage.DE to "Alle Benachrichtigungs-E-Mails abbestellen",
        )
        expected.forEach { (language, label) ->
            val user = createUser()
            userService.updateMailLanguage(user.id, language)
            enqueueBoth(user.id)

            mailer.sendPending()
            mailer.sendDailyWarnings()

            val pageLink = "$baseUrl/unsubscribe?token=${unsubscribeTokenOf(user.id)}"
            val messages = mailSender.messagesTo(user.email)
            assertEquals(2, messages.size)
            messages.forEach { message ->
                val html = message.htmlBody()
                assertContains(html, "href=\"$pageLink\"", message = message.subject)
                assertContains(html, label, message = message.subject)
                assertContains(html, "href=\"$baseUrl/app/settings\"", message = message.subject)
                val text = message.textBody()
                assertContains(text.lines(), "$label ($pageLink)", text)
                assertContains(text, "($baseUrl/app/settings)", message = message.subject)
            }
        }
    }

    @Test
    fun `verify-email mail has no List-Unsubscribe header`() {
        val email = uniqueEmail()
        register(email)

        val message = mailSender.lastMessageTo(email)
        assertEquals("Verify your email address for Kasper", message.subject)
        assertNull(message.header("List-Unsubscribe"))
        assertNull(message.header("List-Unsubscribe-Post"))
        assertFalse(message.htmlBody().contains("/unsubscribe"))
        assertNull(message.header("Auto-Submitted"))
    }
}
