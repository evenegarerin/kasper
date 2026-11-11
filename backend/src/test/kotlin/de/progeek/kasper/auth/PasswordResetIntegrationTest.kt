package de.progeek.kasper.auth

import de.progeek.kasper.htmlBody
import de.progeek.kasper.IntegrationTest
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.post
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PasswordResetIntegrationTest : IntegrationTest() {

    @Test
    fun `password reset flow`() {
        val email = uniqueEmail()
        register(email)
        verifyFromMail(email)

        requestReset(email)
        val mail = mailSender.lastMessageTo(email)
        assertTrue(mail.htmlBody().contains("http://localhost:5173/reset-password/confirm?token="))
        val token = mailSender.lastTokenSentTo(email)

        val newPassword = "a brand new password"
        confirm(token, newPassword).andExpect { status { isNoContent() } }

        mockMvc.post("/api/auth/login") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email","password":"$PASSWORD"}"""
        }.andExpect { status { isUnauthorized() } }
        login(email, newPassword)

        // Single use.
        confirm(token, "yet another password").andExpect {
            status { isBadRequest() }
            jsonPath("$.error") { value("invalid_token") }
        }
    }

    @Test
    fun `reset request for unknown email returns 204 and sends nothing`() {
        val email = uniqueEmail()
        requestReset(email)
        assertEquals(0, mailSender.messagesTo(email).size)
    }

    @Test
    fun `invalid reset token is rejected`() {
        confirm("nope", "a long enough password").andExpect {
            status { isBadRequest() }
            jsonPath("$.error") { value("invalid_token") }
        }
    }

    private fun requestReset(email: String) {
        mockMvc.post("/api/auth/password-reset/request") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email"}"""
        }.andExpect { status { isNoContent() } }
    }

    private fun confirm(token: String, password: String) =
        mockMvc.post("/api/auth/password-reset/confirm") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"token":"$token","password":"$password"}"""
        }
}
