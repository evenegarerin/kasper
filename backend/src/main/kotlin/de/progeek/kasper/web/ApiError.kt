package de.progeek.kasper.web

import org.springframework.http.HttpStatus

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
