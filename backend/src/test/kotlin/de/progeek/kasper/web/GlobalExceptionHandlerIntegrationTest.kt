package de.progeek.kasper.web

import de.progeek.kasper.IntegrationTest
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.delete

class GlobalExceptionHandlerIntegrationTest : IntegrationTest() {

    @Test
    fun `non-numeric path variable returns 400 validation_failed instead of 500`() {
        val session = registerVerifiedAndLogin()
        mockMvc.delete("/api/tokens/abc") {
            this.session = session
            withCsrf()
        }.andExpect {
            status { isBadRequest() }
            jsonPath("$.error") { value("validation_failed") }
            jsonPath("$.message") { value("id: must be of type long") }
        }
    }
}
