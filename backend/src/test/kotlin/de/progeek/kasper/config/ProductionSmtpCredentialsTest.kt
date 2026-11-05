package de.progeek.kasper.config

import de.progeek.kasper.KasperApplication
import org.junit.jupiter.api.Test
import org.springframework.boot.SpringApplication
import org.springframework.boot.WebApplicationType
import org.springframework.mock.env.MockEnvironment
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** With the `prod` profile, `SMTP_AUTH=true` without credentials must stop startup, naming only the variables. */
class ProductionSmtpCredentialsTest {

    private val secret = "fake-secret-value-123"

    private val required = mapOf(
        "DATABASE_URL" to "jdbc:postgresql://localhost:1/never-connected",
        "DATABASE_USERNAME" to "fake-user",
        "DATABASE_PASSWORD" to "fake-db-password",
        "SMTP_HOST" to "smtp.example.test",
        "SMTP_PORT" to "587",
        "MAIL_FROM" to "kasper@example.test",
        "APP_BASE_URL" to "https://kasper.example.test",
    )

    private fun environment(vararg profiles: String, values: Map<String, String>) = MockEnvironment().apply {
        setActiveProfiles(*profiles)
        (required + values).forEach { (key, value) -> setProperty(key, value) }
    }

    private fun postProcess(environment: MockEnvironment) =
        RequiredEnvironmentPostProcessor().postProcessEnvironment(environment, SpringApplication())

    @Test
    fun `prod startup fails when SMTP_AUTH is true and the username is blank`() {
        // Command-line arguments outrank OS environment variables, so direnv exports cannot interfere.
        val args = (required + mapOf("SMTP_AUTH" to "true", "SMTP_USERNAME" to " ", "SMTP_PASSWORD" to secret))
            .map { (key, value) -> "--$key=$value" } + "--spring.profiles.active=prod"
        val application = SpringApplication(KasperApplication::class.java).apply {
            setWebApplicationType(WebApplicationType.NONE)
            setLogStartupInfo(false)
        }

        val ex = assertFailsWith<MissingEnvironmentVariablesException> { application.run(*args.toTypedArray()).close() }

        assertEquals(listOf("SMTP_USERNAME"), ex.variables)
        assertTrue(ex.message.orEmpty().contains("SMTP_USERNAME"))
        assertFalse(ex.message.orEmpty().contains(secret), "the error must never contain a secret value")
    }

    @Test
    fun `prod lists both credentials when both are missing`() {
        val ex = assertFailsWith<MissingEnvironmentVariablesException> {
            postProcess(environment("prod", values = mapOf("SMTP_AUTH" to "TRUE")))
        }
        assertEquals(listOf("SMTP_USERNAME", "SMTP_PASSWORD"), ex.variables)
    }

    @Test
    fun `prod starts with credentials or without SMTP auth`() {
        postProcess(environment("prod", values = mapOf("SMTP_AUTH" to "true", "SMTP_USERNAME" to "u", "SMTP_PASSWORD" to secret)))
        postProcess(environment("prod", values = mapOf("SMTP_AUTH" to "false")))
        postProcess(environment("prod", values = emptyMap()))
    }

    @Test
    fun `credentials are not required outside prod (Mailpit accepts any)`() {
        postProcess(environment(values = mapOf("SMTP_AUTH" to "true")))
    }
}
