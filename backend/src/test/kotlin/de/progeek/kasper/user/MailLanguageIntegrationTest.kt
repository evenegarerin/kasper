package de.progeek.kasper.user

import de.progeek.kasper.htmlBody
import de.progeek.kasper.textBody
import de.progeek.kasper.IntegrationTest
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import tools.jackson.databind.json.JsonMapper
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MailLanguageIntegrationTest : IntegrationTest() {

    @Autowired
    lateinit var jdbc: JdbcClient

    @Autowired
    lateinit var jsonMapper: JsonMapper

    private fun putMailLanguage(session: MockHttpSession?, body: String?, csrf: Boolean = true): ResultActionsDsl =
        mockMvc.put("/api/me/mail-language") {
            session?.let { this.session = it }
            if (csrf) withCsrf()
            contentType = MediaType.APPLICATION_JSON
            body?.let { content = it }
        }

    private fun userIdOf(session: MockHttpSession): Long =
        jsonMapper.readTree(mockMvc.get("/api/me") { this.session = session }.andReturn().response.contentAsString)["id"].asLong()

    @Test
    fun `new accounts get en and GET me returns the mail language`() {
        val session = registerVerifiedAndLogin()
        mockMvc.get("/api/me") { this.session = session }.andExpect {
            status { isOk() }
            jsonPath("$.mailLanguage") { value("en") }
        }
    }

    @Test
    fun `registration ignores Accept-Language`() {
        val email = uniqueEmail()
        mockMvc.post("/api/auth/register") {
            withCsrf()
            header("Accept-Language", "de-DE,de;q=0.9")
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email","password":"$PASSWORD"}"""
        }.andExpect { status { isCreated() } }

        assertEquals("Verify your email address for Kasper", mailSender.lastMessageTo(email).subject)
        verifyFromMail(email)
        mockMvc.get("/api/me") {
            this.session = login(email)
            header("Accept-Language", "de")
        }.andExpect { jsonPath("$.mailLanguage") { value("en") } }
    }

    @Test
    fun `PUT changes the mail language and returns the updated user`() {
        val email = uniqueEmail()
        val session = registerVerifiedAndLogin(email)

        putMailLanguage(session, """{"mailLanguage":"de"}""").andExpect {
            status { isOk() }
            jsonPath("$.email") { value(email) }
            jsonPath("$.emails[0].email") { value(email) }
            jsonPath("$.createdAt") { exists() }
            jsonPath("$.mailLanguage") { value("de") }
        }
        mockMvc.get("/api/me") { this.session = session }.andExpect { jsonPath("$.mailLanguage") { value("de") } }

        putMailLanguage(session, """{"mailLanguage":"en"}""").andExpect {
            status { isOk() }
            jsonPath("$.mailLanguage") { value("en") }
        }
    }

    @Test
    fun `PUT rejects other values and missing fields with invalid_mail_language`() {
        val session = registerVerifiedAndLogin()
        putMailLanguage(session, """{"mailLanguage":"de"}""").andExpect { status { isOk() } }

        listOf(
            """{"mailLanguage":"fr"}""",
            """{"mailLanguage":"DE"}""",
            """{"mailLanguage":"de-DE"}""",
            """{"mailLanguage":""}""",
            """{"mailLanguage":null}""",
            """{"mailLanguage":1}""",
            """{"mailLanguage":["de"]}""",
            """{}""",
            """{"language":"en"}""",
            """"en"""",
            """null""",
            """{not json""",
            null,
        ).forEach { body ->
            putMailLanguage(session, body).andExpect {
                status { isBadRequest() }
                jsonPath("$.error") { value("invalid_mail_language") }
                jsonPath("$.message") { isNotEmpty() }
            }
        }
        mockMvc.get("/api/me") { this.session = session }.andExpect { jsonPath("$.mailLanguage") { value("de") } }
    }

    @Test
    fun `PUT requires a login`() {
        putMailLanguage(null, """{"mailLanguage":"de"}""").andExpect {
            status { isUnauthorized() }
            jsonPath("$.error") { value("unauthorized") }
        }
    }

    @Test
    fun `PUT requires CSRF`() {
        val session = registerVerifiedAndLogin()
        putMailLanguage(session, """{"mailLanguage":"de"}""", csrf = false).andExpect { status { isForbidden() } }
        mockMvc.get("/api/me") { this.session = session }.andExpect { jsonPath("$.mailLanguage") { value("en") } }
    }

    @Test
    fun `the column defaults to en and only allows en and de`() {
        val id = jdbc.sql("INSERT INTO users (password_hash) VALUES ('not-a-real-hash') RETURNING id")
            .query(Long::class.javaObjectType).single()
        assertEquals(
            "en",
            jdbc.sql("SELECT mail_language FROM users WHERE id = :id").param("id", id).query(String::class.java).single(),
        )
        jdbc.sql("UPDATE users SET mail_language = 'de' WHERE id = :id").param("id", id).update()
        assertFailsWith<DataIntegrityViolationException> {
            jdbc.sql("UPDATE users SET mail_language = 'fr' WHERE id = :id").param("id", id).update()
        }
        assertFailsWith<DataIntegrityViolationException> {
            jdbc.sql("UPDATE users SET mail_language = NULL WHERE id = :id").param("id", id).update()
        }
    }

    @Test
    fun `verification mail for an added email uses the user's mail language`() {
        val session = registerVerifiedAndLogin()
        putMailLanguage(session, """{"mailLanguage":"de"}""").andExpect { status { isOk() } }
        val extra = uniqueEmail()

        mockMvc.post("/api/me/emails") {
            this.session = session
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$extra"}"""
        }.andExpect { status { isCreated() } }

        val mail = mailSender.lastMessageTo(extra)
        assertEquals("Bestätige deine E-Mail-Adresse für Kasper", mail.subject)
        val html = mail.htmlBody()
        assertContains(html, "lang=\"de\"")
        assertContains(html, "Bitte bestätige deine E-Mail-Adresse")
        assertContains(html, "E-Mail-Adresse bestätigen")
        assertContains(html, "Falls der Button nicht funktioniert")
        assertContains(html, "http://localhost:5173/verify?token=")
        assertFalse(html.contains("??"), "no unresolved message keys")
        assertFalse(html.contains("Verify email address"))
        val text = mail.textBody()
        assertTrue(text.startsWith("Kasper\n\nBitte bestätige deine E-Mail-Adresse"), text)
        assertTrue(text.lines().any { it.startsWith("E-Mail-Adresse bestätigen (http://localhost:5173/verify?token=") }, text)
        assertTrue(text.lines().any { it.startsWith("http://localhost:5173/verify?token=") }, text)
    }

    @Test
    fun `verification mail on registration is English`() {
        val email = uniqueEmail()
        register(email)

        val mail = mailSender.lastMessageTo(email)
        assertEquals("Verify your email address for Kasper", mail.subject)
        val html = mail.htmlBody()
        assertContains(html, "lang=\"en\"")
        assertContains(html, "Please confirm your email address")
        assertContains(html, "Verify email address")
        assertContains(html, "copy this link into your browser")
        assertFalse(html.contains("??"), "no unresolved message keys")
        val text = mail.textBody()
        assertTrue(text.startsWith("Kasper\n\nPlease confirm your email address"), text)
        val lines = text.lines()
        val fallback = lines.indexOf("If the button doesn't work, copy this link into your browser:")
        assertTrue(fallback >= 0, text)
        assertTrue(lines[fallback + 1].startsWith("http://localhost:5173/verify?token="), text)
        assertTrue(lines.contains("If you didn't request this, you can ignore this email."), text)
    }

    @Test
    fun `password reset mail uses the user's mail language for every address of the user`() {
        val primary = uniqueEmail()
        val session = registerVerifiedAndLogin(primary)
        val extra = uniqueEmail()
        mockMvc.post("/api/me/emails") {
            this.session = session
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$extra"}"""
        }.andExpect { status { isCreated() } }
        verifyFromMail(extra)

        requestReset(primary)
        val english = mailSender.lastMessageTo(primary)
        assertEquals("Reset your Kasper password", english.subject)
        assertContains(english.htmlBody(), "Reset password")
        assertContains(english.htmlBody(), "valid for 1 hour")
        assertTrue(english.textBody().startsWith("Kasper\n\nWe received a request to reset your Kasper password."), english.textBody())

        putMailLanguage(session, """{"mailLanguage":"de"}""").andExpect { status { isOk() } }
        requestReset(primary)
        requestReset(extra)
        listOf(primary, extra).forEach { address ->
            val mail = mailSender.lastMessageTo(address)
            assertEquals("Setze dein Kasper-Passwort zurück", mail.subject)
            val html = mail.htmlBody()
            assertContains(html, "lang=\"de\"")
            assertContains(html, "Passwort zurücksetzen")
            assertContains(html, "1 Stunde gültig")
            assertContains(html, "Dein Passwort bleibt unverändert")
            assertContains(html, "http://localhost:5173/reset-password/confirm?token=")
            assertFalse(html.contains("??"), "no unresolved message keys")
            assertTrue(mail.textBody().startsWith("Kasper\n\n"), mail.textBody())
            assertTrue(mail.textBody().lines().any { it.startsWith("Passwort zurücksetzen (http://localhost:5173/reset-password/confirm?token=") }, mail.textBody())
        }
        assertEquals("de", jdbc.sql("SELECT mail_language FROM users WHERE id = :id")
            .param("id", userIdOf(session)).query(String::class.java).single())
    }

    @Test
    fun `password reset for an unknown address sends nothing`() {
        val email = uniqueEmail()
        requestReset(email)
        assertEquals(0, mailSender.messagesTo(email).size)
    }

    private fun requestReset(email: String) {
        mockMvc.post("/api/auth/password-reset/request") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email"}"""
        }.andExpect { status { isNoContent() } }
    }
}
