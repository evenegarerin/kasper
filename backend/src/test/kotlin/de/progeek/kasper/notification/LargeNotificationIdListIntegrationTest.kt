package de.progeek.kasper.notification

import de.progeek.kasper.matching.AdvisoryRecord
import de.progeek.kasper.matching.MatchingRepository
import de.progeek.kasper.matching.TechnologyGraphTest
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import kotlin.test.assertEquals

class LargeNotificationIdListIntegrationTest : TechnologyGraphTest() {

    @Autowired
    lateinit var findings: FindingsRepository

    @Autowired
    lateinit var notifications: NotificationRepository

    @Autowired
    lateinit var matching: MatchingRepository

    private val overBindLimit = 70_000

    private fun idsAround(realId: Long): List<Long> = (1L..overBindLimit).map { -it } + realId

    private data class OutboxState(val sent: Boolean, val failed: Boolean, val attempts: Int, val nextAttemptAt: Instant?)

    private fun outboxState(id: Long): OutboxState =
        jdbc.sql("SELECT sent_at, failed_at, attempts, next_attempt_at FROM notification WHERE id = :id")
            .param("id", id)
            .query { rs, _ ->
                OutboxState(
                    sent = rs.getObject("sent_at", OffsetDateTime::class.java) != null,
                    failed = rs.getObject("failed_at", OffsetDateTime::class.java) != null,
                    attempts = rs.getInt("attempts"),
                    nextAttemptAt = rs.getObject("next_attempt_at", OffsetDateTime::class.java)?.toInstant(),
                )
            }
            .single()

    @Test
    fun `findings lookups accept more ids than the PostgreSQL bind parameter limit`() {
        val name = unique("many-findings")
        val technologyId = npm(name, "1.0.0")
        val user = createUser()
        val repositoryId = createRepository(user.id)
        val branchId = createBranch(repositoryId, "main")
        use(branchId, technologyId)
        val advisoryId = "GHSA-${unique("findings")}"
        matching.upsertAdvisory(
            AdvisoryRecord(advisoryId, "GHSA", "npm", name, "summary", "HIGH", null, Instant.parse("2026-06-01T00:00:00Z"), """{"id":"$advisoryId"}"""),
        )
        matching.upsertEol(technologyId, "nodejs", "18", LocalDate.parse("2025-04-30"), true, Instant.now())
        val ids = idsAround(technologyId)

        assertEquals(listOf(Triple(technologyId, repositoryId, branchId)), findings.findAffectedBranches(ids).map { Triple(it.technologyId, it.repositoryId, it.branchId) })
        assertEquals(setOf(technologyId), findings.findTechnologies(ids).keys)
        assertEquals(setOf(advisoryId), findings.findAdvisories((1..overBindLimit).map { "missing-$it" } + advisoryId).keys)
        assertEquals(EolRef("nodejs", "18", "2025-04-30"), findings.findEol(ids)[technologyId])
    }

    @Test
    fun `outbox updates accept more ids than the PostgreSQL bind parameter limit`() {
        val user = createUser()
        val now = Instant.now().truncatedTo(ChronoUnit.MICROS)
        val retried = notifications.insert(user.id, NotificationKind.ALERT, """{"items":[]}""", now)
        val failed = notifications.insert(user.id, NotificationKind.ALERT, """{"items":[]}""", now)

        assertEquals(1, notifications.recordFailedAttempt(idsAround(retried)))
        notifications.scheduleRetry(idsAround(retried), now.plusSeconds(60))
        assertEquals(OutboxState(sent = false, failed = false, attempts = 1, nextAttemptAt = now.plusSeconds(60)), outboxState(retried))

        notifications.markSent(idsAround(retried), now)
        assertEquals(true, outboxState(retried).sent)

        notifications.markFailed(idsAround(failed), now)
        assertEquals(OutboxState(sent = false, failed = true, attempts = 0, nextAttemptAt = null), outboxState(failed))
    }
}
