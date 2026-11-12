package de.progeek.kasper.auth

import de.progeek.kasper.IntegrationTest
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PasswordResetSessionIntegrationTest : IntegrationTest() {

    @Test
    fun `a confirmed reset ends every existing session of the user and a fresh login works`() {
        val email = uniqueEmail()
        val first = registerVerifiedAndLogin(email)
        val second = login(email)
        val otherUser = registerVerifiedAndLogin()
        assertMeIsOk(first)
        assertMeIsOk(second)

        val newPassword = "a brand new password"
        confirm(requestResetToken(email), newPassword).andExpect { status { isNoContent() } }

        assertMeIsUnauthorized(first)
        assertMeIsUnauthorized(second)
        assertTrue(first.isInvalid, "the first session is invalidated")
        assertTrue(second.isInvalid, "the second session is invalidated")
        assertMeIsOk(otherUser)
        assertFalse(otherUser.isInvalid)

        val fresh = login(email, newPassword)
        assertMeIsOk(fresh)
        assertMeIsOk(fresh)
    }

    @Test
    fun `a stale session is rejected on writes like a missing session`() {
        val email = uniqueEmail()
        val session = registerVerifiedAndLogin(email)

        confirm(requestResetToken(email), "a brand new password").andExpect { status { isNoContent() } }

        mockMvc.post("/api/tokens") {
            this.session = session
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"name":"laptop"}"""
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.error") { value("unauthorized") }
            jsonPath("$.message") { value("Authentication required") }
        }
    }

    @Test
    fun `a confirmed reset revokes every other outstanding reset token of the user`() {
        val email = uniqueEmail()
        register(email)
        verifyFromMail(email)
        val firstToken = requestResetToken(email)
        val secondToken = requestResetToken(email)
        val thirdToken = requestResetToken(email)

        confirm(secondToken, "a brand new password").andExpect { status { isNoContent() } }

        confirm(firstToken, "an attacker password").andExpect {
            status { isBadRequest() }
            jsonPath("$.error") { value("invalid_token") }
        }
        confirm(thirdToken, "an attacker password").andExpect {
            status { isBadRequest() }
            jsonPath("$.error") { value("invalid_token") }
        }
        login(email, "a brand new password")
    }

    private fun assertMeIsOk(session: MockHttpSession) {
        mockMvc.get("/api/me") { this.session = session }.andExpect { status { isOk() } }
    }

    private fun assertMeIsUnauthorized(session: MockHttpSession) {
        mockMvc.get("/api/me") { this.session = session }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.error") { value("unauthorized") }
            jsonPath("$.message") { value("Authentication required") }
        }
    }

    private fun requestResetToken(email: String): String {
        val before = mailSender.messagesTo(email).size
        mockMvc.post("/api/auth/password-reset/request") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email"}"""
        }.andExpect { status { isNoContent() } }
        check(mailSender.messagesTo(email).size == before + 1) { "No reset mail sent to $email" }
        return mailSender.lastTokenSentTo(email)
    }

    private fun confirm(token: String, password: String) =
        mockMvc.post("/api/auth/password-reset/confirm") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"token":"$token","password":"$password"}"""
        }
}
