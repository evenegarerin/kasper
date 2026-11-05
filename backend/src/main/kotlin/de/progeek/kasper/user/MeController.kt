package de.progeek.kasper.user

import de.progeek.kasper.security.CurrentUser
import jakarta.validation.Valid
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import org.springframework.http.HttpStatus
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

data class AddEmailRequest(
    @field:NotBlank @field:Email @field:Size(max = 254) val email: String,
)

@RestController
@RequestMapping("/api/me")
class MeController(
    private val userService: UserService,
    private val userEmailService: UserEmailService,
) {

    @GetMapping
    fun me(): UserResponse =
        userService.findUser(CurrentUser.id())
            // Session refers to a user that no longer exists.
            ?: throw AuthenticationCredentialsNotFoundException("Unknown user")

    @PostMapping("/emails")
    @ResponseStatus(HttpStatus.CREATED)
    fun addEmail(@Valid @RequestBody request: AddEmailRequest): UserEmailResponse =
        userEmailService.addEmail(CurrentUser.id(), request.email)

    @DeleteMapping("/emails/{email}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun removeEmail(@PathVariable email: String) {
        userEmailService.removeEmail(CurrentUser.id(), email)
    }
}
