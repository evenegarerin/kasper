package de.progeek.kasper.notification

import de.progeek.kasper.matching.TechnologyGraphTest
import org.hamcrest.Matchers.hasSize
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.put
import kotlin.test.assertEquals

class NotificationSettingsIntegrationTest : TechnologyGraphTest() {

    @Autowired
    lateinit var settings: NotificationSettingsService

    private fun currentUserId(session: MockHttpSession): Long =
        jsonMapper.readTree(mockMvc.get("/api/me") { this.session = session }.andReturn().response.contentAsString)["id"].asLong()

    private fun putSettings(session: MockHttpSession, body: String) =
        mockMvc.put("/api/notification-settings") {
            this.session = session
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = body
        }

    @Test
    fun `GET returns the default when nothing is stored`() {
        val session = registerVerifiedAndLogin()
        mockMvc.get("/api/notification-settings") { this.session = session }.andExpect {
            status { isOk() }
            jsonPath("$.defaultMode") { value("FINDINGS_ONLY") }
            jsonPath("$.repos", hasSize<Any>(0))
        }
    }

    @Test
    fun `PUT stores the default and replaces repository overrides`() {
        val session = registerVerifiedAndLogin()
        val userId = currentUserId(session)
        val repoA = createRepository(userId)
        val repoB = createRepository(userId)
        val repoC = createRepository(userId)

        putSettings(session, """{"defaultMode":"DAILY_DIGEST","repos":[{"repositoryId":$repoB,"mode":"OFF"},{"repositoryId":$repoA,"mode":"EVERY_SCAN"}]}""")
            .andExpect {
                status { isOk() }
                jsonPath("$.defaultMode") { value("DAILY_DIGEST") }
                jsonPath("$.repos", hasSize<Any>(2))
                jsonPath("$.repos[0].repositoryId") { value(repoA) }
                jsonPath("$.repos[0].mode") { value("EVERY_SCAN") }
                jsonPath("$.repos[1].repositoryId") { value(repoB) }
                jsonPath("$.repos[1].mode") { value("OFF") }
            }
        assertEquals(NotificationMode.EVERY_SCAN, settings.effectiveMode(userId, repoA))
        assertEquals(NotificationMode.OFF, settings.effectiveMode(userId, repoB))
        assertEquals(NotificationMode.DAILY_DIGEST, settings.effectiveMode(userId, repoC))

        putSettings(session, """{"defaultMode":"EVERY_SCAN","repos":[{"repositoryId":$repoC,"mode":"FINDINGS_ONLY"}]}""")
            .andExpect { status { isOk() } }
        mockMvc.get("/api/notification-settings") { this.session = session }.andExpect {
            jsonPath("$.defaultMode") { value("EVERY_SCAN") }
            jsonPath("$.repos", hasSize<Any>(1))
            jsonPath("$.repos[0].repositoryId") { value(repoC) }
            jsonPath("$.repos[0].mode") { value("FINDINGS_ONLY") }
        }
        assertEquals(NotificationMode.EVERY_SCAN, settings.effectiveMode(userId, repoA))
        assertEquals(NotificationMode.FINDINGS_ONLY, settings.effectiveMode(userId, repoC))
    }

    @Test
    fun `a repository of another user is not found`() {
        val other = createUser()
        val foreignRepo = createRepository(other.id)
        val session = registerVerifiedAndLogin()

        putSettings(session, """{"defaultMode":"OFF","repos":[{"repositoryId":$foreignRepo,"mode":"OFF"}]}""").andExpect {
            status { isNotFound() }
            jsonPath("$.error") { value("not_found") }
        }
        // Nothing was stored.
        mockMvc.get("/api/notification-settings") { this.session = session }.andExpect {
            jsonPath("$.defaultMode") { value("FINDINGS_ONLY") }
        }
    }

    @Test
    fun `invalid modes are rejected`() {
        val session = registerVerifiedAndLogin()
        val userId = currentUserId(session)
        val repo = createRepository(userId)
        putSettings(session, """{"defaultMode":"SOMETIMES","repos":[]}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.error") { value("validation_failed") }
        }
        putSettings(session, """{"defaultMode":"OFF","repos":[{"repositoryId":$repo,"mode":"never"}]}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.error") { value("validation_failed") }
        }
        putSettings(session, """{"defaultMode":"OFF"}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.error") { value("validation_failed") }
        }
    }

    @Test
    fun `PUT requires CSRF and GET requires a session`() {
        val session = registerVerifiedAndLogin()
        mockMvc.put("/api/notification-settings") {
            this.session = session
            contentType = MediaType.APPLICATION_JSON
            content = """{"defaultMode":"OFF","repos":[]}"""
        }.andExpect { status { isForbidden() } }
        mockMvc.get("/api/notification-settings").andExpect { status { isUnauthorized() } }
    }
}
