package de.progeek.kasper.user

import de.progeek.kasper.common.UploadableEmail
import de.progeek.kasper.security.CurrentUser
import de.progeek.kasper.web.ApiException
import jakarta.servlet.http.HttpServletRequest
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import org.springframework.http.HttpStatus
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper

data class AddEmailRequest(
    @field:NotBlank @field:UploadableEmail @field:Size(max = 254) val email: String,
)

@RestController
@RequestMapping("/api/me")
class MeController(
    private val userService: UserService,
    private val userEmailService: UserEmailService,
    private val jsonMapper: JsonMapper,
) {

    @GetMapping
    fun me(): UserResponse =
        userService.findUser(CurrentUser.id())
            ?: throw AuthenticationCredentialsNotFoundException("Unknown user")

    @PostMapping("/emails")
    @ResponseStatus(HttpStatus.CREATED)
    fun addEmail(@Valid @RequestBody request: AddEmailRequest, httpRequest: HttpServletRequest): UserEmailResponse =
        userEmailService.addEmail(CurrentUser.id(), request.email, httpRequest.remoteAddr)

    @DeleteMapping("/emails/{email}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun removeEmail(@PathVariable email: String) {
        userEmailService.removeEmail(CurrentUser.id(), email)
    }

    @PutMapping("/mail-language")
    fun updateMailLanguage(@RequestBody(required = false) body: String?): UserResponse {
        val language = MailLanguage.fromCode(mailLanguageCodeOf(body))
            ?: throw ApiException(HttpStatus.BAD_REQUEST, "invalid_mail_language", "mailLanguage must be one of: en, de")
        return userService.updateMailLanguage(CurrentUser.id(), language)
            ?: throw AuthenticationCredentialsNotFoundException("Unknown user")
    }

    private fun mailLanguageCodeOf(body: String?): String? {
        if (body.isNullOrBlank()) return null
        val parsed = try {
            jsonMapper.readValue(body, Map::class.java)
        } catch (_: JacksonException) {
            return null
        }
        return parsed?.get("mailLanguage") as? String
    }
}
