package de.progeek.kasper.matching

import de.progeek.kasper.MutableClock
import de.progeek.kasper.config.KasperProperties
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.HttpServerErrorException
import org.springframework.web.client.ResourceAccessException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FeedCircuitTest {

    private val clock = MutableClock(Instant.parse("2026-11-12T03:30:00Z"))

    private val settings = KasperProperties.FeedRetry(
        maxRetries = 2,
        initialDelay = Duration.ofMillis(5),
        multiplier = 2.0,
        maxDelay = Duration.ofMillis(20),
        jitter = Duration.ZERO,
        maxRetryAfter = Duration.ofSeconds(1),
        timeout = Duration.ofSeconds(10),
        circuitOpenAfter = 2,
        circuitOpenFor = Duration.ofHours(1),
    )

    private fun timeout() = ResourceAccessException("I/O error: Read timed out", SocketTimeoutException("Read timed out"))

    private fun refused() = ResourceAccessException("I/O error: Connection refused", ConnectException("Connection refused"))

    private fun withRetryAfter(status: HttpStatus, value: String) =
        HttpClientErrorException.create(status, status.reasonPhrase, HttpHeaders().apply { set(HttpHeaders.RETRY_AFTER, value) }, ByteArray(0), null)

    @Test
    fun `timeouts and connection errors are retried`() {
        val circuit = FeedCircuit("test feed", settings, clock)
        var attempts = 0

        val result = circuit.call {
            attempts++
            when (attempts) {
                1 -> throw timeout()
                2 -> throw refused()
                else -> "ok"
            }
        }

        assertEquals("ok", result)
        assertEquals(3, attempts)
    }

    @Test
    fun `retries stop after the configured number`() {
        val circuit = FeedCircuit("test feed", settings, clock)
        var attempts = 0

        assertFailsWith<ResourceAccessException> {
            circuit.call<String> {
                attempts++
                throw timeout()
            }
        }
        assertEquals(3, attempts)
    }

    @Test
    fun `the circuit opens after consecutive transient failures and closes after the configured time`() {
        val circuit = FeedCircuit("test feed", settings, clock)
        repeat(2) { assertFailsWith<ResourceAccessException> { circuit.call<String> { throw refused() } } }
        var attempts = 0

        assertFailsWith<FeedUnavailableException> { circuit.call { attempts++ } }
        assertEquals(0, attempts)

        clock.advance(Duration.ofHours(1))

        circuit.call { attempts++ }
        assertEquals(1, attempts)
    }

    @Test
    fun `a non-transient failure or a success resets the failure count`() {
        val circuit = FeedCircuit("test feed", settings, clock)
        assertFailsWith<ResourceAccessException> { circuit.call<String> { throw refused() } }
        assertFailsWith<HttpClientErrorException> { circuit.call<String> { throw HttpClientErrorException(HttpStatus.NOT_FOUND) } }
        assertFailsWith<ResourceAccessException> { circuit.call<String> { throw refused() } }

        assertEquals("ok", circuit.call { "ok" })
    }

    @Test
    fun `only timeouts, connection errors, 429, 502, 503 and 504 are transient`() {
        assertTrue(FeedFailures.isTransient(timeout()))
        assertTrue(FeedFailures.isTransient(refused()))
        listOf(HttpStatus.BAD_GATEWAY, HttpStatus.SERVICE_UNAVAILABLE, HttpStatus.GATEWAY_TIMEOUT).forEach {
            assertTrue(FeedFailures.isTransient(HttpServerErrorException.create(it, it.reasonPhrase, HttpHeaders(), ByteArray(0), null)))
        }
        assertTrue(FeedFailures.isTransient(HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS)))
        assertFalse(FeedFailures.isTransient(HttpServerErrorException(HttpStatus.INTERNAL_SERVER_ERROR)))
        assertFalse(FeedFailures.isTransient(HttpClientErrorException(HttpStatus.FORBIDDEN)))
        assertFalse(FeedFailures.isTransient(IllegalStateException("parse error")))
    }

    @Test
    fun `Retry-After is read as seconds or as an HTTP date`() {
        assertEquals(Duration.ofSeconds(7), FeedFailures.retryAfter(withRetryAfter(HttpStatus.TOO_MANY_REQUESTS, "7"), clock))
        val date = DateTimeFormatter.RFC_1123_DATE_TIME.format(clock.instant().plusSeconds(90).atZone(ZoneOffset.UTC))
        assertEquals(Duration.ofSeconds(90), FeedFailures.retryAfter(withRetryAfter(HttpStatus.TOO_MANY_REQUESTS, date), clock))
        assertNull(FeedFailures.retryAfter(withRetryAfter(HttpStatus.TOO_MANY_REQUESTS, "soon"), clock))
        assertNull(FeedFailures.retryAfter(timeout(), clock))
    }
}
