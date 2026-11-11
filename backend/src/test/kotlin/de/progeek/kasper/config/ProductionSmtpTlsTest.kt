package de.progeek.kasper.config

import de.progeek.kasper.KasperApplication
import org.junit.jupiter.api.Test
import org.springframework.boot.SpringApplication
import org.springframework.boot.WebApplicationType
import org.springframework.mock.env.MockEnvironment
import kotlin.test.assertContains
import kotlin.test.assertFailsWith

class ProductionSmtpTlsTest {

    private val required = mapOf(
        "DATABASE_URL" to "jdbc:postgresql://localhost:1/never-connected",
        "DATABASE_USERNAME" to "fake-user",
        "DATABASE_PASSWORD" to "fake-db-password",
        "SMTP_HOST" to "smtp.example.test",
        "SMTP_PORT" to "587",
        "MAIL_FROM" to "kasper@example.test",
        "APP_BASE_URL" to "https://kasper.example.test",
    )

    private fun postProcess(vararg profiles: String, values: Map<String, String> = emptyMap()) {
        val environment = MockEnvironment().apply {
            setActiveProfiles(*profiles)
            (required + values).forEach { (key, value) -> setProperty(key, value) }
        }
        RequiredEnvironmentPostProcessor().postProcessEnvironment(environment, SpringApplication())
    }

    @Test
    fun `prod startup fails without STARTTLS or implicit TLS`() {
        val args = (required + mapOf("SMTP_STARTTLS" to "false", "SMTP_SSL" to "false"))
            .map { (key, value) -> "--$key=$value" } + "--spring.profiles.active=prod"
        val application = SpringApplication(KasperApplication::class.java).apply {
            setWebApplicationType(WebApplicationType.NONE)
            setLogStartupInfo(false)
        }

        val ex = assertFailsWith<InsecureSmtpConfigurationException> { application.run(*args.toTypedArray()).close() }

        assertContains(ex.message.orEmpty(), "SMTP_STARTTLS=true")
    }

    @Test
    fun `prod rejects unset, false and non-boolean TLS settings`() {
        assertFailsWith<InsecureSmtpConfigurationException> { postProcess("prod") }
        assertFailsWith<InsecureSmtpConfigurationException> {
            postProcess("prod", values = mapOf("SMTP_STARTTLS" to "false", "SMTP_SSL" to "false", "SMTP_ALLOW_PLAINTEXT" to "false"))
        }
        assertFailsWith<InsecureSmtpConfigurationException> {
            postProcess("prod", values = mapOf("SMTP_STARTTLS" to "yes", "SMTP_ALLOW_PLAINTEXT" to "1"))
        }
    }

    @Test
    fun `prod starts with required STARTTLS, implicit TLS or the explicit plaintext escape hatch`() {
        postProcess("prod", values = mapOf("SMTP_STARTTLS" to "true"))
        postProcess("prod", values = mapOf("SMTP_STARTTLS" to " TRUE "))
        postProcess("prod", values = mapOf("SMTP_SSL" to "true", "SMTP_PORT" to "465"))
        postProcess("prod", values = mapOf("SMTP_STARTTLS" to "false", "SMTP_ALLOW_PLAINTEXT" to "true"))
    }

    @Test
    fun `TLS is not enforced outside prod (Mailpit in dev and tests)`() {
        postProcess()
        postProcess("dev")
    }
}
