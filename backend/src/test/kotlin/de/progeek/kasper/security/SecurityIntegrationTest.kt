package de.progeek.kasper.security

import de.progeek.kasper.IntegrationTest
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SecurityIntegrationTest : IntegrationTest() {

    @Test
    fun `protected API returns 401 JSON without a session`() {
        mockMvc.get("/api/me").andExpect {
            status { isUnauthorized() }
            content { contentTypeCompatibleWith(MediaType.APPLICATION_JSON) }
            jsonPath("$.error") { value("unauthorized") }
            jsonPath("$.message") { isString() }
            header { doesNotExist("Location") }
        }
        mockMvc.get("/api/tokens").andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `POST to tokens requires a CSRF token`() {
        val session = registerVerifiedAndLogin()
        mockMvc.post("/api/tokens") {
            this.session = session
            contentType = MediaType.APPLICATION_JSON
            content = """{"name":"no csrf"}"""
        }.andExpect {
            status { isForbidden() }
            jsonPath("$.error") { value("invalid_csrf_token") }
        }
    }

    @Test
    fun `SPA flow - raw XSRF-TOKEN cookie value is accepted in the X-XSRF-TOKEN header`() {
        val session = registerVerifiedAndLogin()
        val csrfResponse = mockMvc.get("/api/csrf") { this.session = session }
            .andExpect { status { isNoContent() } }
            .andReturn().response
        val cookie = assertNotNull(csrfResponse.getCookie("XSRF-TOKEN"))
        assertTrue(!cookie.isHttpOnly)

        mockMvc.post("/api/tokens") {
            this.session = session
            cookie(cookie)
            header("X-XSRF-TOKEN", cookie.value)
            contentType = MediaType.APPLICATION_JSON
            content = """{"name":"spa"}"""
        }.andExpect { status { isCreated() } }
    }

    @Test
    fun `scan ingest endpoint is not blocked by authentication or CSRF`() {
        mockMvc.post("/api/v1/scans") {
            header("Authorization", "Bearer kspr_whatever")
            contentType = MediaType.APPLICATION_JSON
            content = "{}"
        }.andExpect {
            // The controller's own token check answers (security's 401 would say "unauthorized"; CSRF would be 403).
            status { isUnauthorized() }
            jsonPath("$.error") { value("invalid_token") }
        }
    }

    @Test
    fun `health endpoint is public`() {
        mockMvc.get("/actuator/health").andExpect { status { isOk() } }
    }
}
