package de.progeek.kasper.matching

import de.progeek.kasper.KasperApplication
import de.progeek.kasper.ingest.ScanIngestedEvent
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.builder.SpringApplicationBuilder
import org.testcontainers.postgresql.PostgreSQLContainer
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EventPublicationRegistryIntegrationTest : TechnologyGraphTest() {

    @Autowired
    lateinit var postgres: PostgreSQLContainer

    private data class Publication(val id: UUID, val listenerId: String, val eventType: String, val status: String?, val completed: Boolean)

    private fun publicationsOf(event: ScanIngestedEvent): List<Publication> =
        jdbc.sql("SELECT id, listener_id, event_type, status, completion_date FROM event_publication WHERE serialized_event = :event")
            .param("event", jsonMapper.writeValueAsString(event))
            .query { rs, _ ->
                Publication(
                    rs.getObject("id", UUID::class.java),
                    rs.getString("listener_id"),
                    rs.getString("event_type"),
                    rs.getString("status"),
                    rs.getObject("completion_date") != null,
                )
            }
            .list()

    private fun isCompleted(id: UUID): Boolean =
        jdbc.sql("SELECT completion_date IS NOT NULL FROM event_publication WHERE id = :id")
            .param("id", id).query(Boolean::class.javaObjectType).single()

    private fun vulnerableFixture(): Pair<ScanIngestedEvent, Long> {
        val user = createUser()
        val branchId = createBranch(createRepository(user.id))
        val name = unique("registry")
        val technologyId = npm(name, "1.0.0")
        use(branchId, technologyId)
        val advisoryId = "GHSA-${unique("reg")}"
        serveQueryBatch { pkg, _ -> if (pkg == name) listOf(advisoryId to "2026-06-01T00:00:00Z") else emptyList() }
        serveVulns(mapOf(advisoryId to vulnJson(advisoryId, name)))
        return ScanIngestedEvent(createScan(branchId), branchId, user.id, listOf(technologyId)) to technologyId
    }

    private fun publishAndAwaitCompletion(event: ScanIngestedEvent): Publication {
        publishIngested(event)
        awaitUntil { publicationsOf(event).singleOrNull()?.completed == true }
        return publicationsOf(event).single()
    }

    @Test
    fun `a scan ingested event is stored in the publication registry and completed after matching`() {
        val (event, technologyId) = vulnerableFixture()

        val publication = publishAndAwaitCompletion(event)

        assertTrue(publication.listenerId.contains("ScanIngestedListener"), publication.listenerId)
        assertEquals(ScanIngestedEvent::class.java.name, publication.eventType)
        assertEquals("COMPLETED", publication.status)
        assertTrue(advisoryLinks(technologyId).isNotEmpty())
    }

    @Test
    fun `a publication left incomplete by a crash is republished when the application restarts`() {
        val template = publishAndAwaitCompletion(vulnerableFixture().first)
        val (event, technologyId) = vulnerableFixture()
        val orphanedId = UUID.randomUUID()
        jdbc.sql(
            """
            INSERT INTO event_publication (id, listener_id, event_type, serialized_event, publication_date, status, completion_attempts)
            VALUES (:id, :listenerId, :eventType, :event, :publishedAt, 'PROCESSING', 1)
            """,
        )
            .param("id", orphanedId)
            .param("listenerId", template.listenerId)
            .param("eventType", template.eventType)
            .param("event", jsonMapper.writeValueAsString(event))
            .param("publishedAt", OffsetDateTime.ofInstant(Instant.now().minusSeconds(60), ZoneOffset.UTC))
            .update()
        assertNull(lastCheckedAt(technologyId))

        val restarted = SpringApplicationBuilder(KasperApplication::class.java).run(
            "--spring.profiles.active=test",
            "--spring.datasource.url=${postgres.jdbcUrl}",
            "--spring.datasource.username=${postgres.username}",
            "--spring.datasource.password=${postgres.password}",
            "--server.port=0",
        )
        try {
            awaitUntil { isCompleted(orphanedId) }
        } finally {
            restarted.close()
        }

        assertTrue(advisoryLinks(technologyId).isNotEmpty())
        assertTrue(lastCheckedAt(technologyId) != null)
    }
}
