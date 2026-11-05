package de.progeek.kasper.config

import org.springframework.boot.EnvironmentPostProcessor
import org.springframework.boot.SpringApplication
import org.springframework.core.Ordered
import org.springframework.core.env.ConfigurableEnvironment

/**
 * Fails startup with one clear message listing every required environment variable that is missing,
 * instead of a cryptic placeholder or connection error later on.
 *
 * Runs after config data is loaded, so values may also come from profile-specific config (used by tests).
 * Only variable names are reported, never values.
 */
class RequiredEnvironmentPostProcessor : EnvironmentPostProcessor, Ordered {

    override fun postProcessEnvironment(environment: ConfigurableEnvironment, application: SpringApplication) {
        val missing = REQUIRED_VARIABLES.filter { environment.getProperty(it).isNullOrBlank() }
        if (missing.isNotEmpty()) {
            throw MissingEnvironmentVariablesException(missing)
        }
    }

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
    }
}

class MissingEnvironmentVariablesException(val variables: List<String>) : IllegalStateException(
    "Missing required environment variable(s): ${variables.joinToString(", ")}. " +
        "Set them before starting Kasper (for local development they are provided by .envrc).",
)
