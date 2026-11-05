package de.progeek.kasper.security

import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException
import org.springframework.security.core.context.SecurityContextHolder

/**
 * Access to the logged-in dashboard user from controllers: `CurrentUser.id()`.
 *
 * Reads the request's SecurityContext (populated from the session). Throws
 * [AuthenticationCredentialsNotFoundException] when nobody is logged in, which the API maps to 401.
 * Only meaningful on session-authenticated endpoints; the bearer-token ingest endpoint must use
 * `ApiTokenService.authenticate` instead.
 */
object CurrentUser {

    fun id(): Long = idOrNull() ?: throw AuthenticationCredentialsNotFoundException("Not authenticated")

    fun idOrNull(): Long? =
        (SecurityContextHolder.getContext().authentication?.principal as? KasperPrincipal)?.userId
}
