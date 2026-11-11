package de.progeek.kasper.user

import de.progeek.kasper.IntegrationTest
import org.hamcrest.Matchers.hasSize
import org.hamcrest.Matchers.startsWith
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import tools.jackson.databind.json.JsonMapper
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UserEmailIntegrationTest : IntegrationTest() {

    @Autowired
    lateinit var userEmailService: UserEmailService

    @Autowired
    lateinit var jsonMapper: JsonMapper

    @Test
    fun `add, verify and remove an extra email`() {
        val primary = uniqueEmail()
        val session = registerVerifiedAndLogin(primary)
        val userId = jsonMapper.readTree(
            mockMvc.get("/api/me") { this.session = session }.andReturn().response.contentAsString,
        )["id"].asLong()
        val extra = uniqueEmail()

        mockMvc.post("/api/me/emails") {
            this.session = session
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"${extra.uppercase()}"}"""
        }.andExpect {
            status { isCreated() }
            jsonPath("$.email") { value(extra) }
            jsonPath("$.verified") { value(false) }
        }
        assertFalse(userEmailService.isVerifiedEmailOf(userId, extra))

        verifyFromMail(extra)
        assertTrue(userEmailService.isVerifiedEmailOf(userId, extra.uppercase()))
        mockMvc.get("/api/me") { this.session = session }.andExpect {
            jsonPath("$.email") { value(primary) }
            jsonPath("$.emails", hasSize<Any>(2))
            jsonPath("$.emails[1].verified") { value(true) }
        }

        mockMvc.delete("/api/me/emails/$primary") {
            this.session = session
            withCsrf()
        }.andExpect {
            status { isBadRequest() }
            jsonPath("$.error") { value("cannot_delete_primary") }
        }
        mockMvc.delete("/api/me/emails/$extra") {
            this.session = session
            withCsrf()
        }.andExpect { status { isNoContent() } }
        assertFalse(userEmailService.isVerifiedEmailOf(userId, extra))
    }

    @Test
    fun `an email of another user cannot be added`() {
        val other = uniqueEmail()
        register(other)
        val session = registerVerifiedAndLogin()
        mockMvc.post("/api/me/emails") {
            this.session = session
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$other"}"""
        }.andExpect {
            status { isConflict() }
            jsonPath("$.error") { value("email_taken") }
        }
    }

    @Test
    fun `an extra email must be an address the scan schema accepts as author email`() {
        val session = registerVerifiedAndLogin()
        mockMvc.post("/api/me/emails") {
            this.session = session
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"x@example.test"}"""
        }.andExpect {
            status { isBadRequest() }
            jsonPath("$.error") { value("validation_failed") }
            jsonPath("$.message") { value(startsWith("email: ")) }
        }
        val accepted = "x-${System.nanoTime()}@example.com"
        mockMvc.post("/api/me/emails") {
            this.session = session
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$accepted"}"""
        }.andExpect {
            status { isCreated() }
            jsonPath("$.email") { value(accepted) }
        }
    }
}
