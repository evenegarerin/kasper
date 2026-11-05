package de.progeek.kasper

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName

/** Shared test infrastructure: PostgreSQL 17 via Testcontainers and an in-memory mail sender. */
@TestConfiguration(proxyBeanMethods = false)
class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    fun postgresContainer(): PostgreSQLContainer =
        PostgreSQLContainer(DockerImageName.parse("postgres:17.11-alpine"))

    /** Replaces Boot's JavaMailSender (it backs off when one exists), so no SMTP server is needed. */
    @Bean
    fun capturingMailSender(): CapturingMailSender = CapturingMailSender()
}
