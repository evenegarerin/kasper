package de.progeek.kasper.ingest

import de.progeek.kasper.config.KasperProperties
import de.progeek.kasper.web.RateLimitedException
import org.springframework.stereotype.Component
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

@Component
class IngestBulkhead(properties: KasperProperties) {

    private val permits = Semaphore(properties.ingest.maxConcurrent, true)
    private val maxWaitNanos = properties.ingest.bulkheadWait.toNanos()
    private val retryAfter = properties.ingest.bulkheadRetryAfter

    fun <T> run(block: () -> T): T {
        if (!permits.tryAcquire(maxWaitNanos, TimeUnit.NANOSECONDS)) {
            throw RateLimitedException(retryAfter, "Too many scans are being processed; try again later")
        }
        try {
            return block()
        } finally {
            permits.release()
        }
    }
}
