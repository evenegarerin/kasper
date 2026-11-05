package de.progeek.kasper.web

import org.springframework.http.HttpStatus

/** The single error body used by the whole API: `{ "error": "<code>", "message": "..." }`. */
data class ApiError(val error: String, val message: String)

/**
 * Throw from services or controllers to return a specific status and error code.
 * The message is sent to the client, so it must not contain secrets or internal details.
 */
open class ApiException(
    val status: HttpStatus,
    val code: String,
    override val message: String,
) : RuntimeException(message)

class NotFoundException(message: String = "Not found") :
    ApiException(HttpStatus.NOT_FOUND, "not_found", message)

class InvalidTokenException(message: String = "The token is invalid or has expired") :
    ApiException(HttpStatus.BAD_REQUEST, "invalid_token", message)
