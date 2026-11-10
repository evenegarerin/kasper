package de.progeek.kasper.notification

import de.progeek.kasper.matching.TechnologyGraphTest
import de.progeek.kasper.user.MailLanguage
import de.progeek.kasper.user.UserService
import jakarta.mail.internet.MimeMessage
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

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

    private fun report(findings: List<Finding>) = ScanReportPayload(
        scanId = 9,
        repositoryId = 51,
        repoName = "acme/i18n",
        branchId = 61,
        branchName = "main",
        commit = "fedcba9876543210",
        technologyCount = 1234,
        findings = findings,
    )

    private val findings = listOf(
        Finding(lodash, listOf(advisory), null),
        Finding(nodejs, emptyList(), EolRef("nodejs", "16", "2023-09-11")),
    )

    private val alertItems = listOf(
        AlertItem(AlertItem.VULNERABILITY, 51, "acme/i18n", 61, "main", lodash, advisory = advisory),
        AlertItem(AlertItem.EOL, 51, "acme/i18n", 61, "main", nodejs, eol = EolRef("nodejs", "16", "2023-09-11")),
    )

    private fun userWith(language: MailLanguage): TestUser {
        val user = createUser()
        userService.updateMailLanguage(user.id, language)
        return user
    }

    private val MimeMessage.html: String get() = content as String

    private fun assertRendered(message: MimeMessage, language: String) {
        val html = message.html
        assertContains(html, "lang=\"$language\"")
        assertFalse(html.contains("??"), "no unresolved message keys in ${message.subject}")
        assertFalse(Regex("\\sth:[a-z]").containsMatchIn(html), "no unprocessed Thymeleaf attributes")
    }

    @Test
    fun `scan report in German and English`() {
        val de = userWith(MailLanguage.DE)
        val en = userWith(MailLanguage.EN)
        outbox.enqueue(de.id, NotificationKind.SCAN_REPORT, report(findings))
        outbox.enqueue(en.id, NotificationKind.SCAN_REPORT, report(findings))

        mailer.sendPending()

        val german = mailSender.lastMessageTo(de.email)
        assertEquals("Kasper-Scan-Report: acme/i18n (main) - 2 betroffene Technologien", german.subject)
        assertRendered(german, "de")
        listOf(
            "Scan-Report für acme/i18n (main)",
            "1.234 Technologien gescannt",
            "2 Technologien brauchen deine Aufmerksamkeit:",
            "KRITISCH",
            "End of Life: nodejs 16",
            "seit 11.09.2023",
            "In Kasper öffnen",
            "Benachrichtigungseinstellungen ändern",
            "Du bekommst diese E-Mail",
            "GHSA-loc1",
            "Prototype pollution",
            "fedcba987654",
        ).forEach { assertContains(german.html, it) }

        val english = mailSender.lastMessageTo(en.email)
        assertEquals("Kasper scan report: acme/i18n (main) - 2 affected technologies", english.subject)
        assertRendered(english, "en")
        listOf(
            "Scan report for acme/i18n (main)",
            "1,234 technologies scanned",
            "2 technologies need attention:",
            "CRITICAL",
            "End of life: nodejs 16",
            "since Sep 11, 2023",
            "Open in Kasper",
            "Change your notification preferences",
        ).forEach { assertContains(english.html, it) }
    }

    @Test
    fun `scan report without findings in German and English`() {
        val de = userWith(MailLanguage.DE)
        val en = userWith(MailLanguage.EN)
        outbox.enqueue(de.id, NotificationKind.SCAN_REPORT, report(emptyList()))
        outbox.enqueue(en.id, NotificationKind.SCAN_REPORT, report(emptyList()))

        mailer.sendPending()

        val german = mailSender.lastMessageTo(de.email)
        assertEquals("Kasper-Scan-Report: acme/i18n (main) - keine Befunde", german.subject)
        assertRendered(german, "de")
        assertContains(german.html, "Es wurden keine bekannten Sicherheitslücken")

        val english = mailSender.lastMessageTo(en.email)
        assertEquals("Kasper scan report: acme/i18n (main) - no findings", english.subject)
        assertRendered(english, "en")
        assertContains(english.html, "No known vulnerabilities or end-of-life technologies were found.")
    }

    @Test
    fun `vulnerability and EOL alert in German and English`() {
        val de = userWith(MailLanguage.DE)
        val en = userWith(MailLanguage.EN)
        outbox.enqueue(de.id, NotificationKind.ALERT, AlertPayload(alertItems))
        outbox.enqueue(en.id, NotificationKind.ALERT, AlertPayload(alertItems))
        outbox.enqueue(en.id, NotificationKind.ALERT, AlertPayload(alertItems.take(1)))

        mailer.sendPending()

        val german = mailSender.lastMessageTo(de.email)
        assertEquals("Kasper-Warnung: 2 neue Befunde in deinen Repositories", german.subject)
        assertRendered(german, "de")
        listOf(
            "Kasper hat 2 neue Probleme in Technologien gefunden, die deine Repositories verwenden.",
            "KRITISCH",
            "End of Life erreicht: nodejs 16",
            "am 11.09.2023",
            "Branch in Kasper ansehen",
            "Benachrichtigungseinstellungen ändern",
        ).forEach { assertContains(german.html, it) }

        val english = mailSender.lastMessageTo(en.email)
        assertEquals("Kasper alert: 3 new findings in your repositories", english.subject)
        assertRendered(english, "en")
        listOf(
            "Kasper found 3 new problems in technologies your repositories use.",
            "Reached end of life: nodejs 16",
            "on Sep 11, 2023",
            "View branch in Kasper",
        ).forEach { assertContains(english.html, it) }
    }

    @Test
    fun `single alert uses the singular`() {
        val de = userWith(MailLanguage.DE)
        val en = userWith(MailLanguage.EN)
        outbox.enqueue(de.id, NotificationKind.ALERT, AlertPayload(alertItems.take(1)))
        outbox.enqueue(en.id, NotificationKind.ALERT, AlertPayload(alertItems.take(1)))

        mailer.sendPending()

        assertEquals("Kasper-Warnung: 1 neuer Befund in deinen Repositories", mailSender.lastMessageTo(de.email).subject)
        assertContains(mailSender.lastMessageTo(de.email).html, "Kasper hat 1 neues Problem")
        assertEquals("Kasper alert: 1 new finding in your repositories", mailSender.lastMessageTo(en.email).subject)
        assertContains(mailSender.lastMessageTo(en.email).html, "Kasper found 1 new problem in")
    }

    @Test
    fun `daily digest in German and English`() {
        val de = userWith(MailLanguage.DE)
        val en = userWith(MailLanguage.EN)
        listOf(de, en).forEach { user ->
            outbox.enqueue(user.id, NotificationKind.DIGEST_ITEM, DigestItemPayload(alerts = alertItems))
            outbox.enqueue(user.id, NotificationKind.DIGEST_ITEM, DigestItemPayload(scanReport = report(findings)))
            outbox.enqueue(user.id, NotificationKind.DIGEST_ITEM, DigestItemPayload(scanReport = report(emptyList())))
        }

        mailer.sendDigests()

        val german = mailSender.lastMessageTo(de.email)
        assertEquals("Kasper: deine tägliche Zusammenfassung", german.subject)
        assertRendered(german, "de")
        listOf(
            "Das hat sich seit der letzten Zusammenfassung in deinen Repositories geändert.",
            "Neue Probleme in Technologien, die du verwendest",
            "Scans mit geänderten Befunden",
            "Alle zuvor gemeldeten Befunde sind behoben.",
            "End of Life (nodejs 16)",
            "KRITISCH",
            "Kasper öffnen",
            "Benachrichtigungseinstellungen ändern",
        ).forEach { assertContains(german.html, it) }

        val english = mailSender.lastMessageTo(en.email)
        assertEquals("Kasper daily digest", english.subject)
        assertRendered(english, "en")
        listOf(
            "Here is what changed in your repositories since the last digest.",
            "New problems in technologies you use",
            "Scans with changed findings",
            "All previously reported findings are resolved.",
            "end of life (nodejs 16)",
            "Open Kasper",
        ).forEach { assertContains(english.html, it) }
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
        outbox.enqueue(user.id, NotificationKind.DIGEST_ITEM, DigestItemPayload(alerts = alertItems))

        userService.updateMailLanguage(user.id, MailLanguage.DE)
        mailer.sendPending()
        mailer.sendDigests()

        val subjects = mailSender.messagesTo(user.email).map { it.subject }
        assertEquals(
            listOf("Kasper: Pre-Push-Hook v7 ist verfügbar", "Kasper: deine tägliche Zusammenfassung"),
            subjects,
        )

        outbox.enqueue(user.id, NotificationKind.HOOK_UPDATE, HookUpdatePayload(8))
        userService.updateMailLanguage(user.id, MailLanguage.EN)
        mailer.sendPending()
        assertEquals("Kasper: pre-push hook v8 is available", mailSender.lastMessageTo(user.email).subject)
    }
}
