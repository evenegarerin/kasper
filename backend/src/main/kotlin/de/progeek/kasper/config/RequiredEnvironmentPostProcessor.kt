package de.progeek.kasper.config

import org.springframework.boot.EnvironmentPostProcessor
import org.springframework.boot.SpringApplication
import org.springframework.core.Ordered
import org.springframework.core.env.ConfigurableEnvironment
import org.springframework.core.env.Profiles

class RequiredEnvironmentPostProcessor : EnvironmentPostProcessor, Ordered {

    override fun postProcessEnvironment(environment: ConfigurableEnvironment, application: SpringApplication) {
        val missing = REQUIRED_VARIABLES.filter { environment.getProperty(it).isNullOrBlank() }
        if (missing.isNotEmpty()) {
            throw MissingEnvironmentVariablesException(missing)
        }
        if (environment.acceptsProfiles(Profiles.of(PRODUCTION_PROFILE)) && smtpAuthEnabled(environment)) {
            val missingCredentials = SMTP_CREDENTIAL_VARIABLES.filter { environment.getProperty(it).isNullOrBlank() }
            if (missingCredentials.isNotEmpty()) {
                throw MissingEnvironmentVariablesException(missingCredentials, "SMTP_AUTH=true requires SMTP credentials")
            }
        }
    }

    private fun smtpAuthEnabled(environment: ConfigurableEnvironment): Boolean =
        environment.getProperty("SMTP_AUTH")?.trim().equals("true", ignoreCase = true)

    override fun getOrder(): Int = Ordered.LOWEST_PRECEDENCE

    companion object {
        val REQUIRED_VARIABLES = listOf(
            "DATABASE_URL",
            "DATABASE_USERNAME",
            "DATABASE_PASSWORD",
            "SMTP_HOST",
            "SMTP_PORT",
            "MAIL_FROM",
            "APP_BASE_URL",
        )

        val SMTP_CREDENTIAL_VARIABLES = listOf("SMTP_USERNAME", "SMTP_PASSWORD")

        const val PRODUCTION_PROFILE = "prod"
    }
}

class MissingEnvironmentVariablesException(
    val variables: List<String>,
    reason: String? = null,
) : IllegalStateException(
    "Missing required environment variable(s): ${variables.joinToString(", ")}" +
        (reason?.let { " ($it)" } ?: "") + ". " +
        "Set them before starting Kasper (for local development they are provided by .envrc).",
)
