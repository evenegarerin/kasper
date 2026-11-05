package de.progeek.kasper.ingest

import de.progeek.kasper.common.SecureTokens
import de.progeek.kasper.config.KasperProperties
import de.progeek.kasper.token.ApiTokenService
import de.progeek.kasper.user.UserEmailService
import de.progeek.kasper.web.ApiError
import de.progeek.kasper.web.ApiException
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController
import java.io.InputStream

/**
 * Scan upload from the pre-push scanner. Authenticated with a personal API token (`Authorization: Bearer kspr_...`),
 * not with the dashboard session. The body is read by hand so its size can be capped while reading.
 */
@RestController
class ScanController(
    private val apiTokenService: ApiTokenService,
    private val userEmailService: UserEmailService,
    private val rateLimiter: IngestRateLimiter,
    private val parser: ScanPayloadParser,
    private val scanIngestService: ScanIngestService,
    properties: KasperProperties,
) {

    private val maxPayloadBytes = properties.ingest.maxPayloadBytes

    @PostMapping("/api/v1/scans", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun ingest(request: HttpServletRequest): ResponseEntity<Any> {
        if (request.contentLengthLong > maxPayloadBytes) throw payloadTooLarge()

        val token = bearerToken(request) ?: throw invalidToken()
        val userId = apiTokenService.authenticate(token) ?: throw invalidToken()

        val retryAfter = rateLimiter.tryAcquire(SecureTokens.sha256Hex(token))
        if (retryAfter != null) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, maxOf(1, retryAfter.toSeconds() + 1).toString())
                .body(ApiError("rate_limited", "Too many scans; try again later"))
        }

        val body = readCapped(request.inputStream, maxPayloadBytes) ?: throw payloadTooLarge()
        val payload = parser.parse(body)
        if (!userEmailService.isVerifiedEmailOf(userId, payload.author.email)) {
            throw ApiException(
                HttpStatus.FORBIDDEN,
                "email_not_verified",
                "author.email is not a verified email address of this account",
            )
        }
        scanIngestService.ingest(userId, payload)
        return ResponseEntity.accepted().build()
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
        private const val BEARER_PREFIX = "Bearer "

        /** Reads at most [maxBytes] from [input]; returns null if the stream holds more than that. */
        internal fun readCapped(input: InputStream, maxBytes: Long): ByteArray? {
            val bytes = input.readNBytes(Math.toIntExact(maxBytes + 1))
            return if (bytes.size > maxBytes) null else bytes
        }
    }
}
