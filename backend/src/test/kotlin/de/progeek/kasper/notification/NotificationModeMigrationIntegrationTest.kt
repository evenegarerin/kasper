package de.progeek.kasper.notification

import de.progeek.kasper.IntegrationTest
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.testcontainers.postgresql.PostgreSQLContainer
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import javax.sql.DataSource
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class NotificationModeMigrationIntegrationTest : IntegrationTest() {

    @Autowired
    lateinit var flyway: Flyway

    @Autowired
    lateinit var jdbc: JdbcClient

    @Autowired
    lateinit var postgres: PostgreSQLContainer

    @Autowired
    lateinit var jsonMapper: JsonMapper

    private data class Row(val kind: String, val payload: String, val sent: Boolean)

    @Test
    fun `V203 maps OFF to OFF and every other mode to ON and drops unsendable outbox rows`() {
        val dataSource = freshDatabase()
        val db = JdbcClient.create(dataSource)
        Flyway.configure().configuration(flyway.configuration).dataSource(dataSource)
            .locations("filesystem:" + migrationsUpToV202())
            .load().migrate()
        assertEquals("202", latestVersion(db))

        val userId = db.sql("INSERT INTO users (password_hash) VALUES ('not-a-real-hash') RETURNING id")
            .query(Long::class.javaObjectType).single()
        val modes = listOf("EVERY_SCAN", "FINDINGS_ONLY", "DAILY_DIGEST", "OFF")
        val repositories = modes.associateWith { mode ->
            db.sql("INSERT INTO repository (user_id, normalized_remote_url, remote_url) VALUES (:u, :url, :url) RETURNING id")
                .param("u", userId).param("url", "github.com/acme/${mode.lowercase()}")
                .query(Long::class.javaObjectType).single()
        }
        db.sql("INSERT INTO notification_setting (user_id, repository_id, mode) VALUES (:u, NULL, 'DAILY_DIGEST')").param("u", userId).update()
        repositories.forEach { (mode, repositoryId) ->
            db.sql("INSERT INTO notification_setting (user_id, repository_id, mode) VALUES (:u, :r, :m)")
                .param("u", userId).param("r", repositoryId).param("m", mode).update()
        }
        val offUser = db.sql("INSERT INTO users (password_hash) VALUES ('not-a-real-hash') RETURNING id")
            .query(Long::class.javaObjectType).single()
        db.sql("INSERT INTO notification_setting (user_id, repository_id, mode) VALUES (:u, NULL, 'OFF')").param("u", offUser).update()

        val alertItem = """{"type":"eol","repositoryId":1,"repoName":"acme/x","branchId":2,"branchName":"main","technology":{"id":3,"kind":"runtime","ecosystem":"runtime","name":"nodejs","version":"16.0.0"},"advisory":null,"eol":{"product":"nodejs","cycle":"16","eolDate":"2023-09-11"}}"""
        fun insert(kind: String, payload: String, sent: Boolean) {
            db.sql("INSERT INTO notification (user_id, kind, payload, sent_at) VALUES (:u, :k, CAST(:p AS jsonb), ${if (sent) "now()" else "NULL"})")
                .param("u", userId).param("k", kind).param("p", payload).update()
        }
        insert("scan_report", """{"scanId":1,"findings":[]}""", sent = false)
        insert("scan_report", """{"scanId":2,"findings":[]}""", sent = true)
        insert("digest_item", """{"scanReport":{"scanId":3},"alerts":[]}""", sent = false)
        insert("digest_item", """{"scanReport":null,"alerts":[$alertItem]}""", sent = false)
        insert("alert", """{"items":[$alertItem]}""", sent = false)
        insert("hook_update", """{"version":2}""", sent = false)

        Flyway.configure().configuration(flyway.configuration).dataSource(dataSource).load().migrate()

        assertEquals("210", latestVersion(db))
        assertEquals("ON", db.sql("SELECT mode FROM notification_setting WHERE user_id = :u AND repository_id IS NULL").param("u", userId).query(String::class.java).single())
        assertEquals("OFF", db.sql("SELECT mode FROM notification_setting WHERE user_id = :u AND repository_id IS NULL").param("u", offUser).query(String::class.java).single())
        assertEquals(
            mapOf("EVERY_SCAN" to "ON", "FINDINGS_ONLY" to "ON", "DAILY_DIGEST" to "ON", "OFF" to "OFF"),
            repositories.mapValues { (_, repositoryId) ->
                db.sql("SELECT mode FROM notification_setting WHERE repository_id = :r").param("r", repositoryId).query(String::class.java).single()
            },
        )
        assertFailsWith<DataIntegrityViolationException> {
            db.sql("UPDATE notification_setting SET mode = 'EVERY_SCAN' WHERE user_id = :u").param("u", offUser).update()
        }
        val newUser = db.sql("INSERT INTO users (password_hash) VALUES ('not-a-real-hash') RETURNING id")
            .query(Long::class.javaObjectType).single()
        db.sql("INSERT INTO notification_setting (user_id) VALUES (:u)").param("u", newUser).update()
        assertEquals("ON", db.sql("SELECT mode FROM notification_setting WHERE user_id = :u").param("u", newUser).query(String::class.java).single())

        val rows = db.sql("SELECT kind, payload::text AS payload, sent_at IS NOT NULL AS sent FROM notification WHERE user_id = :u ORDER BY id")
            .param("u", userId)
            .query { rs, _ -> Row(rs.getString("kind"), rs.getString("payload"), rs.getBoolean("sent")) }
            .list()
        assertEquals(
            listOf("scan_report" to true, "alert" to false, "alert" to false, "hook_update" to false),
            rows.map { it.kind to it.sent },
        )
        val converted = jsonMapper.readValue(rows[1].payload, AlertPayload::class.java)
        assertEquals(EolRef("nodejs", "16", "2023-09-11"), converted.items.single().eol)
        assertEquals(ComponentRef(3, "platform", "runtime", "nodejs", "16.0.0"), converted.items.single().component)
        assertEquals(
            0,
            db.sql("SELECT count(*) FROM information_schema.tables WHERE table_name = 'branch_report_state'")
                .query(Int::class.javaObjectType).single(),
        )
    }

    private fun freshDatabase(): DataSource {
        val database = "modes_" + UUID.randomUUID().toString().replace("-", "")
        jdbc.sql("CREATE DATABASE $database").update()
        return DriverManagerDataSource(
            postgres.jdbcUrl.replaceAfterLast('/', database).substringBefore('?'),
            postgres.username,
            postgres.password,
        )
    }

    private fun latestVersion(client: JdbcClient): String =
        client.sql("SELECT max(version::int)::text FROM flyway_schema_history").query(String::class.java).single()

    private fun migrationsUpToV202(): Path {
        val directory = Files.createTempDirectory("kasper-migrations")
        listOf(
            "V1__init.sql",
            "V200__matching_notification.sql",
            "V201__technology_folded_name_indexes.sql",
            "V202__user_mail_language.sql",
        ).forEach { name ->
            val resource = checkNotNull(javaClass.classLoader.getResourceAsStream("db/migration/$name")) { "$name is missing" }
            resource.use { Files.copy(it, directory.resolve(name)) }
        }
        return directory
    }
}
