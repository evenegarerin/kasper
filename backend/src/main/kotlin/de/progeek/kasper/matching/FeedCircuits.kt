package de.progeek.kasper.matching

import de.progeek.kasper.config.KasperProperties
import org.slf4j.LoggerFactory
import org.springframework.core.retry.RetryListener
import org.springframework.core.retry.RetryPolicy
import org.springframework.core.retry.RetryState
import org.springframework.core.retry.RetryTemplate
import org.springframework.core.retry.Retryable
import org.springframework.http.HttpHeaders
import org.springframework.stereotype.Component
import org.springframework.util.backoff.BackOff
import org.springframework.util.backoff.BackOffExecution
import org.springframework.util.backoff.ExponentialBackOff
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.Supplier

class FeedUnavailableException(feed: String, until: Instant) :
    RestClientException("$feed is skipped until $until after repeated transient failures")

object FeedFailures {
    private val RETRYABLE_STATUSES = setOf(429, 502, 503, 504)

    fun isTransient(failure: Throwable): Boolean = when (failure) {
        is FeedUnavailableException -> true
        is ResourceAccessException -> true
        is RestClientResponseException -> failure.statusCode.value() in RETRYABLE_STATUSES
        else -> false
    }

    fun retryAfter(failure: Throwable, clock: Clock): Duration? {
        if (failure !is RestClientResponseException) return null
        val header = failure.responseHeaders?.getFirst(HttpHeaders.RETRY_AFTER)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        header.toLongOrNull()?.let { return Duration.ofSeconds(it.coerceAtLeast(0)) }
        return try {
            Duration.between(clock.instant(), ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant())
                .coerceAtLeast(Duration.ZERO)
        } catch (ex: DateTimeParseException) {
            null
        }
    }
}

@Component
class FeedCircuits(
    private val properties: KasperProperties,
    private val clock: Clock,
) {
    private val circuits = CopyOnWriteArrayList<FeedCircuit>()

    fun circuit(feed: String): FeedCircuit = FeedCircuit(feed, properties.feedRetry, clock).also { circuits += it }

    fun closeAll() {
        circuits.forEach { it.close() }
    }
}

class FeedCircuit(
    private val feed: String,
    private val settings: KasperProperties.FeedRetry,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val consecutiveTransientFailures = AtomicInteger()

    @Volatile
    private var openUntil: Instant? = null

    fun <T> call(request: () -> T): T {
        val skippedUntil = openUntil
        if (skippedUntil != null && clock.instant() < skippedUntil) throw FeedUnavailableException(feed, skippedUntil)
        val template = RetryTemplate(TransientFailurePolicy(settings, clock)).apply { retryListener = RetryLogger(feed) }
        val result = try {
            template.invoke(Supplier { request() })
        } catch (ex: RuntimeException) {
            recordFailure(ex)
            throw ex
        }
        close()
        return result
    }

    fun close() {
        consecutiveTransientFailures.set(0)
        openUntil = null
    }

    private fun recordFailure(failure: RuntimeException) {
        if (!FeedFailures.isTransient(failure)) {
            close()
            return
        }
        if (consecutiveTransientFailures.incrementAndGet() >= settings.circuitOpenAfter) {
            val until = clock.instant().plus(settings.circuitOpenFor)
            openUntil = until
            log.warn("{} failed {} times in a row; skipping it until {}", feed, consecutiveTransientFailures.get(), until)
        }
    }

    private class RetryLogger(private val feed: String) : RetryListener {
        private val log = LoggerFactory.getLogger(FeedCircuit::class.java)

        override fun beforeRetry(retryPolicy: RetryPolicy, retryable: Retryable<*>, retryState: RetryState) {
            log.info("Retrying {} (retry {}) after {}", feed, retryState.retryCount, retryState.lastException?.toString())
        }
    }

    private class TransientFailurePolicy(
        private val settings: KasperProperties.FeedRetry,
        private val clock: Clock,
    ) : RetryPolicy {
        @Volatile
        private var requestedDelay: Duration = Duration.ZERO

        override fun shouldRetry(throwable: Throwable): Boolean {
            if (!FeedFailures.isTransient(throwable)) return false
            val retryAfter = FeedFailures.retryAfter(throwable, clock) ?: Duration.ZERO
            if (retryAfter > settings.maxRetryAfter) return false
            requestedDelay = retryAfter
            return true
        }

        override fun getTimeout(): Duration = settings.timeout

        override fun getBackOff(): BackOff = BackOff {
            val exponential = ExponentialBackOff(settings.initialDelay.toMillis(), settings.multiplier).apply {
                maxInterval = settings.maxDelay.toMillis()
                jitter = settings.jitter.toMillis()
                maxAttempts = settings.maxRetries.toLong()
            }.start()
            BackOffExecution {
                val next = exponential.nextBackOff()
                if (next == BackOffExecution.STOP) next else maxOf(next, requestedDelay.toMillis())
            }
        }
    }
}
