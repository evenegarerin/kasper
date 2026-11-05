package de.progeek.kasper.config

import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.env.YamlPropertySourceLoader
import org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.core.env.MapPropertySource
import org.springframework.core.env.StandardEnvironment
import org.springframework.core.io.ClassPathResource
import org.springframework.mail.javamail.JavaMailSenderImpl
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Checks how the SMTP_* environment variables end up in the auto-configured [JavaMailSenderImpl], using the real
 * `application.yml` (and `application-prod.yml`) but no other configuration. The host environment is removed so
 * variables exported by direnv cannot influence the result.
 */
class MailPropertiesMappingTest {

    private val required = mapOf(
        "SMTP_HOST" to "smtp.example.test",
        "SMTP_PORT" to "587",
        "MAIL_FROM" to "kasper@example.test",
    )

    private fun withMailSender(env: Map<String, String>, prod: Boolean, assertions: (JavaMailSenderImpl) -> Unit) {
        ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(MailSenderAutoConfiguration::class.java))
            .withInitializer { context: ConfigurableApplicationContext ->
                val sources = context.environment.propertySources
                sources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME)
                sources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME)
                val loader = YamlPropertySourceLoader()
                sources.addFirst(loader.load("application.yml", ClassPathResource("application.yml")).single())
                if (prod) {
                    sources.addFirst(loader.load("application-prod.yml", ClassPathResource("application-prod.yml")).single())
                }
                sources.addFirst(MapPropertySource("env", required + env))
            }
            .run { context -> assertions(context.getBean(JavaMailSenderImpl::class.java)) }
    }

    @Test
    fun `defaults keep plain SMTP without auth for Mailpit`() {
        withMailSender(mapOf("SMTP_HOST" to "localhost", "SMTP_PORT" to "1025"), prod = false) { sender ->
            val props = sender.javaMailProperties
            assertEquals("localhost", sender.host)
            assertEquals(1025, sender.port)
            assertTrue(sender.username.isNullOrEmpty(), "no SMTP credentials by default")
            assertEquals("false", props.getProperty("mail.smtp.auth"))
            assertEquals("false", props.getProperty("mail.smtp.starttls.enable"))
            assertEquals("false", props.getProperty("mail.smtp.ssl.enable"))
            assertNull(props.getProperty("mail.smtp.starttls.required"))
            assertEquals("10000", props.getProperty("mail.smtp.connectiontimeout"))
            assertEquals("10000", props.getProperty("mail.smtp.timeout"))
            assertEquals("10000", props.getProperty("mail.smtp.writetimeout"))
            assertEquals("kasper@example.test", props.getProperty("mail.from"))
        }
    }

    @Test
    fun `prod with SMTP_STARTTLS requires STARTTLS and checks the server identity`() {
        val env = mapOf(
            "SMTP_AUTH" to "true",
            "SMTP_STARTTLS" to "true",
            "SMTP_USERNAME" to "fake-user",
            "SMTP_PASSWORD" to "fake-password",
        )
        withMailSender(env, prod = true) { sender ->
            val props = sender.javaMailProperties
            assertEquals(587, sender.port)
            assertEquals("fake-user", sender.username)
            assertEquals("fake-password", sender.password)
            assertEquals("true", props.getProperty("mail.smtp.auth"))
            assertEquals("true", props.getProperty("mail.smtp.starttls.enable"))
            assertEquals("true", props.getProperty("mail.smtp.starttls.required"))
            assertEquals("false", props.getProperty("mail.smtp.ssl.enable"))
            assertEquals("true", props.getProperty("mail.smtp.ssl.checkserveridentity"))
            assertEquals("10000", props.getProperty("mail.smtp.connectiontimeout"))
        }
    }

    @Test
    fun `prod with SMTP_SSL uses implicit TLS without requiring STARTTLS`() {
        withMailSender(mapOf("SMTP_PORT" to "465", "SMTP_SSL" to "true"), prod = true) { sender ->
            val props = sender.javaMailProperties
            assertEquals(465, sender.port)
            assertEquals("true", props.getProperty("mail.smtp.ssl.enable"))
            assertEquals("false", props.getProperty("mail.smtp.starttls.enable"))
            assertEquals("false", props.getProperty("mail.smtp.starttls.required"))
            assertEquals("true", props.getProperty("mail.smtp.ssl.checkserveridentity"))
        }
    }

    @Test
    fun `STARTTLS is not forced outside the prod profile`() {
        withMailSender(mapOf("SMTP_STARTTLS" to "true"), prod = false) { sender ->
            val props = sender.javaMailProperties
            assertEquals("true", props.getProperty("mail.smtp.starttls.enable"))
            assertNull(props.getProperty("mail.smtp.starttls.required"))
        }
    }
}
