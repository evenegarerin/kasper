package de.progeek.kasper.security

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.filter.OncePerRequestFilter

class CredentialVersionFilter(private val versions: CredentialVersions) : OncePerRequestFilter() {

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
        val principal = SecurityContextHolder.getContext().authentication?.principal as? KasperPrincipal
        if (principal != null && versions.currentVersion(principal.userId) != principal.credentialVersion) {
            request.getSession(false)?.invalidate()
            SecurityContextHolder.clearContext()
        }
        filterChain.doFilter(request, response)
    }
}
