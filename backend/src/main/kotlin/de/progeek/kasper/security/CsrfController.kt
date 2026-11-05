package de.progeek.kasper.security

import org.springframework.http.ResponseEntity
import org.springframework.security.web.csrf.CsrfToken
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

@RestController
class CsrfController {

    /** Sets the `XSRF-TOKEN` cookie. The SPA echoes its value in the `X-XSRF-TOKEN` header on unsafe requests. */
    @GetMapping("/api/csrf")
    fun csrf(token: CsrfToken): ResponseEntity<Void> {
        token.token // loading the deferred token makes the repository write the cookie
        return ResponseEntity.noContent().build()
    }
}
