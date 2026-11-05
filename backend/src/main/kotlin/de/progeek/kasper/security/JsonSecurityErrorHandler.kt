package de.progeek.kasper.security

import de.progeek.kasper.web.ApiError
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.AuthenticationException
import org.springframework.security.web.AuthenticationEntryPoint
import org.springframework.security.web.access.AccessDeniedHandler
import org.springframework.security.web.csrf.CsrfException
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/** Writes 401/403 responses from the security filter chain in the API error format (no redirects). */
@Component
class JsonSecurityErrorHandler(private val jsonMapper: JsonMapper) : AuthenticationEntryPoint, AccessDeniedHandler {

    override fun commence(
        request: HttpServletRequest,
        response: HttpServletResponse,
        authException: AuthenticationException,
    ) = write(response, HttpStatus.UNAUTHORIZED, ApiError("unauthorized", "Authentication required"))

    override fun handle(
        request: HttpServletRequest,
        response: HttpServletResponse,
        accessDeniedException: AccessDeniedException,
    ) {
        val body = if (accessDeniedException is CsrfException) {
            ApiError("invalid_csrf_token", "Missing or invalid CSRF token")
        } else {
            ApiError("forbidden", "Access denied")
        }
        write(response, HttpStatus.FORBIDDEN, body)
    }

    private fun write(response: HttpServletResponse, status: HttpStatus, body: ApiError) {
        response.status = status.value()
        response.contentType = MediaType.APPLICATION_JSON_VALUE
        response.characterEncoding = Charsets.UTF_8.name()
        jsonMapper.writeValue(response.outputStream, body)
    }
}
