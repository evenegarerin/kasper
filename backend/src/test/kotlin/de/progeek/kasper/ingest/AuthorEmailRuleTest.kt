package de.progeek.kasper.ingest

import de.progeek.kasper.IntegrationTest
import de.progeek.kasper.common.UploadableEmail
import de.progeek.kasper.web.ApiException
import jakarta.validation.Validator
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.databind.json.JsonMapper
import kotlin.test.assertEquals

class AuthorEmailRuleTest : IntegrationTest() {

    @Autowired
    private lateinit var parser: ScanPayloadParser

    @Autowired
    private lateinit var jsonMapper: JsonMapper

    @Autowired
    private lateinit var validator: Validator

    private data class Account(@field:UploadableEmail val email: String)

    private fun acceptedByAccounts(email: String) = validator.validate(Account(email)).isEmpty()

    private fun acceptedByUploads(email: String): Boolean {
        val body = jsonMapper.writeValueAsBytes(
            mapOf(
                "schemaVersion" to 1,
                "scanner" to mapOf("version" to "hook-v1"),
                "author" to mapOf("email" to email),
                "repository" to mapOf("remoteUrl" to "https://git.example.com/a/b.git", "branch" to "main", "commit" to "3f2c1a9e8b7d6c5f4e3a2b1c0d9e8f7a6b5c4d3e"),
                "technologies" to emptyList<Any>(),
            ),
        )
        return try {
            parser.parse(body)
            true
        } catch (_: ApiException) {
            false
        }
    }

    @Test
    fun `account emails follow exactly the author email rule of uploads`() {
        val expected = mapOf(
            "x@example.com" to true,
            "X@EXAMPLE.COM" to true,
            "first.last+tag@sub.example.org" to true,
            "x@kasper.localhost" to true,
            "demo@kasper.dev" to true,
            "x@example.test" to false,
            "x@example.invalid" to false,
            "x@example" to true,
            "not-an-email" to false,
            "x@@example.com" to false,
            "x @example.com" to false,
        )
        expected.keys.forEach { email ->
            assertEquals(acceptedByUploads(email), acceptedByAccounts(email), "rules disagree on $email")
        }
        expected.forEach { (email, valid) ->
            assertEquals(valid, acceptedByAccounts(email), email)
        }
    }
}
