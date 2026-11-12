package de.progeek.kasper.retention

import de.progeek.kasper.common.toDb
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class EventPublicationRepository(private val jdbc: JdbcClient) {

    fun deleteCompletedBefore(cutoff: Instant): Int =
        jdbc.sql("DELETE FROM event_publication WHERE completion_date < :cutoff")
            .param("cutoff", cutoff.toDb())
            .update()
}
