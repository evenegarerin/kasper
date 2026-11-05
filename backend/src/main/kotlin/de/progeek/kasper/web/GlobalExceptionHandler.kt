package de.progeek.kasper.web

import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.AuthenticationException
import org.springframework.validation.FieldError
import org.springframework.web.ErrorResponse
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.MissingServletRequestParameterException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.HandlerMethodValidationException
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException

/** Maps every exception that reaches MVC to the [ApiError] format. */
@RestControllerAdvice
class GlobalExceptionHandler {

    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(ApiException::class)
    fun handleApi(ex: ApiException): ResponseEntity<ApiError> = respond(ex.status, ex.code, ex.message)

    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun handleInvalidBody(ex: MethodArgumentNotValidException): ResponseEntity<ApiError> {
        val details = ex.bindingResult.allErrors.joinToString("; ") { error ->
            if (error is FieldError) "${error.field}: ${error.defaultMessage}" else error.defaultMessage.orEmpty()
        }
        return validationFailed(details.ifBlank { "Request validation failed" })
    }

    @ExceptionHandler(HandlerMethodValidationException::class)
    fun handleInvalidParameters(ex: HandlerMethodValidationException): ResponseEntity<ApiError> {
        val details = ex.parameterValidationResults.joinToString("; ") { result ->
            val name = result.methodParameter.parameterName ?: "parameter"
            "$name: ${result.resolvableErrors.joinToString(", ") { it.defaultMessage.orEmpty() }}"
        }
        return validationFailed(details.ifBlank { "Request validation failed" })
    }

    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun handleUnreadable(ex: HttpMessageNotReadableException): ResponseEntity<ApiError> =
        // Never echo parser details: they may contain parts of the request body.
        validationFailed("Malformed or incomplete request body")

    @ExceptionHandler(MethodArgumentTypeMismatchException::class)
    fun handleTypeMismatch(ex: MethodArgumentTypeMismatchException): ResponseEntity<ApiError> {
        // Don't echo the rejected value, only the parameter name and the expected type.
        val expected = ex.requiredType?.simpleName ?: "a different type"
        return validationFailed("${ex.name}: must be of type $expected")
    }

    @ExceptionHandler(MissingServletRequestParameterException::class)
    fun handleMissingParameter(ex: MissingServletRequestParameterException): ResponseEntity<ApiError> =
        validationFailed("${ex.parameterName}: required parameter is missing")

    @ExceptionHandler(AuthenticationException::class)
    fun handleAuthentication(ex: AuthenticationException): ResponseEntity<ApiError> =
        respond(HttpStatus.UNAUTHORIZED, "unauthorized", "Authentication required")

    @ExceptionHandler(AccessDeniedException::class)
    fun handleAccessDenied(ex: AccessDeniedException): ResponseEntity<ApiError> =
        respond(HttpStatus.FORBIDDEN, "forbidden", "Access denied")

    @ExceptionHandler(Exception::class)
    fun handleOther(ex: Exception): ResponseEntity<ApiError> {
        if (ex is ErrorResponse) {
            // Spring MVC exceptions (404 no handler, 405, 415, missing parameter, ...)
            val status = ex.statusCode
            return respond(status, codeFor(status), HttpStatus.resolve(status.value())?.reasonPhrase ?: "Error")
        }
        log.error("Unhandled exception", ex)
        return respond(HttpStatus.INTERNAL_SERVER_ERROR, "internal_error", "An unexpected error occurred")
    }

    private fun validationFailed(message: String) = respond(HttpStatus.BAD_REQUEST, "validation_failed", message)

    private fun respond(status: HttpStatusCode, code: String, message: String): ResponseEntity<ApiError> =
        ResponseEntity.status(status).body(ApiError(code, message))

    private fun codeFor(status: HttpStatusCode): String = when (status.value()) {
        400 -> "bad_request"
        401 -> "unauthorized"
        403 -> "forbidden"
        404 -> "not_found"
        405 -> "method_not_allowed"
        406 -> "not_acceptable"
        409 -> "conflict"
        413 -> "payload_too_large"
        415 -> "unsupported_media_type"
        429 -> "too_many_requests"
        else -> if (status.is4xxClientError) "bad_request" else "internal_error"
    }
}
