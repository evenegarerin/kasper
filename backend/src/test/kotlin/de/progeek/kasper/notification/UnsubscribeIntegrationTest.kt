package de.progeek.kasper.notification

import de.progeek.kasper.matching.TechnologyGraphTest
import org.hamcrest.Matchers.hasSize
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UnsubscribeIntegrationTest : TechnologyGraphTest() {

    @Autowired
    lateinit var outbox: NotificationOutbox

    @Autowired
    lateinit var mailer: OutboxMailer

    @Autowired
    lateinit var hookVersions: HookVersionService

    @Autowired
    lateinit var settings: NotificationSettingsService

    private fun currentUserId(session: MockHttpSession): Long =
        jsonMapper.readTree(mockMvc.get("/api/me") { this.session = session }.andReturn().response.contentAsString)["id"].asLong()

    private fun unsubscribeTokenOf(userId: Long): String {
        outbox.enqueue(userId, NotificationKind.HOOK_UPDATE, HookUpdatePayload(99))
        mailer.sendPending()
        return checkNotNull(
            jdbc.sql("SELECT unsubscribe_token FROM users WHERE id = :id").param("id", userId)
                .query(String::class.java).list().firstOrNull(),
        )
    }

    private fun expectAllOff(session: MockHttpSession) {
        mockMvc.get("/api/notification-settings") { this.session = session }.andExpect {
            status { isOk() }
            jsonPath("$.defaultMode") { value("OFF") }
            jsonPath("$.repos[?(@.mode == 'ON')]", hasSize<Any>(0))
        }
    }

    private fun userWithOnSettings(): Triple<MockHttpSession, Long, List<Long>> {
        val session = registerVerifiedAndLogin()
        val userId = currentUserId(session)
        val onRepo = createRepository(userId)
        val offRepo = createRepository(userId)
        setMode(userId, null, NotificationMode.ON)
        setMode(userId, onRepo, NotificationMode.ON)
        setMode(userId, offRepo, NotificationMode.OFF)
        return Triple(session, userId, listOf(onRepo, offRepo))
    }

    @Test
    fun `the web unsubscribe turns all notification mail off without a session or CSRF token`() {
        val (session, userId, repos) = userWithOnSettings()
        val token = unsubscribeTokenOf(userId)
        outbox.enqueue(userId, NotificationKind.HOOK_UPDATE, HookUpdatePayload(100))

        mockMvc.post("/api/unsubscribe") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"token":"$token"}"""
        }.andExpect {
            status { isNoContent() }
        }

        expectAllOff(session)
        repos.forEach { assertEquals(NotificationMode.OFF, settings.effectiveMode(userId, it)) }
        assertTrue(notificationsOf(userId).all { it.sent }, "pending notification mails are discarded")
    }

    @Test
    fun `an unknown, missing or blank token is rejected with invalid_token`() {
        listOf("""{"token":"not-a-real-token"}""", "{}", """{"token":""}""", """{"token":null}""").forEach { body ->
            mockMvc.post("/api/unsubscribe") {
                contentType = MediaType.APPLICATION_JSON
                content = body
            }.andExpect {
                status { isBadRequest() }
                jsonPath("$.error") { value("invalid_token") }
                jsonPath("$.message") { isNotEmpty() }
            }
        }
    }

    @Test
    fun `one-click unsubscribe works without a session or CSRF token and has the same effect`() {
        val (session, userId, repos) = userWithOnSettings()
        val token = unsubscribeTokenOf(userId)

        mockMvc.post("/api/unsubscribe/one-click") {
            param("token", token)
            contentType = MediaType.APPLICATION_FORM_URLENCODED
            content = "List-Unsubscribe=One-Click"
        }.andExpect {
            status { isOk() }
        }

        expectAllOff(session)
        repos.forEach { assertEquals(NotificationMode.OFF, settings.effectiveMode(userId, it)) }
    }

    @Test
    fun `one-click unsubscribe answers 200 for unknown or missing tokens so mail clients do not retry`() {
        mockMvc.post("/api/unsubscribe/one-click?token=unknown-token") {
            contentType = MediaType.APPLICATION_FORM_URLENCODED
            content = "List-Unsubscribe=One-Click"
        }.andExpect { status { isOk() } }

        mockMvc.post("/api/unsubscribe/one-click") {
            contentType = MediaType.APPLICATION_FORM_URLENCODED
            content = "List-Unsubscribe=One-Click"
        }.andExpect { status { isOk() } }
    }

    @Test
    fun `unsubscribing twice keeps everything off`() {
        val (session, userId, _) = userWithOnSettings()
        val token = unsubscribeTokenOf(userId)

        repeat(2) {
            mockMvc.post("/api/unsubscribe/one-click?token=$token") {
                contentType = MediaType.APPLICATION_FORM_URLENCODED
                content = "List-Unsubscribe=One-Click"
            }.andExpect { status { isOk() } }
        }
        mockMvc.post("/api/unsubscribe") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"token":"$token"}"""
        }.andExpect { status { isNoContent() } }

        expectAllOff(session)
    }

    @Test
    fun `unsubscribed users get no hook update notices and no warnings`() {
        val (_, userId, repos) = userWithOnSettings()
        val token = unsubscribeTokenOf(userId)
        createScan(createBranch(repos.first()), "hook-v1")
        val subscribed = createUser()
        createScan(createBranch(createRepository(subscribed.id)), "hook-v1")

        mockMvc.post("/api/unsubscribe/one-click?token=$token") {
            contentType = MediaType.APPLICATION_FORM_URLENCODED
            content = "List-Unsubscribe=One-Click"
        }.andExpect { status { isOk() } }
        val before = notificationsOf(userId).size
        hookVersions.notifyOutdatedUsers(77)

        assertEquals(before, notificationsOf(userId).size, "no hook update notice for an unsubscribed user")
        assertEquals(listOf(NotificationKind.HOOK_UPDATE), notificationsOf(subscribed.id).map { it.kind })
        repos.forEach { assertEquals(NotificationMode.OFF, settings.effectiveMode(userId, it)) }
    }

    @Test
    fun `transactional mails still reach unsubscribed users`() {
        val email = uniqueEmail()
        val session = registerVerifiedAndLogin(email)
        val token = unsubscribeTokenOf(currentUserId(session))
        mockMvc.post("/api/unsubscribe") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"token":"$token"}"""
        }.andExpect { status { isNoContent() } }
        val sentBefore = mailSender.messagesTo(email).size

        mockMvc.post("/api/auth/password-reset/request") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email"}"""
        }

        val messages = mailSender.messagesTo(email)
        assertEquals(sentBefore + 1, messages.size)
        assertEquals(null, messages.last().getHeader("List-Unsubscribe"))
    }
}
