package de.progeek.kasper.user

import de.progeek.kasper.IntegrationTest
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.testcontainers.postgresql.PostgreSQLContainer
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import javax.sql.DataSource
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MailLanguageMigrationIntegrationTest : IntegrationTest() {

    @Autowired
    lateinit var flyway: Flyway

    @Autowired
    lateinit var jdbc: JdbcClient

    @Autowired
    lateinit var postgres: PostgreSQLContainer

    @Test
    fun `a database already migrated to V201 gets the mail language column with en for existing users`() {
        val dataSource = freshDatabase()
        val upgraded = JdbcClient.create(dataSource)
        migrateToV201(dataSource)
        val existingUser = insertUser(upgraded)

        Flyway.configure().configuration(flyway.configuration).dataSource(dataSource).load().migrate()

        assertEquals("en", mailLanguageOf(upgraded, existingUser))
        assertEquals(1, successfulMigrationsWithVersion(upgraded, "202"))
        assertEquals("202", latestVersion(upgraded))
    }

    @Test
    fun `a database that already has the mail language column from the former V2 migrates cleanly to V202`() {
        val dataSource = freshDatabase()
        val upgraded = JdbcClient.create(dataSource)
        migrateToV201(dataSource)
        upgraded.sql(
            "ALTER TABLE users ADD COLUMN mail_language text NOT NULL DEFAULT 'en' " +
                "CONSTRAINT users_mail_language_check CHECK (mail_language IN ('en', 'de'))",
        ).update()
        val germanUser = insertUser(upgraded)
        upgraded.sql("UPDATE users SET mail_language = 'de' WHERE id = :id").param("id", germanUser).update()

        Flyway.configure().configuration(flyway.configuration).dataSource(dataSource).load().migrate()

        assertEquals("de", mailLanguageOf(upgraded, germanUser))
        assertEquals(1, successfulMigrationsWithVersion(upgraded, "202"))
        assertEquals(
            1,
            upgraded.sql(
                "SELECT count(*) FROM pg_constraint WHERE conname = 'users_mail_language_check' " +
                    "AND conrelid = 'users'::regclass",
            ).query(Int::class.javaObjectType).single(),
        )
        assertFailsWith<DataIntegrityViolationException> {
            upgraded.sql("UPDATE users SET mail_language = 'fr' WHERE id = :id").param("id", germanUser).update()
        }
    }

    private fun freshDatabase(): DataSource {
        val database = "upgrade_" + UUID.randomUUID().toString().replace("-", "")
        jdbc.sql("CREATE DATABASE $database").update()
        return DriverManagerDataSource(
            postgres.jdbcUrl.replaceAfterLast('/', database).substringBefore('?'),
            postgres.username,
            postgres.password,
        )
    }

    private fun migrateToV201(dataSource: DataSource) {
        Flyway.configure().configuration(flyway.configuration).dataSource(dataSource)
            .locations("filesystem:" + migrationsBeforeMailLanguage())
            .load().migrate()
        assertEquals("201", latestVersion(JdbcClient.create(dataSource)))
    }

    private fun insertUser(client: JdbcClient): Long =
        client.sql("INSERT INTO users (password_hash) VALUES ('not-a-real-hash') RETURNING id")
            .query(Long::class.javaObjectType).single()

    private fun mailLanguageOf(client: JdbcClient, userId: Long): String =
        client.sql("SELECT mail_language FROM users WHERE id = :id").param("id", userId)
            .query(String::class.java).single()

    private fun successfulMigrationsWithVersion(client: JdbcClient, version: String): Int =
        client.sql("SELECT count(*) FROM flyway_schema_history WHERE version = :version AND success")
            .param("version", version).query(Int::class.javaObjectType).single()

    private fun latestVersion(client: JdbcClient): String =
        client.sql("SELECT max(version::int)::text FROM flyway_schema_history").query(String::class.java).single()

    private fun migrationsBeforeMailLanguage(): Path {
        val directory = Files.createTempDirectory("kasper-migrations")
        listOf("V1__init.sql", "V200__matching_notification.sql", "V201__technology_folded_name_indexes.sql").forEach { name ->
            val resource = checkNotNull(javaClass.classLoader.getResourceAsStream("db/migration/$name")) { "$name is missing" }
            resource.use { Files.copy(it, directory.resolve(name)) }
        }
        return directory
    }
}
