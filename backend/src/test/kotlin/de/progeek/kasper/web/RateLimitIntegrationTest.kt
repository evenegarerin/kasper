package de.progeek.kasper.web

import de.progeek.kasper.IntegrationTest
import de.progeek.kasper.MutableClock
import de.progeek.kasper.notification.NotificationSettingsService
import de.progeek.kasper.user.UserService
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.MockHttpServletRequestDsl
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import tools.jackson.databind.json.JsonMapper
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@TestPropertySource(
    properties = [
        "kasper.rate-limit.mail-per-address.max=2",
        "kasper.rate-limit.mail-per-client.max=4",
        "kasper.rate-limit.login-per-account-and-client.max=3",
        "kasper.rate-limit.login-per-account.max=5",
        "kasper.rate-limit.password-per-client.max=8",
        "kasper.rate-limit.password-confirm-per-user.max=3",
        "kasper.rate-limit.unsubscribe-per-client.max=2",
    ],
)
class RateLimitIntegrationTest : IntegrationTest() {

    @TestConfiguration(proxyBeanMethods = false)
    class MutableClockConfiguration {
        @Bean
        @Primary
        fun mutableClock(): MutableClock = MutableClock(Instant.now())
    }

    @Autowired
    lateinit var clock: MutableClock

    @Autowired
    lateinit var userService: UserService

    @Autowired
    lateinit var notificationSettings: NotificationSettingsService

    @Autowired
    lateinit var jsonMapper: JsonMapper

    private fun MockHttpServletRequestDsl.from(clientIp: String) {
        with { request ->
            request.remoteAddr = clientIp
            request
        }
    }

    private fun registerFrom(clientIp: String, email: String): ResultActionsDsl =
        mockMvc.post("/api/auth/register") {
            from(clientIp)
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email","password":"$PASSWORD"}"""
        }

    private fun resetFrom(clientIp: String, email: String): ResultActionsDsl =
        mockMvc.post("/api/auth/password-reset/request") {
            from(clientIp)
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email"}"""
        }

    private fun loginFrom(clientIp: String, email: String, password: String): ResultActionsDsl =
        mockMvc.post("/api/auth/login") {
            from(clientIp)
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email","password":"$password"}"""
        }

    private fun addEmailFrom(clientIp: String, session: MockHttpSession, email: String): ResultActionsDsl =
        mockMvc.post("/api/me/emails") {
            from(clientIp)
            this.session = session
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email"}"""
        }

    private fun deleteAccountFrom(clientIp: String, session: MockHttpSession, password: String): ResultActionsDsl =
        mockMvc.delete("/api/me") {
            from(clientIp)
            this.session = session
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"password":"$password"}"""
        }

    private fun ResultActionsDsl.andExpectRateLimited(): ResultActionsDsl = andExpect {
        status { isTooManyRequests() }
        jsonPath("$.error") { value("rate_limited") }
        jsonPath("$.message") { isNotEmpty() }
        header { exists("Retry-After") }
    }

    private fun verifiedSession(email: String = uniqueEmail()): MockHttpSession {
        registerFrom(nextIp(), email).andExpect { status { isCreated() } }
        verifyFromMail(email)
        val session = mockMvc.post("/api/auth/login") {
            from(nextIp())
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email","password":"$PASSWORD"}"""
        }.andExpect { status { isOk() } }.andReturn().request.getSession(false) as MockHttpSession
        return session
    }

    private fun currentUserId(session: MockHttpSession): Long =
        jsonMapper.readTree(mockMvc.get("/api/me") { this.session = session }.andReturn().response.contentAsString)["id"].asLong()

    private fun mailsTo(email: String) = mailSender.messagesTo(email).size

    @Test
    fun `register is limited per client with 429 and recovers after the window`() {
        val ip = nextIp()
        repeat(MAIL_PER_CLIENT) { registerFrom(ip, uniqueEmail()).andExpect { status { isCreated() } } }

        val blocked = uniqueEmail()
        val retryAfter = registerFrom(ip, blocked).andExpectRateLimited()
            .andReturn().response.getHeader("Retry-After")
        assertEquals(Duration.ofHours(1).toSeconds(), assertNotNull(retryAfter).toLong())
        assertEquals(0, mailsTo(blocked))
        registerFrom(nextIp(), uniqueEmail()).andExpect { status { isCreated() } }

        clock.advance(Duration.ofHours(1).plusSeconds(1))
        registerFrom(ip, blocked).andExpect { status { isCreated() } }
        assertEquals(1, mailsTo(blocked))
    }

    @Test
    fun `register mails a target address at most the per-address limit and still answers 201`() {
        val email = uniqueEmail()
        repeat(MAIL_PER_ADDRESS) { registerFrom(nextIp(), email).andExpect { status { isCreated() } } }
        assertEquals(MAIL_PER_ADDRESS, mailsTo(email))

        registerFrom(nextIp(), email).andExpect {
            status { isCreated() }
            content { string("") }
        }
        assertEquals(MAIL_PER_ADDRESS, mailsTo(email))

        clock.advance(Duration.ofHours(1).plusSeconds(1))
        registerFrom(nextIp(), email).andExpect { status { isCreated() } }
        assertEquals(MAIL_PER_ADDRESS + 1, mailsTo(email))
    }

    @Test
    fun `password reset answers 204 alike for known, unknown and over-limit addresses`() {
        val known = uniqueEmail()
        verifiedSession(known)
        clock.advance(Duration.ofHours(1).plusSeconds(1))
        val mailsBefore = mailsTo(known)

        val responses = mutableListOf<String>()
        repeat(MAIL_PER_ADDRESS + 2) {
            responses += resetFrom(nextIp(), known).andExpect { status { isNoContent() } }
                .andReturn().response.contentAsString
        }
        assertEquals(mailsBefore + MAIL_PER_ADDRESS, mailsTo(known))

        val unknown = uniqueEmail()
        responses += resetFrom(nextIp(), unknown).andExpect { status { isNoContent() } }
            .andReturn().response.contentAsString
        assertEquals(0, mailsTo(unknown))
        assertEquals(setOf(""), responses.toSet())

        clock.advance(Duration.ofHours(1).plusSeconds(1))
        resetFrom(nextIp(), known).andExpect { status { isNoContent() } }
        assertEquals(mailsBefore + MAIL_PER_ADDRESS + 1, mailsTo(known))
    }

    @Test
    fun `password reset is limited per client with 429 whether or not the address exists`() {
        val ip = nextIp()
        repeat(MAIL_PER_CLIENT) { resetFrom(ip, uniqueEmail()).andExpect { status { isNoContent() } } }
        resetFrom(ip, uniqueEmail()).andExpectRateLimited()

        clock.advance(Duration.ofHours(1).plusSeconds(1))
        resetFrom(ip, uniqueEmail()).andExpect { status { isNoContent() } }
    }

    @Test
    fun `add-email is limited per address silently and per client with 429`() {
        val session = verifiedSession()
        val ip = nextIp()
        val extra = uniqueEmail()

        repeat(MAIL_PER_ADDRESS + 1) {
            addEmailFrom(ip, session, extra).andExpect {
                status { isCreated() }
                jsonPath("$.email") { value(extra) }
                jsonPath("$.verified") { value(false) }
            }
        }
        assertEquals(MAIL_PER_ADDRESS, mailsTo(extra))

        addEmailFrom(ip, session, uniqueEmail()).andExpect { status { isCreated() } }
        addEmailFrom(ip, session, uniqueEmail()).andExpectRateLimited()

        clock.advance(Duration.ofHours(1).plusSeconds(1))
        addEmailFrom(ip, session, extra).andExpect { status { isCreated() } }
        assertEquals(MAIL_PER_ADDRESS + 1, mailsTo(extra))
    }

    @Test
    fun `add-email is limited per user across clients`() {
        val session = verifiedSession()
        repeat(MAIL_PER_CLIENT) { addEmailFrom(nextIp(), session, uniqueEmail()).andExpect { status { isCreated() } } }
        addEmailFrom(nextIp(), session, uniqueEmail()).andExpectRateLimited()
    }

    @Test
    fun `login failures are limited per account and client and recover after the window`() {
        val email = uniqueEmail()
        verifiedSession(email)
        val ip = nextIp()
        repeat(LOGIN_PER_ACCOUNT_AND_CLIENT) {
            loginFrom(ip, email, WRONG_PASSWORD).andExpect { status { isUnauthorized() } }
        }
        loginFrom(ip, email, PASSWORD).andExpectRateLimited()
        loginFrom(nextIp(), email, PASSWORD).andExpect { status { isOk() } }

        clock.advance(Duration.ofMinutes(15).plusSeconds(1))
        loginFrom(ip, email, PASSWORD).andExpect { status { isOk() } }
    }

    @Test
    fun `login failures are limited per account across clients`() {
        val email = uniqueEmail()
        verifiedSession(email)
        repeat(LOGIN_PER_ACCOUNT) {
            loginFrom(nextIp(), email, WRONG_PASSWORD).andExpect { status { isUnauthorized() } }
        }
        loginFrom(nextIp(), email, PASSWORD).andExpectRateLimited()

        clock.advance(Duration.ofHours(1).plusSeconds(1))
        loginFrom(nextIp(), email, PASSWORD).andExpect { status { isOk() } }
    }

    @Test
    fun `login failures are limited per client across accounts`() {
        val ip = nextIp()
        repeat(PASSWORD_PER_CLIENT) {
            loginFrom(ip, uniqueEmail(), WRONG_PASSWORD).andExpect { status { isUnauthorized() } }
        }
        val email = uniqueEmail()
        verifiedSession(email)
        loginFrom(ip, email, PASSWORD).andExpectRateLimited()

        clock.advance(Duration.ofHours(1).plusSeconds(1))
        loginFrom(ip, email, PASSWORD).andExpect { status { isOk() } }
    }

    @Test
    fun `deleting the account cannot brute-force the password`() {
        val session = verifiedSession()
        val userId = currentUserId(session)
        val ip = nextIp()

        repeat(PASSWORD_CONFIRM_PER_USER) {
            deleteAccountFrom(ip, session, WRONG_PASSWORD).andExpect {
                status { isForbidden() }
                jsonPath("$.error") { value("invalid_password") }
            }
        }
        deleteAccountFrom(nextIp(), session, PASSWORD).andExpectRateLimited()
        assertNotNull(userService.findUser(userId))

        clock.advance(Duration.ofMinutes(15).plusSeconds(1))
        deleteAccountFrom(ip, session, PASSWORD).andExpect { status { isNoContent() } }
        assertNull(userService.findUser(userId))
    }

    @Test
    fun `failed delete-account passwords count towards the client's login limit`() {
        val ip = nextIp()
        repeat(PASSWORD_PER_CLIENT / PASSWORD_CONFIRM_PER_USER) {
            val session = verifiedSession()
            repeat(PASSWORD_CONFIRM_PER_USER) {
                deleteAccountFrom(ip, session, WRONG_PASSWORD).andExpect { status { isForbidden() } }
            }
        }
        repeat(PASSWORD_PER_CLIENT % PASSWORD_CONFIRM_PER_USER) {
            loginFrom(ip, uniqueEmail(), WRONG_PASSWORD).andExpect { status { isUnauthorized() } }
        }
        val email = uniqueEmail()
        verifiedSession(email)
        loginFrom(ip, email, PASSWORD).andExpectRateLimited()
    }

    @Test
    fun `the web unsubscribe is limited per client with 429`() {
        val ip = nextIp()
        repeat(UNSUBSCRIBE_PER_CLIENT) {
            mockMvc.post("/api/unsubscribe") {
                from(ip)
                contentType = MediaType.APPLICATION_JSON
                content = """{"token":"not-a-real-token"}"""
            }.andExpect { status { isBadRequest() } }
        }
        mockMvc.post("/api/unsubscribe") {
            from(ip)
            contentType = MediaType.APPLICATION_JSON
            content = """{"token":"not-a-real-token"}"""
        }.andExpectRateLimited()

        clock.advance(Duration.ofHours(1).plusSeconds(1))
        mockMvc.post("/api/unsubscribe") {
            from(ip)
            contentType = MediaType.APPLICATION_JSON
            content = """{"token":"not-a-real-token"}"""
        }.andExpect { status { isBadRequest() } }
    }

    @Test
    fun `one-click unsubscribe always answers 200 and silently drops requests over the limit`() {
        val userId = currentUserId(verifiedSession())
        val token = checkNotNull(userService.findNotificationRecipient(userId).unsubscribeToken)
        val ip = nextIp()
        val oneClick = { unsubscribeToken: String ->
            mockMvc.post("/api/unsubscribe/one-click") {
                from(ip)
                param("token", unsubscribeToken)
                contentType = MediaType.APPLICATION_FORM_URLENCODED
                content = "List-Unsubscribe=One-Click"
            }.andExpect {
                status { isOk() }
                header { doesNotExist("Retry-After") }
            }
        }

        repeat(UNSUBSCRIBE_PER_CLIENT) { oneClick("unknown-token") }
        oneClick(token)
        assertEquals("ON", notificationSettings.get(userId).defaultMode)

        clock.advance(Duration.ofHours(1).plusSeconds(1))
        oneClick(token)
        assertEquals("OFF", notificationSettings.get(userId).defaultMode)
    }

    private companion object {
        const val MAIL_PER_ADDRESS = 2
        const val MAIL_PER_CLIENT = 4
        const val LOGIN_PER_ACCOUNT_AND_CLIENT = 3
        const val LOGIN_PER_ACCOUNT = 5
        const val PASSWORD_PER_CLIENT = 8
        const val PASSWORD_CONFIRM_PER_USER = 3
        const val UNSUBSCRIBE_PER_CLIENT = 2
        const val WRONG_PASSWORD = "wrong password!!"

        private val ipCounter = AtomicInteger()

        fun nextIp(): String {
            val n = ipCounter.incrementAndGet()
            return "10.${(n shr 16) and 255}.${(n shr 8) and 255}.${n and 255}"
        }
    }
}
