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
import jakarta.mail.internet.MimeMessage
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MailHeadersIntegrationTest : TechnologyGraphTest() {

    @Autowired
    lateinit var outbox: NotificationOutbox

    @Autowired
    lateinit var mailer: OutboxMailer

    private val settingsLink = "<http://localhost:5173/app/settings>"

    private fun MimeMessage.header(name: String): String? = getHeader(name, ",")

    @Test
    fun `warning and hook update mails have List-Unsubscribe and Auto-Submitted headers`() {
        val user = createUser()
        outbox.enqueue(
            user.id,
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
        outbox.enqueue(user.id, NotificationKind.HOOK_UPDATE, HookUpdatePayload(2))

        mailer.sendPending()
        mailer.sendDailyWarnings()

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
