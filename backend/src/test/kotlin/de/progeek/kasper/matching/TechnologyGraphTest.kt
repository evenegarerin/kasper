package de.progeek.kasper.matching

import de.progeek.kasper.IntegrationTest
import de.progeek.kasper.ingest.ComponentIdentity
import de.progeek.kasper.ingest.ScanIngestedEvent
import de.progeek.kasper.notification.NotificationMode
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.ApplicationEventPublisher
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

abstract class TechnologyGraphTest : IntegrationTest() {

    @Autowired
    protected lateinit var jdbc: JdbcClient

    @Autowired
    protected lateinit var jsonMapper: JsonMapper

    @Autowired
    protected lateinit var transactionTemplate: TransactionTemplate

    @Autowired
    protected lateinit var events: ApplicationEventPublisher

    @Autowired
    protected lateinit var feedCircuits: FeedCircuits

    protected val stub = ExternalApiStub

    @BeforeEach
    fun resetStub() {
        ExternalApiStub.reset()
        feedCircuits.closeAll()
    }

    protected data class TestUser(val id: Long, val email: String)

    protected fun unique(prefix: String = "pkg") = "$prefix-${UUID.randomUUID().toString().take(8)}"

    protected fun createUser(email: String = uniqueEmail()): TestUser {
        val id = jdbc.sql("INSERT INTO users (password_hash) VALUES ('not-a-real-hash') RETURNING id")
            .query(Long::class.javaObjectType).single()
        jdbc.sql("INSERT INTO user_email (user_id, email, is_primary, verified_at) VALUES (:userId, :email, true, now())")
            .param("userId", id).param("email", email).update()
        return TestUser(id, email)
    }

    protected fun createRepository(userId: Long, normalizedUrl: String = "github.com/acme/${unique("repo")}"): Long =
        jdbc.sql("INSERT INTO repository (user_id, normalized_remote_url, remote_url) VALUES (:userId, :url, :url) RETURNING id")
            .param("userId", userId).param("url", normalizedUrl)
            .query(Long::class.javaObjectType).single()

    protected fun createBranch(repositoryId: Long, name: String = "main"): Long =
        jdbc.sql("INSERT INTO branch (repository_id, name) VALUES (:repositoryId, :name) RETURNING id")
            .param("repositoryId", repositoryId).param("name", name)
            .query(Long::class.javaObjectType).single()

    protected fun technology(kind: String, ecosystem: String, name: String, version: String): Long {
        val split = ComponentIdentity.split(ecosystem, name)
        return jdbc.sql(
            """
            INSERT INTO component (type, group_name, name, version, ecosystem, full_name)
            VALUES (:type, :group, :name, :version, :ecosystem, :fullName)
            ON CONFLICT (ecosystem, full_name, version) DO UPDATE SET type = EXCLUDED.type
            RETURNING id
            """,
        )
            .param("type", TYPE_BY_KIND[kind] ?: "library").param("group", split.group).param("name", split.name)
            .param("version", version).param("ecosystem", ecosystem).param("fullName", name)
            .query(Long::class.javaObjectType).single()
    }

    protected fun npm(name: String, version: String) = technology("package", "npm", name, version)

    protected fun markChecked(vararg technologyIds: Long, at: Instant = Instant.now().minus(Duration.ofDays(1))) {
        technologyIds.forEach {
            jdbc.sql("UPDATE component SET last_checked_at = :at WHERE id = :id")
                .param("at", at.atOffset(ZoneOffset.UTC)).param("id", it).update()
        }
    }

    protected fun use(branchId: Long, vararg technologyIds: Long) {
        technologyIds.forEach {
            jdbc.sql("INSERT INTO branch_component (branch_id, component_id, direct) VALUES (:b, :t, true) ON CONFLICT DO NOTHING")
                .param("b", branchId).param("t", it).update()
        }
    }

    protected fun createScan(branchId: Long, scannerVersion: String = "hook-v1", receivedAt: Instant = Instant.now()): Long =
        jdbc.sql(
            """
            INSERT INTO scan (branch_id, commit, spec_version, scanner_version, received_at)
            VALUES (:branchId, 'abcdef0123456789', '1.6', :scannerVersion, :receivedAt) RETURNING id
            """,
        )
            .param("branchId", branchId).param("scannerVersion", scannerVersion)
            .param("receivedAt", receivedAt.atOffset(ZoneOffset.UTC))
            .query(Long::class.javaObjectType).single()

    protected fun setMode(userId: Long, repositoryId: Long?, mode: NotificationMode) {
        jdbc.sql("INSERT INTO notification_setting (user_id, repository_id, mode) VALUES (:u, :r, :m)")
            .param("u", userId).param("r", repositoryId).param("m", mode.name).update()
    }

    protected fun publishIngested(event: ScanIngestedEvent) {
        transactionTemplate.executeWithoutResult { events.publishEvent(event) }
    }

    protected data class StoredNotification(
        val id: Long,
        val kind: String,
        val payload: JsonNode,
        val sent: Boolean,
        val attempts: Int,
        val failed: Boolean = false,
    )

    protected fun notificationsOf(userId: Long): List<StoredNotification> =
        jdbc.sql("SELECT id, kind, payload::text AS payload, sent_at, attempts, failed_at FROM notification WHERE user_id = :u ORDER BY id")
            .param("u", userId)
            .query { rs, _ ->
                StoredNotification(
                    id = rs.getLong("id"),
                    kind = rs.getString("kind"),
                    payload = jsonMapper.readTree(rs.getString("payload")),
                    sent = rs.getObject("sent_at", OffsetDateTime::class.java) != null,
                    attempts = rs.getInt("attempts"),
                    failed = rs.getObject("failed_at", OffsetDateTime::class.java) != null,
                )
            }
            .list()

    protected fun advisoryLinks(technologyId: Long): List<String> =
        jdbc.sql("SELECT advisory_id FROM component_advisory WHERE component_id = :t ORDER BY advisory_id")
            .param("t", technologyId).query(String::class.java).list().filterNotNull()

    protected fun lastCheckedAt(technologyId: Long): OffsetDateTime? =
        jdbc.sql("SELECT last_checked_at FROM component WHERE id = :t")
            .param("t", technologyId)
            .query { rs, _ -> rs.getObject("last_checked_at", OffsetDateTime::class.java) }
            .list()
            .firstOrNull()

    protected fun awaitUntil(timeout: Duration = Duration.ofSeconds(10), condition: () -> Boolean) {
        val deadline = System.nanoTime() + timeout.toNanos()
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Condition not met within $timeout" }
            Thread.sleep(25)
        }
    }

    protected fun <T> assertStable(period: Duration = Duration.ofMillis(500), value: () -> T): T {
        val initial = value()
        val deadline = System.nanoTime() + period.toNanos()
        while (System.nanoTime() < deadline) {
            check(value() == initial) { "Value changed from $initial to ${value()}" }
            Thread.sleep(25)
        }
        return initial
    }

    protected fun vulnJson(
        id: String,
        packageName: String,
        ecosystem: String = "npm",
        modified: String = "2026-01-01T00:00:00Z",
        severity: String? = "HIGH",
        summary: String = "Summary of $id",
        extraAffected: List<String> = emptyList(),
    ): String {
        val affected = (listOf(packageName) + extraAffected).joinToString(",") {
            """{"package":{"ecosystem":"$ecosystem","name":"$it"}}"""
        }
        val databaseSpecific = severity?.let { """"database_specific":{"severity":"$it"},""" }.orEmpty()
        return """
            {"id":"$id","modified":"$modified","summary":"$summary","details":"Details of $id",
             $databaseSpecific
             "references":[{"type":"WEB","url":"https://example.test/web/$id"},{"type":"ADVISORY","url":"https://example.test/advisory/$id"}],
             "affected":[$affected]}
        """.trimIndent()
    }

    protected fun actionVulnJson(
        id: String,
        packageName: String,
        events: List<Pair<String, String>> = emptyList(),
        versions: List<String> = emptyList(),
        modified: String = "2026-01-01T00:00:00Z",
        withdrawn: String? = null,
    ): String {
        val ranges = if (events.isEmpty()) "" else
            """"ranges":[{"type":"ECOSYSTEM","events":[${events.joinToString(",") { (kind, value) -> """{"$kind":"$value"}""" }}]}],"""
        val withdrawnField = withdrawn?.let { """"withdrawn":"$it",""" }.orEmpty()
        return """
            {"id":"$id","modified":"$modified",$withdrawnField"summary":"Summary of $id",
             "database_specific":{"severity":"HIGH"},
             "affected":[{"package":{"ecosystem":"GitHub Actions","name":"$packageName"},$ranges
                          "versions":[${versions.joinToString(",") { "\"$it\"" }}]}]}
        """.trimIndent()
    }

    protected fun numericSuffix(): Int = kotlin.random.Random.nextInt(1, Int.MAX_VALUE)

    protected fun serveVulns(vulns: Map<String, String>) {
        vulns.forEach { (id, json) -> stub.on("GET", "/osv/v1/vulns/$id") { stub.json(json) } }
    }

    protected fun serveQueryBatch(vulnsFor: (String, String) -> List<Pair<String, String>>) {
        stub.on("POST", "/osv/v1/querybatch") { request ->
            val queries = jsonMapper.readTree(request.body).path("queries")
            val results = queries.joinToString(",") { query ->
                val vulns = vulnsFor(query.path("package").path("name").asString(), query.path("version").asString())
                """{"vulns":[${vulns.joinToString(",") { (id, modified) -> """{"id":"$id","modified":"$modified"}""" }}]}"""
            }
            stub.json("""{"results":[$results]}""")
        }
    }

    protected fun requestsTo(method: String, path: String) = stub.requests.filter { it.method == method && it.path == path }

    private companion object {
        val TYPE_BY_KIND = mapOf("package" to "library", "container-image" to "container", "runtime" to "platform")
    }
}
