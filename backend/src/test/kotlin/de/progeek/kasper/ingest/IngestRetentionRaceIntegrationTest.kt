package de.progeek.kasper.ingest

import de.progeek.kasper.matching.TechnologyGraphTest
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class IngestRetentionRaceIntegrationTest : TechnologyGraphTest() {

    @Autowired
    lateinit var ingestRepository: IngestRepository

    @Autowired
    lateinit var ingestRetention: IngestRetentionService

    private fun technologyExists(id: Long): Boolean =
        jdbc.sql("SELECT count(*) FROM technology WHERE id = :id").param("id", id).query(Int::class.javaObjectType).single() == 1

    private fun linkedTechnologies(branchId: Long): List<Long> =
        jdbc.sql("SELECT technology_id FROM branch_technology WHERE branch_id = :id").param("id", branchId)
            .query(Long::class.javaObjectType).list().filterNotNull()

    private fun waitForBlockedLock() {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS)
        while (System.nanoTime() < deadline) {
            val waiting = jdbc.sql("SELECT count(*) FROM pg_locks WHERE NOT granted").query(Int::class.javaObjectType).single()
            if (waiting > 0) return
            Thread.sleep(POLL_MILLIS)
        }
        error("No transaction started waiting for a lock")
    }

    private fun CountDownLatch.awaitOrFail() = assertTrue(await(WAIT_SECONDS, TimeUnit.SECONDS), "timed out")

    private fun ingestInBackground(key: TechnologyKey, branchId: Long, afterUpsert: () -> Unit = {}): Pair<Thread, AtomicReference<Any>> {
        val outcome = AtomicReference<Any>()
        val worker = thread {
            try {
                transactionTemplate.executeWithoutResult {
                    val id = ingestRepository.upsertTechnologies(listOf(key), emptyMap(), Instant.now()).idsByKey.getValue(key)
                    afterUpsert()
                    ingestRepository.replaceBranchTechnologies(branchId, mapOf(id to true))
                    outcome.set(id)
                }
            } catch (ex: Exception) {
                outcome.set(ex)
            }
        }
        return worker to outcome
    }

    @Test
    fun `retention skips a technology that a running ingest reuses`() {
        val name = unique("race-reuse")
        val existing = npm(name, "1.0.0")
        val branchId = createBranch(createRepository(createUser().id))
        val upserted = CountDownLatch(1)
        val release = CountDownLatch(1)

        val (worker, outcome) = ingestInBackground(TechnologyKey("package", "npm", name, "1.0.0"), branchId) {
            upserted.countDown()
            release.await(WAIT_SECONDS, TimeUnit.SECONDS)
        }
        upserted.awaitOrFail()
        ingestRetention.deleteOrphanedTechnologies()
        assertTrue(technologyExists(existing), "retention must not delete a row the ingest has locked")
        release.countDown()
        worker.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS))

        assertEquals(existing, outcome.get())
        assertEquals(listOf(existing), linkedTechnologies(branchId))
    }

    @Test
    fun `an ingest waiting on a technology that retention deletes inserts it again instead of failing`() {
        val name = unique("race-delete")
        val existing = npm(name, "1.0.0")
        val branchId = createBranch(createRepository(createUser().id))
        val locked = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        val retentionFailure = AtomicReference<Exception>()

        val retention = thread {
            try {
                transactionTemplate.executeWithoutResult {
                    jdbc.sql("SELECT id FROM technology WHERE id = :id FOR UPDATE").param("id", existing)
                        .query(Long::class.javaObjectType).single()
                    locked.countDown()
                    proceed.await(WAIT_SECONDS, TimeUnit.SECONDS)
                    ingestRepository.deleteOrphanedTechnologies(listOf(existing))
                }
            } catch (ex: Exception) {
                retentionFailure.set(ex)
            }
        }
        locked.awaitOrFail()

        val (worker, outcome) = ingestInBackground(TechnologyKey("package", "npm", name, "1.0.0"), branchId)
        waitForBlockedLock()
        proceed.countDown()
        retention.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS))
        worker.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS))

        assertEquals(null, retentionFailure.get())
        val result = assertNotNull(outcome.get())
        assertTrue(result is Long, "ingest failed: $result")
        assertNotEquals(existing, result)
        assertTrue(technologyExists(result))
        assertEquals(listOf(result), linkedTechnologies(branchId))
    }

    private companion object {
        const val WAIT_SECONDS = 30L
        const val POLL_MILLIS = 20L
    }
}
