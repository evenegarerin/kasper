package de.progeek.kasper.ingest

import de.progeek.kasper.IntegrationTest
import de.progeek.kasper.matching.MatchingRepository
import de.progeek.kasper.notification.AlertPayload
import de.progeek.kasper.notification.ComponentRef
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.testcontainers.postgresql.PostgreSQLContainer
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.util.UUID
import javax.sql.DataSource
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ComponentMigrationIntegrationTest : IntegrationTest() {

    @Autowired
    lateinit var flyway: Flyway

    @Autowired
    lateinit var jdbc: JdbcClient

    @Autowired
    lateinit var postgres: PostgreSQLContainer

    @Autowired
    lateinit var jsonMapper: JsonMapper

    private data class Legacy(val kind: String, val ecosystem: String, val name: String, val version: String = "1.0.0")

    private data class Migrated(val type: String, val group: String?, val name: String, val fullName: String, val ecosystem: String, val version: String)

    @Test
    fun `V210 turns technologies into CycloneDX components and keeps every link`() {
        val dataSource = freshDatabase()
        val db = JdbcClient.create(dataSource)
        Flyway.configure().configuration(flyway.configuration).dataSource(dataSource).target("209").load().migrate()
        assertEquals("209", latestVersion(db))

        val expected = mapOf(
            Legacy("package", "Maven", "org.springframework:spring-core") to Migrated("library", "org.springframework", "spring-core", "org.springframework:spring-core", "Maven", "1.0.0"),
            Legacy("package", "Maven", "com.acme:tool:extra") to Migrated("library", "com.acme", "tool:extra", "com.acme:tool:extra", "Maven", "1.0.0"),
            Legacy("package", "npm", "@babel/core", "7.24.0") to Migrated("library", "@babel", "core", "@babel/core", "npm", "7.24.0"),
            Legacy("package", "npm", "lodash") to Migrated("library", null, "lodash", "lodash", "npm", "1.0.0"),
            Legacy("package", "Go", "github.com/gin-gonic/gin") to Migrated("library", "github.com/gin-gonic", "gin", "github.com/gin-gonic/gin", "Go", "1.0.0"),
            Legacy("package", "Go", "golang.org/x/net/html") to Migrated("library", "golang.org/x/net", "html", "golang.org/x/net/html", "Go", "1.0.0"),
            Legacy("package", "Packagist", "laravel/framework") to Migrated("library", "laravel", "framework", "laravel/framework", "Packagist", "1.0.0"),
            Legacy("package", "SwiftURL", "github.com/apple/swift-nio") to Migrated("library", "github.com/apple", "swift-nio", "github.com/apple/swift-nio", "SwiftURL", "1.0.0"),
            Legacy("package", "GitHub Actions", "actions/checkout", "v4") to Migrated("library", "actions", "checkout", "actions/checkout", "GitHub Actions", "v4"),
            Legacy("package", "PyPI", "zope.interface") to Migrated("library", null, "zope.interface", "zope.interface", "PyPI", "1.0.0"),
            Legacy("package", "crates.io", "serde") to Migrated("library", null, "serde", "serde", "crates.io", "1.0.0"),
            Legacy("package", "RubyGems", "rails") to Migrated("library", null, "rails", "rails", "RubyGems", "1.0.0"),
            Legacy("package", "NuGet", "Newtonsoft.Json") to Migrated("library", null, "Newtonsoft.Json", "Newtonsoft.Json", "NuGet", "1.0.0"),
            Legacy("package", "Pub", "http") to Migrated("library", null, "http", "http", "Pub", "1.0.0"),
            Legacy("container-image", "docker", "ghcr.io/acme/app", "18-alpine") to Migrated("container", null, "ghcr.io/acme/app", "ghcr.io/acme/app", "docker", "18-alpine"),
            Legacy("runtime", "runtime", "nodejs", "16") to Migrated("platform", null, "nodejs", "nodejs", "runtime", "16"),
            Legacy("package", "npm", "versionless", "") to Migrated("library", null, "versionless", "versionless", "npm", ""),
        )
        val ids = expected.keys.associateWith { insertTechnology(db, it) }
        val idOf = { name: String -> ids.entries.single { it.key.name == name }.value }

        val userId = db.sql("INSERT INTO users (password_hash) VALUES ('not-a-real-hash') RETURNING id")
            .query(Long::class.javaObjectType).single()
        val repositoryId = db.sql("INSERT INTO repository (user_id, normalized_remote_url, remote_url) VALUES (:u, 'github.com/acme/shop', 'git@github.com:acme/shop.git') RETURNING id")
            .param("u", userId).query(Long::class.javaObjectType).single()
        val branchId = db.sql("INSERT INTO branch (repository_id, name) VALUES (:r, 'main') RETURNING id")
            .param("r", repositoryId).query(Long::class.javaObjectType).single()
        ids.values.forEach { id ->
            db.sql("INSERT INTO branch_technology (branch_id, technology_id, direct) VALUES (:b, :t, :d)")
                .param("b", branchId).param("t", id).param("d", id == idOf("@babel/core")).update()
        }
        db.sql("INSERT INTO branch_edge (branch_id, parent_technology_id, child_technology_id) VALUES (:b, :p, :c)")
            .param("b", branchId).param("p", idOf("@babel/core")).param("c", idOf("lodash")).update()
        db.sql(
            """
            INSERT INTO advisory (id, source, ecosystem, package, summary, modified_at, raw)
            VALUES ('GHSA-babel', 'osv', 'npm', '@babel/core', 'Babel advisory', now(), '{}'::jsonb)
            """,
        ).update()
        db.sql("INSERT INTO technology_advisory (technology_id, advisory_id) VALUES (:t, 'GHSA-babel')").param("t", idOf("@babel/core")).update()
        db.sql("INSERT INTO technology_eol (technology_id, product, cycle, eol_date, is_eol, checked_at) VALUES (:t, 'nodejs', '16', DATE '2023-09-11', true, now())")
            .param("t", idOf("nodejs")).update()
        db.sql("INSERT INTO scan (branch_id, commit, schema_version, scanner_version) VALUES (:b, 'c0ffee', 1, 'hook-v1')").param("b", branchId).update()

        val duplicateKept = insertTechnology(db, Legacy("package", "npm", "twin"))
        val duplicate = insertTechnology(db, Legacy("plugin", "npm", "twin"))
        db.sql("INSERT INTO branch_technology (branch_id, technology_id, direct) VALUES (:b, :t, false)").param("b", branchId).param("t", duplicateKept).update()
        db.sql("INSERT INTO branch_technology (branch_id, technology_id, direct) VALUES (:b, :t, true)").param("b", branchId).param("t", duplicate).update()
        db.sql("INSERT INTO technology_advisory (technology_id, advisory_id) VALUES (:t, 'GHSA-babel')").param("t", duplicate).update()

        val vulnerabilityItem =
            """{"type":"vulnerability","repositoryId":$repositoryId,"repoName":"acme/shop","branchId":$branchId,"branchName":"main","technology":{"id":${idOf("@babel/core")},"kind":"package","ecosystem":"npm","name":"@babel/core","version":"7.24.0"},"advisory":{"id":"GHSA-babel","severity":"HIGH","summary":"Babel advisory","url":null},"eol":null}"""
        val eolItem =
            """{"type":"eol","repositoryId":$repositoryId,"repoName":"acme/shop","branchId":$branchId,"branchName":"main","technology":{"id":${idOf("ghcr.io/acme/app")},"kind":"container-image","ecosystem":"docker","name":"ghcr.io/acme/app","version":"18-alpine"},"advisory":null,"eol":{"product":"nodejs","cycle":"18","eolDate":"2025-04-30"}}"""
        val alertId = db.sql("INSERT INTO notification (user_id, kind, payload) VALUES (:u, 'alert', CAST(:p AS jsonb)) RETURNING id")
            .param("u", userId).param("p", """{"items":[$vulnerabilityItem,$eolItem]}""").query(Long::class.javaObjectType).single()
        val hookUpdateId = db.sql("INSERT INTO notification (user_id, kind, payload) VALUES (:u, 'hook_update', CAST('{\"version\":2}' AS jsonb)) RETURNING id")
            .param("u", userId).query(Long::class.javaObjectType).single()

        val incompleteIngest = insertPublication(db, "de.progeek.kasper.ingest.ScanIngestedEvent", completed = false)
        val completedIngest = insertPublication(db, "de.progeek.kasper.ingest.ScanIngestedEvent", completed = true)
        val incompleteOther = insertPublication(db, "de.progeek.kasper.user.SomethingElse", completed = false)

        Flyway.configure().configuration(flyway.configuration).dataSource(dataSource).load().migrate()
        assertEquals("210", latestVersion(db))

        val migrated = db.sql("SELECT id, type, group_name, name, full_name, ecosystem, version FROM component")
            .query { rs, _ ->
                rs.getLong("id") to Migrated(
                    rs.getString("type"), rs.getString("group_name"), rs.getString("name"),
                    rs.getString("full_name"), rs.getString("ecosystem"), rs.getString("version"),
                )
            }
            .list().toMap()
        expected.forEach { (legacy, component) ->
            assertEquals(component, migrated[ids.getValue(legacy)], "migrated $legacy")
            val split = ComponentIdentity.split(component.ecosystem, component.fullName)
            assertEquals(ComponentName(component.group, component.name), split, "ComponentIdentity agrees with V210 for $legacy")
            assertEquals(component.fullName, ComponentIdentity.fullName(component.ecosystem, component.group, component.name))
        }

        assertEquals(setOf(duplicateKept), migrated.filterValues { it.fullName == "twin" }.keys)
        assertFalse(duplicate in migrated)
        assertEquals(
            true,
            db.sql("SELECT direct FROM branch_component WHERE branch_id = :b AND component_id = :c").param("b", branchId).param("c", duplicateKept)
                .query(Boolean::class.javaObjectType).single(),
        )

        assertEquals(
            expected.size + 1,
            db.sql("SELECT count(*) FROM branch_component WHERE branch_id = :b AND location IS NULL").param("b", branchId).query(Int::class.javaObjectType).single(),
        )
        assertEquals(
            listOf(idOf("@babel/core") to idOf("lodash")),
            db.sql("SELECT parent_component_id, child_component_id FROM branch_dependency WHERE branch_id = :b").param("b", branchId)
                .query { rs, _ -> rs.getLong(1) to rs.getLong(2) }.list(),
        )
        assertEquals(
            setOf(idOf("@babel/core"), duplicateKept),
            db.sql("SELECT component_id FROM component_advisory WHERE advisory_id = 'GHSA-babel'").query(Long::class.javaObjectType).list().filterNotNull().toSet(),
        )
        assertEquals(
            listOf(idOf("nodejs")),
            db.sql("SELECT component_id FROM component_eol WHERE is_eol AND cycle = '16'").query(Long::class.javaObjectType).list(),
        )
        assertEquals(listOf("scan-v1"), db.sql("SELECT spec_version FROM scan").query(String::class.java).list())
        assertEquals(
            0,
            db.sql("SELECT count(*) FROM information_schema.tables WHERE table_name IN ('technology', 'branch_technology', 'branch_edge', 'technology_advisory', 'technology_eol')")
                .query(Int::class.javaObjectType).single(),
        )

        val payload = db.sql("SELECT payload::text FROM notification WHERE id = :id").param("id", alertId).query(String::class.java).single()
        assertFalse("\"technology\"" in payload)
        val items = jsonMapper.readValue(payload, AlertPayload::class.java).items
        assertEquals(
            listOf(
                ComponentRef(idOf("@babel/core"), "library", "npm", "@babel/core", "7.24.0"),
                ComponentRef(idOf("ghcr.io/acme/app"), "container", "docker", "ghcr.io/acme/app", "18-alpine"),
            ),
            items.map { it.component },
        )
        assertEquals("GHSA-babel", items[0].advisory?.id)
        assertEquals("18", items[1].eol?.cycle)
        assertEquals(
            """{"version": 2}""",
            db.sql("SELECT payload::text FROM notification WHERE id = :id").param("id", hookUpdateId).query(String::class.java).single(),
        )

        val publications = db.sql("SELECT id FROM event_publication").query(UUID::class.java).list().toSet()
        assertEquals(setOf(completedIngest, incompleteOther), publications)
        assertFalse(incompleteIngest in publications)

        val stale = MatchingRepository(db).findStaleMatchableIds(Instant.now(), 1000)
        assertTrue(
            stale.containsAll(listOf(idOf("@babel/core"), idOf("lodash"), idOf("org.springframework:spring-core"))),
            "components whose ingest event was dropped are picked up by the stale recheck",
        )
    }

    private fun insertTechnology(db: JdbcClient, legacy: Legacy): Long =
        db.sql("INSERT INTO technology (kind, ecosystem, name, version) VALUES (:k, :e, :n, :v) RETURNING id")
            .param("k", legacy.kind).param("e", legacy.ecosystem).param("n", legacy.name).param("v", legacy.version)
            .query(Long::class.javaObjectType).single()

    private fun insertPublication(db: JdbcClient, eventType: String, completed: Boolean): UUID {
        val id = UUID.randomUUID()
        db.sql(
            """
            INSERT INTO event_publication (id, listener_id, event_type, serialized_event, publication_date, completion_date, status, completion_attempts)
            VALUES (:id, 'listener', :type, '{"scanId":1,"branchId":2,"userId":3,"newTechnologyIds":[4]}', now(),
                    ${if (completed) "now()" else "NULL"}, ${if (completed) "'COMPLETED'" else "'PUBLISHED'"}, 1)
            """,
        )
            .param("id", id).param("type", eventType).update()
        return id
    }

    private fun freshDatabase(): DataSource {
        val database = "components_" + UUID.randomUUID().toString().replace("-", "")
        jdbc.sql("CREATE DATABASE $database").update()
        return DriverManagerDataSource(
            postgres.jdbcUrl.replaceAfterLast('/', database).substringBefore('?'),
            postgres.username,
            postgres.password,
        )
    }

    private fun latestVersion(client: JdbcClient): String =
        client.sql("SELECT max(version::int)::text FROM flyway_schema_history").query(String::class.java).single()
}
