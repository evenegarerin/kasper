package de.progeek.kasper.matching

import de.progeek.kasper.notification.AlertService
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.LocalDate

@Service
class EolService(
    private val eol: EolClient,
    private val repository: MatchingRepository,
    private val alerts: AlertService,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun checkTechnologies(ids: Collection<Long>): List<Long> =
        evaluate(repository.findTechnologies(ids.toSet()), ProductCache())
            .filter { it.previouslyEol != true }
            .map { it.technologyId }

    fun refreshAll() {
        val cache = ProductCache()
        val transitions = mutableListOf<Long>()
        var afterId = 0L
        var checked = 0
        while (true) {
            val page = repository.findTechnologiesAfter(afterId, PAGE_SIZE)
            if (page.isEmpty()) break
            transitions += evaluate(page, cache).filter { it.previouslyEol == false }.map { it.technologyId }
            checked += page.size
            afterId = page.last().id
        }
        alerts.alertEolTransitions(transitions)
        log.info("Refreshed EOL state of {} technologies ({} became end-of-life)", checked, transitions.size)
    }

    private fun evaluate(technologies: List<StoredTechnology>, cache: ProductCache): List<EolState> {
        val today = LocalDate.now(clock)
        val now = clock.instant()
        val endOfLife = mutableListOf<EolState>()
        val unmatched = mutableListOf<Long>()
        for (technology in technologies) {
            val product = EolProducts.productFor(technology.kind, technology.ecosystem, technology.name)
            if (product == null) {
                unmatched += technology.id
                continue
            }
            val cycles = cache.cycles(product) ?: continue
            val cycle = EolCycles.select(technology.version, cycles)
            if (cycle == null) {
                unmatched += technology.id
                continue
            }
            val isEol = cycle.isEol(today)
            val previous = repository.upsertEol(technology.id, product, cycle.cycle, cycle.eolDate, isEol, now)
            if (isEol) endOfLife += EolState(technology.id, previous)
        }
        repository.deleteEol(unmatched)
        return endOfLife
    }

    private data class EolState(val technologyId: Long, val previouslyEol: Boolean?)

    private inner class ProductCache {
        private val products = HashMap<String, List<EolCycle>?>()

        fun cycles(product: String): List<EolCycle>? {
            if (product in products) return products[product]
            val fetched = try {
                eol.cycles(product)
            } catch (ex: Exception) {
                log.warn("Fetching endoflife.date product {} failed: {}", product, ex.javaClass.simpleName)
                null
            }
            products[product] = fetched
            return fetched
        }
    }

    private companion object {
        const val PAGE_SIZE = 500
    }
}
