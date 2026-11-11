package de.progeek.kasper.auth

import de.progeek.kasper.htmlBody
import de.progeek.kasper.IntegrationTest
import de.progeek.kasper.token.ApiTokenService
import de.progeek.kasper.user.UserService
import org.hamcrest.Matchers.hasSize
import org.hamcrest.Matchers.matchesPattern
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import tools.jackson.databind.json.JsonMapper
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AuthFlowIntegrationTest : IntegrationTest() {

    @Autowired
    lateinit var apiTokenService: ApiTokenService

    @Autowired
    lateinit var userService: UserService

    @Autowired
    lateinit var jsonMapper: JsonMapper

    @Test
    fun `register, verify, login, me, token lifecycle and token authentication`() {
        val email = uniqueEmail()
        register(email.uppercase())

        // Not verified yet.
        mockMvc.post("/api/auth/login") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email","password":"$PASSWORD"}"""
        }.andExpect {
            status { isForbidden() }
            jsonPath("$.error") { value("email_not_verified") }
        }

        verifyFromMail(email) // stored lowercased, mail went to the lowercased address
        val session = login(email)

        val meJson = mockMvc.get("/api/me") { this.session = session }
            .andExpect {
                status { isOk() }
                jsonPath("$.email") { value(email) }
                jsonPath("$.emails", hasSize<Any>(1))
                jsonPath("$.emails[0].email") { value(email) }
                jsonPath("$.emails[0].verified") { value(true) }
                jsonPath("$.createdAt") { value(matchesPattern("\\d{4}-\\d{2}-\\d{2}T.*Z")) }
            }.andReturn().response.contentAsString
        val userId = jsonMapper.readTree(meJson)["id"].asLong()
        assertEquals(email, userService.findPrimaryEmail(userId))

        // Create a token.
        val created = mockMvc.post("/api/tokens") {
            this.session = session
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"name":"laptop"}"""
        }.andExpect {
            status { isCreated() }
            jsonPath("$.name") { value("laptop") }
            jsonPath("$.token") { value(matchesPattern("kspr_[A-Za-z0-9_-]{43}")) }
        }.andReturn().response.contentAsString
        val createdNode = jsonMapper.readTree(created)
        val tokenId = createdNode["id"].asLong()
        val rawToken = createdNode["token"].asString()

        mockMvc.get("/api/tokens") { this.session = session }.andExpect {
            status { isOk() }
            jsonPath("$", hasSize<Any>(1))
            jsonPath("$[0].id") { value(tokenId) }
            jsonPath("$[0].token") { doesNotExist() }
            jsonPath("$[0].lastUsedAt") { value(nullValue()) }
        }

        // Scanner authentication.
        assertEquals(userId, apiTokenService.authenticate(rawToken))
        assertNull(apiTokenService.authenticate("kspr_unknown"))
        assertNull(apiTokenService.authenticate("not-a-kasper-token"))
        mockMvc.get("/api/tokens") { this.session = session }.andExpect {
            jsonPath("$[0].lastUsedAt") { isString() }
        }

        // Delete it.
        mockMvc.delete("/api/tokens/$tokenId") {
            this.session = session
            withCsrf()
        }.andExpect { status { isNoContent() } }
        assertNull(apiTokenService.authenticate(rawToken))
        mockMvc.delete("/api/tokens/$tokenId") {
            this.session = session
            withCsrf()
        }.andExpect {
            status { isNotFound() }
            jsonPath("$.error") { value("not_found") }
        }
    }

    @Test
    fun `login rotates the session id`() {
        val email = uniqueEmail()
        register(email)
        verifyFromMail(email)
        val first = login(email)
        val idBefore = first.id // MockHttpSession changes its id in place
        val result = mockMvc.post("/api/auth/login") {
            session = first
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email","password":"$PASSWORD"}"""
        }.andExpect { status { isOk() } }.andReturn()
        assertNotEquals(idBefore, result.request.getSession(false)!!.id)
    }

    @Test
    fun `users cannot delete tokens of other users`() {
        val owner = registerVerifiedAndLogin()
        val other = registerVerifiedAndLogin()
        val created = mockMvc.post("/api/tokens") {
            session = owner
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"name":"ci"}"""
        }.andReturn().response.contentAsString
        val tokenId = jsonMapper.readTree(created)["id"].asLong()

        mockMvc.delete("/api/tokens/$tokenId") {
            session = other
            withCsrf()
        }.andExpect { status { isNotFound() } }
        mockMvc.get("/api/tokens") { session = other }.andExpect { jsonPath("$", hasSize<Any>(0)) }
    }

    @Test
    fun `wrong password and unknown email give invalid_credentials`() {
        val email = uniqueEmail()
        register(email)
        verifyFromMail(email)
        for (body in listOf(
            """{"email":"$email","password":"wrong password!!"}""",
            """{"email":"${uniqueEmail()}","password":"$PASSWORD"}""",
        )) {
            mockMvc.post("/api/auth/login") {
                withCsrf()
                contentType = MediaType.APPLICATION_JSON
                content = body
            }.andExpect {
                status { isUnauthorized() }
                jsonPath("$.error") { value("invalid_credentials") }
            }
        }
    }

    @Test
    fun `too many failed logins are rate limited`() {
        val email = uniqueEmail()
        register(email)
        verifyFromMail(email)
        repeat(LoginRateLimiter.MAX_FAILURES) {
            mockMvc.post("/api/auth/login") {
                withCsrf()
                contentType = MediaType.APPLICATION_JSON
                content = """{"email":"$email","password":"wrong password!!"}"""
            }.andExpect { status { isUnauthorized() } }
        }
        mockMvc.post("/api/auth/login") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email","password":"$PASSWORD"}"""
        }.andExpect {
            status { isTooManyRequests() }
            jsonPath("$.error") { value("too_many_requests") }
        }
    }

    @Test
    fun `registering an existing verified email returns 201 without sending mail`() {
        val email = uniqueEmail()
        register(email)
        verifyFromMail(email)
        val mailsBefore = mailSender.messagesTo(email).size

        register(email, "another long password")

        assertEquals(mailsBefore, mailSender.messagesTo(email).size)
        login(email) // original password still valid
    }

    @Test
    fun `invalid verification token is rejected`() {
        mockMvc.post("/api/auth/verify") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"token":"does-not-exist"}"""
        }.andExpect {
            status { isBadRequest() }
            jsonPath("$.error") { value("invalid_token") }
        }
    }

    @Test
    fun `verification token is single use`() {
        val email = uniqueEmail()
        register(email)
        val token = mailSender.lastTokenSentTo(email)
        verifyFromMail(email)
        mockMvc.post("/api/auth/verify") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"token":"$token"}"""
        }.andExpect { status { isBadRequest() } }
    }

    @Test
    fun `short passwords and malformed bodies fail validation`() {
        mockMvc.post("/api/auth/register") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"${uniqueEmail()}","password":"short"}"""
        }.andExpect {
            status { isBadRequest() }
            jsonPath("$.error") { value("validation_failed") }
            jsonPath("$.message") { value(matchesPattern(".*password.*")) }
        }
        mockMvc.post("/api/auth/register") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"not-an-email","password":"long enough password"}"""
        }.andExpect { jsonPath("$.error") { value("validation_failed") } }
        mockMvc.post("/api/auth/register") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"x@example.com"}"""
        }.andExpect {
            status { isBadRequest() }
            jsonPath("$.error") { value("validation_failed") }
        }
    }

    @Test
    fun `registration accepts only addresses the scan schema accepts as author email`() {
        listOf("x@example.test", "x@example.invalid").forEach { email ->
            mockMvc.post("/api/auth/register") {
                withCsrf()
                contentType = MediaType.APPLICATION_JSON
                content = """{"email":"$email","password":"long enough password"}"""
            }.andExpect {
                status { isBadRequest() }
                jsonPath("$.error") { value("validation_failed") }
                jsonPath("$.message") { value(matchesPattern("email: .*")) }
            }
        }
        val accepted = "x-${System.nanoTime()}@example.com"
        register(accepted)
        verifyFromMail(accepted)
    }

    @Test
    fun `verification mail links to the frontend`() {
        val email = uniqueEmail()
        register(email)
        val html = mailSender.lastMessageTo(email).htmlBody()
        assertTrue(html.contains("http://localhost:5173/verify?token="), "mail contains verify link")
        assertTrue(html.contains("Kasper"))
    }

    @Test
    fun `logout ends the session`() {
        val session = registerVerifiedAndLogin()
        mockMvc.post("/api/auth/logout") {
            this.session = session
            withCsrf()
        }.andExpect { status { isNoContent() } }
        mockMvc.get("/api/me") { this.session = session }.andExpect { status { isUnauthorized() } }
    }
}
