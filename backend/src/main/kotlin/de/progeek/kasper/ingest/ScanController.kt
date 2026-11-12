package de.progeek.kasper.ingest

import de.progeek.kasper.common.RateLimiter
import de.progeek.kasper.common.SecureTokens
import de.progeek.kasper.config.KasperProperties
import de.progeek.kasper.token.ApiTokenService
import de.progeek.kasper.user.UserEmailService
import de.progeek.kasper.web.ApiException
import de.progeek.kasper.web.RateLimitedException
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.io.InputStream
import java.time.Duration

@RestController
class ScanController(
    private val apiTokenService: ApiTokenService,
    private val userEmailService: UserEmailService,
    private val rateLimiter: RateLimiter,
    private val parser: CycloneDxBomParser,
    private val scanIngestService: ScanIngestService,
    private val bulkhead: IngestBulkhead,
    properties: KasperProperties,
) {

    private val maxPayloadBytes = properties.ingest.maxPayloadBytes
    private val scansPerMinute = properties.ingest.rateLimitPerMinute

    @PostMapping("/api/v1/scans", consumes = [CYCLONEDX_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE])
    fun ingest(
        request: HttpServletRequest,
        @RequestParam("repository", required = false) repository: String?,
        @RequestParam("branch", required = false) branch: String?,
        @RequestParam("commit", required = false) commit: String?,
    ): ResponseEntity<Any> {
        if (request.contentLengthLong > maxPayloadBytes) throw payloadTooLarge()

        val token = bearerToken(request) ?: throw invalidToken()
        val userId = apiTokenService.authenticate(token) ?: throw invalidToken()

        rateLimiter.tryAcquire("ingest:token:" + SecureTokens.sha256Hex(token), scansPerMinute, SCAN_WINDOW)
            ?.let { throw RateLimitedException(it, "Too many scans; try again later") }

        bulkhead.run { ingestBody(request, userId, RepositoryHints(repository, branch, commit)) }
        return ResponseEntity.accepted().build()
    }

    private fun ingestBody(request: HttpServletRequest, userId: Long, hints: RepositoryHints) {
        val body = readCapped(request.inputStream, maxPayloadBytes) ?: throw payloadTooLarge()
        val parsed = parser.parse(body, hints)
        val authorEmail = parsed.authorEmail
        if (authorEmail != null && !userEmailService.isVerifiedEmailOf(userId, authorEmail)) {
            throw ApiException(
                HttpStatus.FORBIDDEN,
                "email_not_verified",
                "metadata.authors email is not a verified email address of this account",
            )
        }
        scanIngestService.ingest(userId, parsed.scan)
    }

    private fun bearerToken(request: HttpServletRequest): String? {
        val header = request.getHeader(HttpHeaders.AUTHORIZATION) ?: return null
        if (!header.regionMatches(0, BEARER_PREFIX, 0, BEARER_PREFIX.length, ignoreCase = true)) return null
        return header.substring(BEARER_PREFIX.length).trim().ifEmpty { null }
    }

    private fun invalidToken() = ApiException(HttpStatus.UNAUTHORIZED, "invalid_token", "Missing or invalid API token")

    private fun payloadTooLarge() =
        ApiException(HttpStatus.CONTENT_TOO_LARGE, "payload_too_large", "Payload exceeds $maxPayloadBytes bytes")

    companion object {
        const val CYCLONEDX_JSON_VALUE = "application/vnd.cyclonedx+json"
        private const val BEARER_PREFIX = "Bearer "
        private val SCAN_WINDOW: Duration = Duration.ofMinutes(1)

        internal fun readCapped(input: InputStream, maxBytes: Long): ByteArray? {
            val bytes = input.readNBytes(Math.toIntExact(maxBytes + 1))
            return if (bytes.size > maxBytes) null else bytes
        }
    }
}
