package de.progeek.kasper.dev

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * Demo account seeded by [DemoDataSeeder] with the `dev` profile (`kasper.demo.*`, bound in `application-dev.yml`
 * from `DEMO_USER_EMAIL`, `DEMO_USER_PASSWORD` and `DEMO_API_TOKEN`). Blank means not configured.
 */
@ConfigurationProperties(prefix = "kasper.demo")
data class DemoProperties(
    val email: String? = null,
    val password: String? = null,
    val apiToken: String? = null,
)
