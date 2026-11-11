package de.progeek.kasper.web

import org.springframework.http.HttpStatus
import java.time.Duration

data class ApiError(val error: String, val message: String)

open class ApiException(
    val status: HttpStatus,
    val code: String,
    override val message: String,
) : RuntimeException(message)

class NotFoundException(message: String = "Not found") :
    ApiException(HttpStatus.NOT_FOUND, "not_found", message)

class InvalidTokenException(message: String = "The token is invalid or has expired") :
    ApiException(HttpStatus.BAD_REQUEST, "invalid_token", message)

class RateLimitedException(
    val retryAfter: Duration,
    message: String = "Too many requests, try again later",
) : ApiException(HttpStatus.TOO_MANY_REQUESTS, "rate_limited", message) {

    fun retryAfterSeconds(): Long = ((retryAfter.toMillis() + MILLIS_PER_SECOND - 1) / MILLIS_PER_SECOND).coerceAtLeast(1)

    private companion object {
        const val MILLIS_PER_SECOND = 1000L
    }
}
