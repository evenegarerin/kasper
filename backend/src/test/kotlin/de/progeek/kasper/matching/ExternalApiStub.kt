package de.progeek.kasper.matching

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.springframework.boot.EnvironmentPostProcessor
import org.springframework.boot.SpringApplication
import org.springframework.core.Ordered
import org.springframework.core.env.ConfigurableEnvironment
import org.springframework.core.env.MapPropertySource
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * In-process HTTP stub for OSV.dev, the OSV GCS export and endoflife.date, so no test ever calls the real services.
 *
 * Started once per JVM on a free loopback port. [ExternalApiStubEnvironmentPostProcessor] points
 * `kasper.osv.*` and `kasper.eol.*` at it for every context with the `test` profile (including other
 * packages' tests, whose ingests trigger matching). Defaults: `querybatch` answers "no vulnerabilities" for every
 * query, everything else is 404. Tests register routes with [on] and call [reset] before each test.
 */
object ExternalApiStub {

    data class Request(val method: String, val path: String, val body: String)

    class Response(val status: Int, val body: String, val contentType: String = "application/json")

    private val routes = ConcurrentHashMap<String, (Request) -> Response>()
    private val recorded = CopyOnWriteArrayList<Request>()

    private val server: HttpServer by lazy {
        HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
            createContext("/") { exchange -> handle(exchange) }
            executor = Executors.newCachedThreadPool { runnable -> Thread(runnable, "external-api-stub").apply { isDaemon = true } }
            start()
        }
    }

    val baseUrl: String
        get() = "http://${server.address.hostString}:${server.address.port}"

    val requests: List<Request>
        get() = recorded.toList()

    /** Registers a handler for `METHOD path` (path including the `/osv`, `/osv-feed` or `/eol` prefix). */
    fun on(method: String, path: String, handler: (Request) -> Response) {
        routes["$method $path"] = handler
    }

    fun json(body: String, status: Int = 200) = Response(status, body)

    fun reset() {
        routes.clear()
        recorded.clear()
    }

    private fun handle(exchange: HttpExchange) {
        exchange.use {
            val request = Request(
                method = it.requestMethod,
                path = it.requestURI.rawPath,
                body = it.requestBody.readBytes().toString(Charsets.UTF_8),
            )
            recorded += request
            val response = try {
                routes["${request.method} ${request.path}"]?.invoke(request) ?: default(request)
            } catch (ex: Exception) {
                Response(500, """{"error":"${ex.javaClass.simpleName}"}""")
            }
            val bytes = response.body.toByteArray(Charsets.UTF_8)
            it.responseHeaders.add("Content-Type", response.contentType)
            it.sendResponseHeaders(response.status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            if (bytes.isNotEmpty()) it.responseBody.write(bytes)
        }
    }

    private fun default(request: Request): Response {
        if (request.method == "POST" && request.path == "/osv/v1/querybatch") {
            val count = Regex("\"package\"").findAll(request.body).count()
            return json("""{"results":[${List(count) { "{}" }.joinToString(",")}]}""")
        }
        return json("""{"code":5,"message":"Not found"}""", status = 404)
    }
}

/** Points the external API base URLs of every `test`-profile context at [ExternalApiStub]. */
class ExternalApiStubEnvironmentPostProcessor : EnvironmentPostProcessor, Ordered {

    override fun postProcessEnvironment(environment: ConfigurableEnvironment, application: SpringApplication) {
        if ("test" !in environment.activeProfiles) return
        val base = ExternalApiStub.baseUrl
        environment.propertySources.addFirst(
            MapPropertySource(
                "externalApiStub",
                mapOf(
                    "kasper.osv.base-url" to "$base/osv",
                    "kasper.osv.feed-base-url" to "$base/osv-feed",
                    "kasper.eol.base-url" to "$base/eol",
                ),
            ),
        )
    }

    override fun getOrder(): Int = Ordered.LOWEST_PRECEDENCE
}
