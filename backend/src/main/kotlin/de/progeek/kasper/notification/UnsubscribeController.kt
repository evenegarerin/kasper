package de.progeek.kasper.notification

import de.progeek.kasper.common.RateLimiter
import de.progeek.kasper.config.KasperProperties
import de.progeek.kasper.web.InvalidTokenException
import de.progeek.kasper.web.RateLimitedException
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Duration

data class UnsubscribeRequest(val token: String? = null)

@RestController
@RequestMapping("/api/unsubscribe")
class UnsubscribeController(
    private val unsubscribe: UnsubscribeService,
    private val rateLimiter: RateLimiter,
    properties: KasperProperties,
) {

    private val limit = properties.rateLimit.unsubscribePerClient

    @PostMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun unsubscribe(@RequestBody request: UnsubscribeRequest, httpRequest: HttpServletRequest) {
        tryAcquire(httpRequest)?.let { throw RateLimitedException(it, "Too many unsubscribe requests, try again later") }
        if (!unsubscribe.unsubscribe(request.token)) {
            throw InvalidTokenException("The unsubscribe link is invalid")
        }
    }

    @PostMapping("/one-click")
    fun oneClick(@RequestParam(required = false) token: String?, httpRequest: HttpServletRequest): ResponseEntity<String> {
        if (tryAcquire(httpRequest) == null) {
            unsubscribe.unsubscribe(token)
        }
        return ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN).body("")
    }

    private fun tryAcquire(httpRequest: HttpServletRequest): Duration? =
        rateLimiter.tryAcquire("unsubscribe:client:${httpRequest.remoteAddr}", limit.max, limit.window)
}
