package de.progeek.kasper

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.context.ActiveProfiles
import jakarta.servlet.http.Cookie
import org.springframework.test.web.servlet.MockHttpServletRequestDsl
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import java.util.UUID

/**
 * Base class for full-context integration tests. Keep the configuration identical across subclasses so the
 * Spring context (and the PostgreSQL container) is shared. Tests isolate data by using unique emails.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration::class)
abstract class IntegrationTest {

    @Autowired
    protected lateinit var mockMvc: MockMvc

    @Autowired
    protected lateinit var mailSender: CapturingMailSender

    /**
     * Adds a valid CSRF cookie and the matching `X-XSRF-TOKEN` header, exactly like the SPA does.
     * Don't use spring-security-test's `csrf()` post-processor here: it permanently replaces the shared
     * CsrfFilter's repository with a session-based one, which breaks the cookie-based flow for later tests.
     */
    protected fun MockHttpServletRequestDsl.withCsrf() {
        val cookie = fetchCsrfCookie()
        cookie(cookie)
        header("X-XSRF-TOKEN", cookie.value)
    }

    protected fun fetchCsrfCookie(): Cookie =
        checkNotNull(mockMvc.get("/api/csrf").andReturn().response.getCookie("XSRF-TOKEN")) { "No XSRF-TOKEN cookie" }

    protected fun uniqueEmail(): String = "user-${UUID.randomUUID()}@example.com"

    protected fun register(email: String, password: String = PASSWORD) {
        mockMvc.post("/api/auth/register") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email","password":"$password"}"""
        }.andExpect { status { isCreated() } }
    }

    protected fun verifyFromMail(email: String) {
        val token = mailSender.lastTokenSentTo(email)
        mockMvc.post("/api/auth/verify") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"token":"$token"}"""
        }.andExpect { status { isNoContent() } }
    }

    protected fun login(email: String, password: String = PASSWORD): MockHttpSession {
        val result = mockMvc.post("/api/auth/login") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email","password":"$password"}"""
        }.andExpect { status { isOk() } }.andReturn()
        return result.request.getSession(false) as MockHttpSession
    }

    protected fun registerVerifiedAndLogin(email: String = uniqueEmail()): MockHttpSession {
        register(email)
        verifyFromMail(email)
        return login(email)
    }

    companion object {
        const val PASSWORD = "correct horse battery"
    }
}
