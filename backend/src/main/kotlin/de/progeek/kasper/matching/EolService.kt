package de.progeek.kasper.matching

import de.progeek.kasper.notification.AlertService
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.LocalDate

/**
 * Determines the end-of-life state of runtime and container-image technologies via endoflife.date.
 * Runs at ingest for new technologies (feeds the scan report) and daily for all of them; only the daily run
 * alerts on transitions to EOL.
 */
@Service
class EolService(
    private val eol: EolClient,
    private val repository: MatchingRepository,
    private val alerts: AlertService,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Checks the given technologies and returns the ids that changed from not-EOL (or unknown) to EOL. */
    fun checkTechnologies(ids: Collection<Long>): List<Long> =
        evaluate(repository.findTechnologies(ids.toSet()), ProductCache())

    @Scheduled(cron = "\${kasper.jobs.eol-cron}")
    @SchedulerLock(name = "eol-refresh")
    fun refreshAll() {
        val cache = ProductCache()
        val transitions = mutableListOf<Long>()
        var afterId = 0L
        var checked = 0
        while (true) {
            val page = repository.findEolCandidates(afterId, PAGE_SIZE)
            if (page.isEmpty()) break
            transitions += evaluate(page, cache)
            checked += page.size
            afterId = page.last().id
        }
        alerts.alertEolTransitions(transitions)
        log.info("Refreshed EOL state of {} technologies ({} became end-of-life)", checked, transitions.size)
    }

    private fun evaluate(technologies: List<StoredTechnology>, cache: ProductCache): List<Long> {
        val today = LocalDate.now(clock)
        val now = clock.instant()
        return technologies.mapNotNull { technology ->
            val product = EolProducts.productFor(technology.kind, technology.name) ?: return@mapNotNull null
            val cycle = EolCycles.select(technology.version, cache.cycles(product)) ?: return@mapNotNull null
            val isEol = cycle.isEol(today)
            val previous = repository.upsertEol(technology.id, product, cycle.cycle, cycle.eolDate, isEol, now)
            technology.id.takeIf { isEol && previous != true }
        }
    }

    /** Caches endoflife.date responses for one run; a failed product is cached as empty so it's tried once. */
    private inner class ProductCache {
        private val products = HashMap<String, List<EolCycle>>()

        fun cycles(product: String): List<EolCycle> = products.getOrPut(product) {
            try {
                eol.cycles(product)
            } catch (ex: Exception) {
                log.warn("Fetching endoflife.date product {} failed: {}", product, ex.javaClass.simpleName)
                emptyList()
            }
        }
    }

    private companion object {
        const val PAGE_SIZE = 500
    }
}
