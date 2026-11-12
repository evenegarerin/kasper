package de.progeek.kasper.matching

import de.progeek.kasper.ingest.IngestRepository
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Instant
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LargeIdListIntegrationTest : TechnologyGraphTest() {

    @Autowired
    lateinit var repository: MatchingRepository

    @Autowired
    lateinit var ingestRepository: IngestRepository

    private val overBindLimit = 70_000

    private fun idsAround(realId: Long): List<Long> = (1L..overBindLimit).map { -it } + realId

    private fun eolRows(technologyId: Long): Int =
        jdbc.sql("SELECT count(*) FROM technology_eol WHERE technology_id = :t")
            .param("t", technologyId).query(Int::class.javaObjectType).single()

    @Test
    fun `technology lookups and updates accept more ids than the PostgreSQL bind parameter limit`() {
        val technologyId = npm(unique("many-ids"), "1.0.0")
        val ids = idsAround(technologyId)

        assertEquals(listOf(technologyId), repository.findTechnologies(ids).map { it.id })
        assertTrue(repository.findCheckedIds(ids).isEmpty())

        repository.markChecked(ids, Instant.now())
        assertNotNull(lastCheckedAt(technologyId))
        assertEquals(setOf(technologyId), repository.findCheckedIds(ids))

        repository.upsertEol(technologyId, "nodejs", "18", LocalDate.parse("2025-04-30"), true, Instant.now())
        assertEquals(1, eolRows(technologyId))
        repository.deleteEol(ids)
        assertEquals(0, eolRows(technologyId))
    }

    @Test
    fun `advisory lookups and unlinking accept more ids than the PostgreSQL bind parameter limit`() {
        val name = unique("many-advisories")
        val technologyId = npm(name, "1.0.0")
        val advisoryId = "GHSA-${unique("big")}"
        val modified = Instant.parse("2026-06-01T00:00:00Z")
        repository.upsertAdvisory(
            AdvisoryRecord(advisoryId, "GHSA", "npm", name, "summary", "HIGH", null, modified, """{"id":"$advisoryId"}"""),
        )
        repository.linkAdvisory(technologyId, advisoryId, Instant.now())
        val advisoryIds = (1..overBindLimit).map { "missing-$it" } + advisoryId

        assertEquals(mapOf(advisoryId to modified), repository.findAdvisoryModifiedAt(advisoryIds))
        assertEquals(setOf(advisoryId), repository.findAdvisoryRaw(advisoryIds).keys)

        assertEquals(0, repository.unlinkAdvisoriesExcept(technologyId, advisoryIds))
        assertEquals(listOf(advisoryId), advisoryLinks(technologyId))
        assertEquals(1, repository.unlinkAdvisoriesExcept(technologyId, advisoryIds.dropLast(1)))
        assertTrue(advisoryLinks(technologyId).isEmpty())
    }

    @Test
    fun `orphaned technology deletion accepts more ids than the PostgreSQL bind parameter limit`() {
        val orphan = npm(unique("orphan"), "1.0.0")

        assertEquals(1, ingestRepository.deleteOrphanedTechnologies(idsAround(orphan)))
        assertEquals(0, repository.findTechnologies(listOf(orphan)).size)
    }
}
