package de.progeek.kasper.notification

import de.progeek.kasper.htmlBody
import de.progeek.kasper.textBody
import de.progeek.kasper.matching.TechnologyGraphTest
import de.progeek.kasper.user.MailLanguage
import de.progeek.kasper.user.UserService
import jakarta.mail.internet.MimeMessage
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalizedNotificationMailIntegrationTest : TechnologyGraphTest() {

    @Autowired
    lateinit var outbox: NotificationOutbox

    @Autowired
    lateinit var mailer: OutboxMailer

    @Autowired
    lateinit var userService: UserService

    private val lodash = TechnologyRef(1, "package", "npm", "lodash", "4.17.4")
    private val nodejs = TechnologyRef(2, "runtime", "runtime", "nodejs", "16.20.0")
    private val advisory = AdvisoryRef("GHSA-loc1", "CRITICAL", "Prototype pollution", "https://example.test/GHSA-loc1")

    private val alertItems = listOf(
        AlertItem(AlertItem.VULNERABILITY, 51, "acme/i18n", 61, "main", lodash, advisory = advisory),
        AlertItem(AlertItem.EOL, 51, "acme/i18n", 61, "main", nodejs, eol = EolRef("nodejs", "16", "2023-09-11")),
    )

    private fun userWith(language: MailLanguage): TestUser {
        val user = createUser()
        userService.updateMailLanguage(user.id, language)
        return user
    }

    private val MimeMessage.html: String get() = htmlBody()

    private fun assertRendered(message: MimeMessage, language: String) {
        val html = message.html
        assertContains(html, "lang=\"$language\"")
        assertFalse(html.contains("??"), "no unresolved message keys in ${message.subject}")
        assertFalse(Regex("\\sth:[a-z]").containsMatchIn(html), "no unprocessed Thymeleaf attributes")
    }

    @Test
    fun `combined vulnerability and end-of-life warning in German and English`() {
        val de = userWith(MailLanguage.DE)
        val en = userWith(MailLanguage.EN)
        outbox.enqueue(de.id, NotificationKind.ALERT, AlertPayload(alertItems))
        outbox.enqueue(en.id, NotificationKind.ALERT, AlertPayload(alertItems))
        outbox.enqueue(en.id, NotificationKind.ALERT, AlertPayload(alertItems.take(1)))

        mailer.sendDailyWarnings()

        val german = mailSender.lastMessageTo(de.email)
        assertEquals("Kasper-Warnung: 2 neue Befunde in deinen Repositories", german.subject)
        assertRendered(german, "de")
        listOf(
            "Seit der letzten täglichen Prüfung hat Kasper 2 neue Probleme in Technologien gefunden, die deine Repositories verwenden.",
            "KRITISCH",
            "End of Life erreicht: nodejs 16",
            "am 11.09.2023",
            "Branch in Kasper ansehen",
            "Benachrichtigungseinstellungen ändern",
        ).forEach { assertContains(german.html, it) }

        val english = mailSender.lastMessageTo(en.email)
        assertEquals("Kasper warning: 3 new findings in your repositories", english.subject)
        assertRendered(english, "en")
        listOf(
            "Since its last daily check, Kasper found 3 new problems in technologies your repositories use.",
            "Reached end of life: nodejs 16",
            "on Sep 11, 2023",
            "View branch in Kasper",
        ).forEach { assertContains(english.html, it) }
    }

    @Test
    fun `single warning uses the singular`() {
        val de = userWith(MailLanguage.DE)
        val en = userWith(MailLanguage.EN)
        outbox.enqueue(de.id, NotificationKind.ALERT, AlertPayload(alertItems.take(1)))
        outbox.enqueue(en.id, NotificationKind.ALERT, AlertPayload(alertItems.take(1)))

        mailer.sendDailyWarnings()

        assertEquals("Kasper-Warnung: 1 neuer Befund in deinen Repositories", mailSender.lastMessageTo(de.email).subject)
        assertContains(mailSender.lastMessageTo(de.email).html, "hat Kasper 1 neues Problem")
        assertEquals("Kasper warning: 1 new finding in your repositories", mailSender.lastMessageTo(en.email).subject)
        assertContains(mailSender.lastMessageTo(en.email).html, "Kasper found 1 new problem in")
    }

    @Test
    fun `hook update notice in German and English`() {
        val de = userWith(MailLanguage.DE)
        val en = userWith(MailLanguage.EN)
        outbox.enqueue(de.id, NotificationKind.HOOK_UPDATE, HookUpdatePayload(1234))
        outbox.enqueue(en.id, NotificationKind.HOOK_UPDATE, HookUpdatePayload(1234))

        mailer.sendPending()

        val german = mailSender.lastMessageTo(de.email)
        assertEquals("Kasper: Pre-Push-Hook v1234 ist verfügbar", german.subject)
        assertRendered(german, "de")
        listOf(
            "Version v1234 des Kasper-Pre-Push-Hooks ist verfügbar.",
            "Aktualisiere den Hook in deinen Repositories",
            "Neuen Hook holen",
            "Benachrichtigungseinstellungen ändern",
        ).forEach { assertContains(german.html, it) }

        val english = mailSender.lastMessageTo(en.email)
        assertEquals("Kasper: pre-push hook v1234 is available", english.subject)
        assertRendered(english, "en")
        listOf(
            "Version v1234 of the Kasper pre-push hook is available.",
            "Get the new hook",
        ).forEach { assertContains(english.html, it) }
    }

    @Test
    fun `the language is resolved when the mail is sent, not when it is queued`() {
        val user = createUser()
        outbox.enqueue(user.id, NotificationKind.HOOK_UPDATE, HookUpdatePayload(7))
        outbox.enqueue(user.id, NotificationKind.ALERT, AlertPayload(alertItems))

        userService.updateMailLanguage(user.id, MailLanguage.DE)
        mailer.sendPending()
        mailer.sendDailyWarnings()

        val subjects = mailSender.messagesTo(user.email).map { it.subject }
        assertEquals(
            listOf("Kasper: Pre-Push-Hook v7 ist verfügbar", "Kasper-Warnung: 2 neue Befunde in deinen Repositories"),
            subjects,
        )

        outbox.enqueue(user.id, NotificationKind.HOOK_UPDATE, HookUpdatePayload(8))
        userService.updateMailLanguage(user.id, MailLanguage.EN)
        mailer.sendPending()
        assertEquals("Kasper: pre-push hook v8 is available", mailSender.lastMessageTo(user.email).subject)
    }

    @Test
    fun `the plain-text part puts the brand, the intro and each section on lines of their own`() {
        val de = userWith(MailLanguage.DE)
        val en = userWith(MailLanguage.EN)
        outbox.enqueue(de.id, NotificationKind.ALERT, AlertPayload(alertItems))
        outbox.enqueue(en.id, NotificationKind.ALERT, AlertPayload(alertItems))

        mailer.sendDailyWarnings()

        val german = mailSender.lastMessageTo(de.email).textBody()
        assertTrue(
            german.startsWith("Kasper\n\nSeit der letzten täglichen Prüfung hat Kasper 2 neue Probleme in Technologien gefunden, die deine Repositories verwenden.\n"),
            german,
        )
        val english = mailSender.lastMessageTo(en.email).textBody()
        assertTrue(
            english.startsWith("Kasper\n\nSince its last daily check, Kasper found 2 new problems in technologies your repositories use.\n"),
            english,
        )
        val lines = english.lines()
        listOf(
            "acme/i18n (main)",
            "lodash 4.17.4 (npm)",
            "CRITICAL GHSA-loc1 (https://example.test/GHSA-loc1) Prototype pollution",
            "Reached end of life: nodejs 16 on Sep 11, 2023",
            "View branch in Kasper (http://localhost:5173/app/repos/51?branch=61)",
        ).forEach { line -> assertContains(lines, line, english) }
        assertTrue(lines.any { it.startsWith("You receive this email because") && it.endsWith("(http://localhost:5173/app/settings).") }, english)
        assertFalse(english.contains("<"), english)
    }

    @Test
    fun `the plain-text part of the hook update notice separates brand, intro and link`() {
        val de = userWith(MailLanguage.DE)
        val en = userWith(MailLanguage.EN)
        outbox.enqueue(de.id, NotificationKind.HOOK_UPDATE, HookUpdatePayload(1234))
        outbox.enqueue(en.id, NotificationKind.HOOK_UPDATE, HookUpdatePayload(1234))

        mailer.sendPending()

        val german = mailSender.lastMessageTo(de.email).textBody()
        assertTrue(german.startsWith("Kasper\n\nVersion v1234 des Kasper-Pre-Push-Hooks ist verfügbar."), german)
        assertContains(german.lines(), "Neuen Hook holen (http://localhost:5173/app)", german)
        val english = mailSender.lastMessageTo(en.email).textBody()
        assertTrue(english.startsWith("Kasper\n\nVersion v1234 of the Kasper pre-push hook is available."), english)
        assertContains(english.lines(), "Get the new hook (http://localhost:5173/app)", english)
    }
}
