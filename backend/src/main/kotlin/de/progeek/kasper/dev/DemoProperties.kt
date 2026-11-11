package de.progeek.kasper.dev

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "kasper.demo")
data class DemoProperties(
    val email: String? = null,
    val password: String? = null,
    val apiToken: String? = null,
)
