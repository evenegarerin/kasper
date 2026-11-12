package de.progeek.kasper.matching

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.HttpServerErrorException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FeedRetryIntegrationTest : TechnologyGraphTest() {

    @Autowired
    lateinit var eolClient: EolClient

    @Autowired
    lateinit var osvClient: OsvClient

    private val cycles = """[{"cycle":"1","eol":false}]"""

    private fun failure(status: Int, headers: Map<String, String> = emptyMap()) =
        ExternalApiStub.Response(status, """{"error":"status $status"}""", headers = headers)

    private fun inSequence(vararg responses: ExternalApiStub.Response): (ExternalApiStub.Request) -> ExternalApiStub.Response {
        val calls = AtomicInteger()
        return { responses[minOf(calls.getAndIncrement(), responses.size - 1)] }
    }

    private fun serveProduct(product: String, vararg responses: ExternalApiStub.Response): String {
        val path = "/eol/$product.json"
        stub.on("GET", path, inSequence(*responses))
        return path
    }

    @Test
    fun `a 503 followed by a 200 succeeds`() {
        val product = unique("product")
        val path = serveProduct(product, failure(503), stub.json(cycles))

        assertEquals(listOf("1"), eolClient.cycles(product).map { it.cycle })
        assertEquals(2, requestsTo("GET", path).size)
    }

    @Test
    fun `502 and 504 are retried for OSV vulnerabilities and the OSV feed`() {
        val id = "GHSA-${unique("retry")}"
        stub.on("GET", "/osv/v1/vulns/$id", inSequence(failure(502), failure(504), stub.json(vulnJson(id, "left-pad"))))

        assertEquals(id, osvClient.fetchVulnerability(id)?.path("id")?.asString())
        assertEquals(3, requestsTo("GET", "/osv/v1/vulns/$id").size)

        val ecosystem = unique("ecosystem")
        val feedPath = "/osv-feed/$ecosystem/modified_id.csv"
        stub.on("GET", feedPath, inSequence(failure(503), ExternalApiStub.Response(200, "2026-11-10T00:00:00Z,OSV-1\n", "text/csv")))

        val changes = osvClient.modifiedSince(ecosystem, Instant.parse("2026-01-01T00:00:00Z"))
        assertEquals(listOf("OSV-1"), changes.entries.map { it.id })
        assertEquals(2, requestsTo("GET", feedPath).size)
    }

    @Test
    fun `a 429 waits for the Retry-After the server asks for`() {
        stub.on(
            "POST",
            "/osv/v1/querybatch",
            inSequence(failure(429, mapOf("Retry-After" to "1")), stub.json("""{"results":[{"vulns":[{"id":"OSV-2"}]}]}""")),
        )

        val started = System.nanoTime()
        val results = osvClient.queryBatch(listOf(OsvQuery("npm", unique(), "1.0.0")))
        val elapsed = Duration.ofNanos(System.nanoTime() - started)

        assertEquals(listOf("OSV-2"), results.single().map { it.id })
        assertEquals(2, requestsTo("POST", "/osv/v1/querybatch").size)
        assertTrue(elapsed >= Duration.ofMillis(950), "waited only $elapsed")
    }

    @Test
    fun `a Retry-After above the configured cap is not retried`() {
        val product = unique("product")
        val path = serveProduct(product, failure(429, mapOf("Retry-After" to "30")), stub.json(cycles))

        assertFailsWith<HttpClientErrorException.TooManyRequests> { eolClient.cycles(product) }
        assertEquals(1, requestsTo("GET", path).size)
    }

    @Test
    fun `client errors and other server errors are not retried`() {
        val missing = unique("product")
        val missingPath = serveProduct(missing, failure(404), stub.json(cycles))
        assertEquals(emptyList(), eolClient.cycles(missing))
        assertEquals(1, requestsTo("GET", missingPath).size)

        val invalid = unique("product")
        val invalidPath = serveProduct(invalid, failure(400), stub.json(cycles))
        assertFailsWith<HttpClientErrorException.BadRequest> { eolClient.cycles(invalid) }
        assertEquals(1, requestsTo("GET", invalidPath).size)

        val id = "GHSA-${unique("broken")}"
        stub.on("GET", "/osv/v1/vulns/$id", inSequence(failure(500), stub.json(vulnJson(id, "left-pad"))))
        assertFailsWith<HttpServerErrorException.InternalServerError> { osvClient.fetchVulnerability(id) }
        assertEquals(1, requestsTo("GET", "/osv/v1/vulns/$id").size)
    }

    @Test
    fun `exhausted retries surface the last failure`() {
        val product = unique("product")
        val path = serveProduct(product, failure(503))

        assertFailsWith<HttpServerErrorException.ServiceUnavailable> { eolClient.cycles(product) }
        assertEquals(4, requestsTo("GET", path).size)
    }

    @Test
    fun `repeated transient failures skip the feed until its circuit is closed`() {
        repeat(3) {
            val product = unique("down")
            serveProduct(product, failure(503))
            assertFailsWith<HttpServerErrorException.ServiceUnavailable> { eolClient.cycles(product) }
        }
        val product = unique("product")
        val path = serveProduct(product, stub.json(cycles))

        assertFailsWith<FeedUnavailableException> { eolClient.cycles(product) }
        assertEquals(0, requestsTo("GET", path).size)
        assertEquals(emptyList(), osvClient.queryBatch(listOf(OsvQuery("npm", unique(), "1.0.0"))).single())

        feedCircuits.closeAll()

        assertEquals(listOf("1"), eolClient.cycles(product).map { it.cycle })
    }
}
