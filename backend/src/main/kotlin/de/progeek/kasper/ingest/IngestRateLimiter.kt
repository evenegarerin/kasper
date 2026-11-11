package de.progeek.kasper.ingest

import de.progeek.kasper.config.KasperProperties
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

@Component
class IngestRateLimiter(
    properties: KasperProperties,
    private val clock: Clock,
) {

    private val limit = properties.ingest.rateLimitPerMinute
    private val requests = ConcurrentHashMap<String, ArrayDeque<Instant>>()

    fun tryAcquire(key: String): Duration? {
        if (requests.size > MAX_TRACKED_KEYS) purgeExpired()
        val now = clock.instant()
        var retryAfter: Duration? = null
        requests.compute(key) { _, existing ->
            (existing ?: ArrayDeque()).also { attempts ->
                prune(attempts, now)
                if (attempts.size >= limit) {
                    retryAfter = Duration.between(now, attempts.first().plus(WINDOW))
                } else {
                    attempts.addLast(now)
                }
            }
        }
        return retryAfter
    }

    @Scheduled(fixedDelay = 5, timeUnit = TimeUnit.MINUTES)
    fun purgeExpired() {
        val now = clock.instant()
        requests.keys.forEach { key ->
            requests.computeIfPresent(key) { _, attempts ->
                prune(attempts, now)
                attempts.ifEmpty { null }
            }
        }
    }

    private fun prune(attempts: ArrayDeque<Instant>, now: Instant) {
        val cutoff = now.minus(WINDOW)
        while (attempts.isNotEmpty() && !attempts.first().isAfter(cutoff)) {
            attempts.removeFirst()
        }
    }

    companion object {
        val WINDOW: Duration = Duration.ofMinutes(1)
        private const val MAX_TRACKED_KEYS = 100_000
    }
}
