package de.progeek.kasper.auth

import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * In-memory limit on failed logins: at most [MAX_FAILURES] failures per key (email + client IP) within
 * [WINDOW]. Per instance only; good enough as brute-force friction, not a distributed limiter.
 */
@Component
class LoginRateLimiter(private val clock: Clock) {

    private val failures = ConcurrentHashMap<String, ArrayDeque<Instant>>()

    fun isBlocked(key: String): Boolean {
        val now = clock.instant()
        var blocked = false
        failures.computeIfPresent(key) { _, attempts ->
            prune(attempts, now)
            blocked = attempts.size >= MAX_FAILURES
            attempts.ifEmpty { null }
        }
        return blocked
    }

    fun recordFailure(key: String) {
        if (failures.size > MAX_TRACKED_KEYS) purgeExpired()
        val now = clock.instant()
        failures.compute(key) { _, existing ->
            (existing ?: ArrayDeque()).also {
                prune(it, now)
                it.addLast(now)
            }
        }
    }

    fun reset(key: String) {
        failures.remove(key)
    }

    @Scheduled(fixedDelay = 5, timeUnit = TimeUnit.MINUTES)
    fun purgeExpired() {
        val now = clock.instant()
        failures.keys.forEach { key ->
            failures.computeIfPresent(key) { _, attempts ->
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
        const val MAX_FAILURES = 10
        val WINDOW: Duration = Duration.ofMinutes(15)
        private const val MAX_TRACKED_KEYS = 100_000
    }
}
