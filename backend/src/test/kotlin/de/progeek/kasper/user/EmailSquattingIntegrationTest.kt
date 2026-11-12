package de.progeek.kasper.user

import de.progeek.kasper.IntegrationTest
import de.progeek.kasper.common.SecureTokens
import de.progeek.kasper.web.NotFoundException
import org.hamcrest.Matchers.hasItem
import org.hamcrest.Matchers.not
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import tools.jackson.databind.json.JsonMapper
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EmailSquattingIntegrationTest : IntegrationTest() {

    @Autowired
    lateinit var userService: UserService

    @Autowired
    lateinit var userEmailService: UserEmailService

    @Autowired
    lateinit var emailVerification: EmailVerificationService

    @Autowired
    lateinit var jdbc: JdbcClient

    @Autowired
    lateinit var users: UserRepository

    @Autowired
    lateinit var jsonMapper: JsonMapper

    private fun currentUserId(session: MockHttpSession): Long =
        jsonMapper.readTree(mockMvc.get("/api/me") { this.session = session }.andReturn().response.contentAsString)["id"].asLong()

    private fun addEmail(session: MockHttpSession, email: String): ResultActionsDsl =
        mockMvc.post("/api/me/emails") {
            this.session = session
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email"}"""
        }

    private fun verify(token: String): ResultActionsDsl =
        mockMvc.post("/api/auth/verify") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"token":"$token"}"""
        }

    private fun loginStatus(email: String, password: String): Int =
        mockMvc.post("/api/auth/login") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email","password":"$password"}"""
        }.andReturn().response.status

    private fun claimIdOf(userId: Long, email: String): Long =
        jdbc.sql("SELECT id FROM user_email WHERE user_id = :userId AND email = :email")
            .param("userId", userId).param("email", email)
            .query(Long::class.javaObjectType).single()

    private fun claimCount(email: String): Int =
        jdbc.sql("SELECT count(*) FROM user_email WHERE email = :email")
            .param("email", email).query(Int::class.javaObjectType).single()

    @Test
    fun `an unverified extra address does not block the real owner from registering`() {
        val victim = uniqueEmail()
        val squatter = registerVerifiedAndLogin()
        addEmail(squatter, victim).andExpect { status { isCreated() } }
        val mailsBefore = mailSender.messagesTo(victim).size

        register(victim, OWNER_PASSWORD)

        assertEquals(mailsBefore + 1, mailSender.messagesTo(victim).size)
        verifyFromMail(victim)
        assertEquals(200, loginStatus(victim, OWNER_PASSWORD))
        mockMvc.get("/api/me") { session = squatter }.andExpect {
            status { isOk() }
            jsonPath("$.emails[*].email", not(hasItem(victim)))
        }
        assertEquals(1, claimCount(victim))
    }

    @Test
    fun `an unverified registration does not block the real owner and is removed once the owner verifies`() {
        val victim = uniqueEmail()
        register(victim, SQUATTER_PASSWORD)
        val squatterUserId = assertNotNull(userService.findEmail(victim)).userId

        register(victim, OWNER_PASSWORD)
        val ownerUserId = assertNotNull(userService.findEmail(victim)).userId
        assertTrue(ownerUserId != squatterUserId, "the second registration creates its own pending account")
        assertNotNull(userService.findUser(squatterUserId), "the first pending account keeps its password")

        verifyFromMail(victim)

        assertEquals(200, loginStatus(victim, OWNER_PASSWORD))
        assertEquals(401, loginStatus(victim, SQUATTER_PASSWORD))
        assertNull(userService.findUser(squatterUserId))
        assertEquals(1, claimCount(victim))
    }

    @Test
    fun `a pending verification link of a released claim no longer works`() {
        val email = uniqueEmail()
        register(email, SQUATTER_PASSWORD)
        val firstToken = mailSender.lastTokenSentTo(email)
        register(email, OWNER_PASSWORD)
        val secondToken = mailSender.lastTokenSentTo(email)

        verify(secondToken).andExpect { status { isNoContent() } }
        verify(firstToken).andExpect {
            status { isBadRequest() }
            jsonPath("$.error") { value("invalid_token") }
        }
        assertEquals(200, loginStatus(email, OWNER_PASSWORD))
    }

    @Test
    fun `adding an address another user has only registered succeeds and the verifier owns it`() {
        val email = uniqueEmail()
        register(email)
        val pendingUserId = assertNotNull(userService.findEmail(email)).userId
        val session = registerVerifiedAndLogin()
        val userId = currentUserId(session)
        val mailsBefore = mailSender.messagesTo(email).size

        addEmail(session, email).andExpect {
            status { isCreated() }
            jsonPath("$.email") { value(email) }
            jsonPath("$.verified") { value(false) }
        }
        assertEquals(mailsBefore + 1, mailSender.messagesTo(email).size)

        verifyFromMail(email)
        assertTrue(userEmailService.isVerifiedEmailOf(userId, email))
        assertNull(userService.findUser(pendingUserId))
    }

    @Test
    fun `a verified address is never taken over by add-email`() {
        val owned = uniqueEmail()
        registerVerifiedAndLogin(owned)
        val ownerUserId = assertNotNull(userService.findEmail(owned)).userId
        val other = registerVerifiedAndLogin()
        val otherUserId = currentUserId(other)
        val mailsBefore = mailSender.messagesTo(owned).size

        addEmail(other, owned).andExpect {
            status { isCreated() }
            jsonPath("$.email") { value(owned) }
            jsonPath("$.verified") { value(false) }
        }
        assertEquals(mailsBefore, mailSender.messagesTo(owned).size, "no mail for an address verified elsewhere")

        assertFailsWith<NotFoundException> { emailVerification.sendVerification(claimIdOf(otherUserId, owned)) }
        assertEquals(mailsBefore, mailSender.messagesTo(owned).size, "a queued verification is dropped once the address is verified elsewhere")
        val rawToken = SecureTokens.generate()
        users.insertVerificationToken(SecureTokens.sha256Hex(rawToken), claimIdOf(otherUserId, owned), Instant.now().plus(Duration.ofHours(1)))
        verify(rawToken).andExpect {
            status { isBadRequest() }
            jsonPath("$.error") { value("invalid_token") }
        }
        assertFalse(userEmailService.isVerifiedEmailOf(otherUserId, owned))
        assertTrue(userEmailService.isVerifiedEmailOf(ownerUserId, owned))
        assertEquals(200, loginStatus(owned, PASSWORD))
    }

    @Test
    fun `add-email answers the same for a fresh address and one verified by someone else`() {
        val owned = uniqueEmail()
        registerVerifiedAndLogin(owned)
        val session = registerVerifiedAndLogin()
        val fresh = uniqueEmail()

        val forOwned = addEmail(session, owned).andReturn().response
        val forFresh = addEmail(session, fresh).andReturn().response

        assertEquals(forFresh.status, forOwned.status)
        assertEquals(
            jsonMapper.readTree(forFresh.contentAsString)["verified"],
            jsonMapper.readTree(forOwned.contentAsString)["verified"],
        )
        assertEquals(forFresh.contentAsString.replace(fresh, "x"), forOwned.contentAsString.replace(owned, "x"))
    }

    @Test
    fun `a verified address is never taken over by registration`() {
        val owned = uniqueEmail()
        registerVerifiedAndLogin(owned)
        val mailsBefore = mailSender.messagesTo(owned).size

        register(owned, SQUATTER_PASSWORD)

        assertEquals(mailsBefore, mailSender.messagesTo(owned).size)
        assertEquals(1, claimCount(owned))
        assertEquals(401, loginStatus(owned, SQUATTER_PASSWORD))
        assertEquals(200, loginStatus(owned, PASSWORD))
    }

    @Test
    fun `retention removes stale unverified extra addresses but keeps verified ones`() {
        val session = registerVerifiedAndLogin()
        val userId = currentUserId(session)
        val stale = uniqueEmail()
        val fresh = uniqueEmail()
        addEmail(session, stale).andExpect { status { isCreated() } }
        addEmail(session, fresh).andExpect { status { isCreated() } }
        val longAgo = Instant.now().minus(Duration.ofDays(30)).atOffset(ZoneOffset.UTC)
        jdbc.sql("UPDATE user_email SET created_at = :at WHERE user_id = :userId")
            .param("at", longAgo).param("userId", userId).update()
        jdbc.sql("DELETE FROM email_verification_token WHERE user_email_id = :id")
            .param("id", claimIdOf(userId, stale)).update()

        userService.deleteUnverifiedExtraEmailsCreatedBefore(Instant.now().minus(Duration.ofDays(7)))

        assertEquals(0, claimCount(stale))
        assertEquals(1, claimCount(fresh), "a claim with a live verification link stays")
        assertNotNull(userService.findUser(userId))
        assertEquals(1, jdbc.sql("SELECT count(*) FROM user_email WHERE user_id = :userId AND is_primary")
            .param("userId", userId).query(Int::class.javaObjectType).single())
    }

    private companion object {
        const val OWNER_PASSWORD = "the real owner's password"
        const val SQUATTER_PASSWORD = "the squatter's password"
    }
}
