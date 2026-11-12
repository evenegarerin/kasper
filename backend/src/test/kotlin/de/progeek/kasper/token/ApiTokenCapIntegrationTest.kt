package de.progeek.kasper.token

import de.progeek.kasper.IntegrationTest
import de.progeek.kasper.config.KasperProperties
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.post
import tools.jackson.databind.json.JsonMapper

class ApiTokenCapIntegrationTest : IntegrationTest() {

    @Autowired
    lateinit var properties: KasperProperties

    @Autowired
    lateinit var jsonMapper: JsonMapper

    private fun createToken(session: MockHttpSession, name: String): ResultActionsDsl =
        mockMvc.post("/api/tokens") {
            this.session = session
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"name":"$name"}"""
        }

    @Test
    fun `creating more API tokens than the per-user cap is answered with 409 conflict`() {
        val session = registerVerifiedAndLogin()
        val max = properties.apiTokens.maxPerUser
        val ids = (1..max).map { n ->
            val body = createToken(session, "token $n").andExpect { status { isCreated() } }.andReturn().response.contentAsString
            jsonMapper.readTree(body)["id"].asLong()
        }

        createToken(session, "one too many").andExpect {
            status { isConflict() }
            jsonPath("$.error") { value("conflict") }
        }

        mockMvc.delete("/api/tokens/${ids.first()}") {
            this.session = session
            withCsrf()
        }.andExpect { status { isNoContent() } }
        createToken(session, "replacement").andExpect { status { isCreated() } }

        val other = registerVerifiedAndLogin()
        createToken(other, "unaffected").andExpect { status { isCreated() } }
    }
}
