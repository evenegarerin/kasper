package de.progeek.kasper.ingest

import de.progeek.kasper.config.KasperProperties
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class IngestBulkheadIntegrationTest : ScanTestSupport() {

    @Autowired
    lateinit var bulkhead: IngestBulkhead

    @Autowired
    lateinit var properties: KasperProperties

    @Test
    fun `a scan is answered with 429 and Retry-After while every ingest slot is busy`() {
        val user = newUser()
        val slots = properties.ingest.maxConcurrent
        val occupied = CountDownLatch(slots)
        val release = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(slots)
        try {
            repeat(slots) {
                executor.submit {
                    bulkhead.run {
                        occupied.countDown()
                        release.await(30, TimeUnit.SECONDS)
                    }
                }
            }
            check(occupied.await(10, TimeUnit.SECONDS)) { "Bulkhead slots were not occupied" }

            postScan(user.token, validBasicPayload(user.email)).andExpect {
                status { isTooManyRequests() }
                jsonPath("$.error") { value("rate_limited") }
                header { string("Retry-After", properties.ingest.bulkheadRetryAfter.seconds.toString()) }
            }
        } finally {
            release.countDown()
            executor.shutdown()
            executor.awaitTermination(10, TimeUnit.SECONDS)
        }

        postScan(user.token, validBasicPayload(user.email)).andExpect { status { isAccepted() } }
    }
}
