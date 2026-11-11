package de.progeek.kasper.notification

import de.progeek.kasper.web.InvalidTokenException
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

data class UnsubscribeRequest(val token: String? = null)

@RestController
@RequestMapping("/api/unsubscribe")
class UnsubscribeController(private val unsubscribe: UnsubscribeService) {

    @PostMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun unsubscribe(@RequestBody request: UnsubscribeRequest) {
        if (!unsubscribe.unsubscribe(request.token)) {
            throw InvalidTokenException("The unsubscribe link is invalid")
        }
    }

    @PostMapping("/one-click")
    fun oneClick(@RequestParam(required = false) token: String?): ResponseEntity<String> {
        unsubscribe.unsubscribe(token)
        return ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN).body("")
    }
}
