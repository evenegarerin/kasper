package de.progeek.kasper.token

import de.progeek.kasper.security.CurrentUser
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

data class CreateApiTokenRequest(@field:NotBlank @field:Size(max = 100) val name: String)

@RestController
@RequestMapping("/api/tokens")
class ApiTokenController(private val apiTokenService: ApiTokenService) {

    @GetMapping
    fun list(): List<ApiTokenSummary> = apiTokenService.list(CurrentUser.id())

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun create(@Valid @RequestBody request: CreateApiTokenRequest): CreatedApiToken =
        apiTokenService.create(CurrentUser.id(), request.name)

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(@PathVariable id: Long) {
        apiTokenService.delete(CurrentUser.id(), id)
    }
}
