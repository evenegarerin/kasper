package de.progeek.kasper.common

import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

interface RateLimiter {

    fun tryAcquire(key: String, max: Int, window: Duration): Duration?

    fun retryAfter(key: String, max: Int, window: Duration): Duration?

    fun record(key: String, window: Duration)

    fun reset(key: String)
}

@Component
class InMemoryRateLimiter(private val clock: Clock) : RateLimiter {

    private class Hits(var window: Duration) {
        val times = ArrayDeque<Instant>()

        fun prune(now: Instant) {
            val cutoff = now.minus(window)
            while (times.isNotEmpty() && !times.first().isAfter(cutoff)) {
                times.removeFirst()
            }
        }

        fun retryAfter(now: Instant, max: Int): Duration? {
            if (times.size < max) return null
            val oldestThatMustExpire = times[times.size - max]
            return Duration.between(now, oldestThatMustExpire.plus(window))
        }
    }

    private val hits = ConcurrentHashMap<String, Hits>()

    override fun tryAcquire(key: String, max: Int, window: Duration): Duration? {
        if (hits.size > MAX_TRACKED_KEYS) purgeExpired()
        val now = clock.instant()
        var retryAfter: Duration? = null
        hits.compute(key) { _, existing ->
            (existing ?: Hits(window)).also { entry ->
                entry.window = window
                entry.prune(now)
                retryAfter = entry.retryAfter(now, max)
                if (retryAfter == null) entry.times.addLast(now)
            }
        }
        return retryAfter
    }

    override fun retryAfter(key: String, max: Int, window: Duration): Duration? {
        val now = clock.instant()
        var retryAfter: Duration? = null
        hits.computeIfPresent(key) { _, entry ->
            entry.window = window
            entry.prune(now)
            retryAfter = entry.retryAfter(now, max)
            entry.takeIf { it.times.isNotEmpty() }
        }
        return retryAfter
    }

    override fun record(key: String, window: Duration) {
        if (hits.size > MAX_TRACKED_KEYS) purgeExpired()
        val now = clock.instant()
        hits.compute(key) { _, existing ->
            (existing ?: Hits(window)).also { entry ->
                entry.window = window
                entry.prune(now)
                entry.times.addLast(now)
            }
        }
    }

    override fun reset(key: String) {
        hits.remove(key)
    }

    @Scheduled(fixedDelay = 5, timeUnit = TimeUnit.MINUTES)
    fun purgeExpired() {
        val now = clock.instant()
        hits.keys.forEach { key ->
            hits.computeIfPresent(key) { _, entry ->
                entry.prune(now)
                entry.takeIf { it.times.isNotEmpty() }
            }
        }
    }

    private companion object {
        const val MAX_TRACKED_KEYS = 100_000
    }
}
