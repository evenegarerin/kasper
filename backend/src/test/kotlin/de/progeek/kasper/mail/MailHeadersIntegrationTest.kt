package de.progeek.kasper.mail

import de.progeek.kasper.matching.TechnologyGraphTest
import de.progeek.kasper.notification.DigestItemPayload
import de.progeek.kasper.notification.NotificationKind
import de.progeek.kasper.notification.NotificationOutbox
import de.progeek.kasper.notification.OutboxMailer
import de.progeek.kasper.notification.ScanReportPayload
import jakarta.mail.internet.MimeMessage
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Notification mails carry unsubscribe/auto-submitted headers; transactional auth mails don't. */
class MailHeadersIntegrationTest : TechnologyGraphTest() {

    @Autowired
    lateinit var outbox: NotificationOutbox

    @Autowired
    lateinit var mailer: OutboxMailer

    private val settingsLink = "<http://localhost:5173/app/settings>"

    private fun MimeMessage.header(name: String): String? = getHeader(name, ",")

    @Test
    fun `scan report and digest mails have List-Unsubscribe and Auto-Submitted headers`() {
        val user = createUser()
        outbox.enqueue(
            user.id,
            NotificationKind.SCAN_REPORT,
            ScanReportPayload(
                scanId = 1,
                repositoryId = 31,
                repoName = "acme/headers",
                branchId = 41,
                branchName = "main",
                commit = "0123456789abcdef",
                technologyCount = 3,
                findings = emptyList(),
            ),
        )
        outbox.enqueue(user.id, NotificationKind.DIGEST_ITEM, DigestItemPayload(alerts = emptyList()))

        mailer.sendPending()
        mailer.sendDigests()

        val messages = mailSender.messagesTo(user.email)
        assertEquals(2, messages.size)
        messages.forEach { message ->
            assertEquals(settingsLink, message.header("List-Unsubscribe"), message.subject)
            assertEquals("auto-generated", message.header("Auto-Submitted"), message.subject)
            assertNull(message.header("Reply-To"), "no Reply-To without MAIL_REPLY_TO")
        }
    }

    @Test
    fun `verify-email mail has no List-Unsubscribe header`() {
        val email = uniqueEmail()
        register(email)

        val message = mailSender.lastMessageTo(email)
        assertEquals("Verify your email address for Kasper", message.subject)
        assertNull(message.header("List-Unsubscribe"))
        assertNull(message.header("Auto-Submitted"))
    }
}
