package de.progeek.kasper.retention

import de.progeek.kasper.matching.TechnologyGraphTest
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EventPublicationRetentionIntegrationTest : TechnologyGraphTest() {

    @Autowired
    lateinit var job: RetentionJob

    private fun ago(duration: Duration) = Instant.now().minus(duration).atOffset(ZoneOffset.UTC)

    private fun publication(publishedAgo: Duration, completedAgo: Duration?): UUID {
        val id = UUID.randomUUID()
        jdbc.sql(
            """
            INSERT INTO event_publication (id, listener_id, event_type, serialized_event, publication_date, completion_date, status, completion_attempts)
            VALUES (:id, 'retention-test-listener', 'retention.TestEvent', :event, :published, :completed, :status, 1)
            """,
        )
            .param("id", id)
            .param("event", """{"id":"$id"}""")
            .param("published", ago(publishedAgo))
            .param("completed", completedAgo?.let(::ago))
            .param("status", if (completedAgo == null) "FAILED" else "COMPLETED")
            .update()
        return id
    }

    private fun exists(id: UUID): Boolean =
        jdbc.sql("SELECT count(*) FROM event_publication WHERE id = :id").param("id", id).query(Int::class.javaObjectType).single() > 0

    @Test
    fun `retention deletes completed event publications past the retention period and keeps incomplete ones`() {
        val oldCompleted = publication(Duration.ofDays(30), Duration.ofDays(29))
        val recentCompleted = publication(Duration.ofDays(2), Duration.ofDays(1))
        val oldIncomplete = publication(Duration.ofDays(30), null)
        try {
            job.run()

            assertFalse(exists(oldCompleted))
            assertTrue(exists(recentCompleted))
            assertTrue(exists(oldIncomplete))
        } finally {
            jdbc.sql("DELETE FROM event_publication WHERE listener_id = 'retention-test-listener'").update()
        }
    }
}
