package de.progeek.kasper.account

import de.progeek.kasper.security.CurrentUser
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import jakarta.validation.Valid
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.authentication.logout.CookieClearingLogoutHandler
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/me")
class AccountController(
    private val accounts: AccountService,
    @param:Value("\${server.servlet.session.cookie.name:JSESSIONID}") private val sessionCookieName: String,
) {

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteAccount(
        @Valid @RequestBody request: DeleteAccountRequest,
        httpRequest: HttpServletRequest,
        httpResponse: HttpServletResponse,
    ) {
        accounts.deleteAccount(CurrentUser.id(), requireNotNull(request.password), httpRequest.remoteAddr)
        val authentication = SecurityContextHolder.getContext().authentication
        SecurityContextLogoutHandler().logout(httpRequest, httpResponse, authentication)
        CookieClearingLogoutHandler(sessionCookieName).logout(httpRequest, httpResponse, authentication)
    }

    @GetMapping("/export")
    fun export(): ResponseEntity<AccountExport> =
        ResponseEntity.ok()
            .contentType(MediaType.APPLICATION_JSON)
            .header(
                HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(EXPORT_FILE_NAME).build().toString(),
            )
            .body(accounts.export(CurrentUser.id()))

    private companion object {
        const val EXPORT_FILE_NAME = "kasper-export.json"
    }
}
