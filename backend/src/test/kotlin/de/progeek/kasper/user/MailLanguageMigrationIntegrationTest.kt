package de.progeek.kasper.user

import de.progeek.kasper.IntegrationTest
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.testcontainers.postgresql.PostgreSQLContainer
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlin.test.assertEquals

class MailLanguageMigrationIntegrationTest : IntegrationTest() {

    @Autowired
    lateinit var flyway: Flyway

    @Autowired
    lateinit var jdbc: JdbcClient

    @Autowired
    lateinit var postgres: PostgreSQLContainer

    @Test
    fun `a database already migrated to V201 gets the mail language column with en for existing users`() {
        val database = "upgrade_" + UUID.randomUUID().toString().replace("-", "")
        jdbc.sql("CREATE DATABASE $database").update()
        val dataSource = DriverManagerDataSource(
            postgres.jdbcUrl.replaceAfterLast('/', database).substringBefore('?'),
            postgres.username,
            postgres.password,
        )
        val upgraded = JdbcClient.create(dataSource)

        Flyway.configure().configuration(flyway.configuration).dataSource(dataSource)
            .locations("filesystem:" + migrationsBeforeMailLanguage())
            .load().migrate()
        assertEquals(
            "201",
            upgraded.sql("SELECT max(version::int)::text FROM flyway_schema_history").query(String::class.java).single(),
        )
        val existingUser = upgraded.sql("INSERT INTO users (password_hash) VALUES ('not-a-real-hash') RETURNING id")
            .query(Long::class.javaObjectType).single()

        Flyway.configure().configuration(flyway.configuration).dataSource(dataSource).load().migrate()

        assertEquals(
            "en",
            upgraded.sql("SELECT mail_language FROM users WHERE id = :id").param("id", existingUser)
                .query(String::class.java).single(),
        )
        assertEquals(
            1,
            upgraded.sql("SELECT count(*) FROM flyway_schema_history WHERE version = '2' AND success")
                .query(Int::class.javaObjectType).single(),
        )
    }

    private fun migrationsBeforeMailLanguage(): Path {
        val directory = Files.createTempDirectory("kasper-migrations")
        listOf("V1__init.sql", "V200__matching_notification.sql", "V201__technology_folded_name_indexes.sql").forEach { name ->
            val resource = checkNotNull(javaClass.classLoader.getResourceAsStream("db/migration/$name")) { "$name is missing" }
            resource.use { Files.copy(it, directory.resolve(name)) }
        }
        return directory
    }
}
