package de.progeek.kasper.ingest

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant

@Service
class IngestRetentionService(
    private val ingest: IngestRepository,
    private val transactions: TransactionTemplate,
) {

    @Transactional
    fun deleteScansReceivedBefore(cutoff: Instant): Int = ingest.deleteScansReceivedBefore(cutoff)

    fun deleteOrphanedTechnologies(): Int {
        var deleted = 0
        while (true) {
            val batch = transactions.execute {
                val ids = ingest.lockOrphanedTechnologies(ORPHAN_BATCH_SIZE)
                ids.size to ingest.deleteOrphanedTechnologies(ids)
            } ?: break
            deleted += batch.second
            if (batch.first < ORPHAN_BATCH_SIZE || batch.second == 0) break
        }
        return deleted
    }

    private companion object {
        const val ORPHAN_BATCH_SIZE = 1000
    }
}
