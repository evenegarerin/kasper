package de.progeek.kasper.security

import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException
import org.springframework.security.core.context.SecurityContextHolder

object CurrentUser {

    fun id(): Long = idOrNull() ?: throw AuthenticationCredentialsNotFoundException("Not authenticated")

    fun idOrNull(): Long? =
        (SecurityContextHolder.getContext().authentication?.principal as? KasperPrincipal)?.userId
}
