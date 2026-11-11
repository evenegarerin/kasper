package de.progeek.kasper.auth

import de.progeek.kasper.common.UploadableEmail
import de.progeek.kasper.security.KasperPrincipal
import de.progeek.kasper.user.UserResponse
import de.progeek.kasper.user.UserService
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import org.springframework.http.HttpStatus
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.context.SecurityContextRepository
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

private const val PASSWORD_MIN = 12
private const val PASSWORD_MAX = 1024

data class RegisterRequest(
    @field:NotBlank @field:UploadableEmail @field:Size(max = 254) val email: String,
    @field:NotBlank
    @field:Size(min = PASSWORD_MIN, max = PASSWORD_MAX, message = "must be between 12 and 1024 characters")
    val password: String,
)

data class VerifyRequest(@field:NotBlank @field:Size(max = 256) val token: String)

data class LoginRequest(
    @field:NotBlank @field:Size(max = 254) val email: String,
    @field:NotBlank @field:Size(max = PASSWORD_MAX) val password: String,
)

data class PasswordResetRequest(@field:NotBlank @field:Size(max = 254) val email: String)

data class PasswordResetConfirmRequest(
    @field:NotBlank @field:Size(max = 256) val token: String,
    @field:NotBlank
    @field:Size(min = PASSWORD_MIN, max = PASSWORD_MAX, message = "must be between 12 and 1024 characters")
    val password: String,
)

/** Public authentication endpoints. Logout (`POST /api/auth/logout`) is handled by the security filter chain. */
@RestController
@RequestMapping("/api/auth")
class AuthController(
    private val authService: AuthService,
    private val passwordResetService: PasswordResetService,
    private val userService: UserService,
    private val securityContextRepository: SecurityContextRepository,
) {

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    fun register(@Valid @RequestBody request: RegisterRequest) {
        authService.register(request.email, request.password)
    }

    @PostMapping("/verify")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun verify(@Valid @RequestBody request: VerifyRequest) {
        authService.verifyEmail(request.token)
    }

    @PostMapping("/login")
    fun login(
        @Valid @RequestBody request: LoginRequest,
        httpRequest: HttpServletRequest,
        httpResponse: HttpServletResponse,
    ): UserResponse {
        val userId = authService.authenticate(request.email, request.password, httpRequest.remoteAddr)

        val authentication = UsernamePasswordAuthenticationToken.authenticated(
            KasperPrincipal(userId),
            null,
            listOf(SimpleGrantedAuthority("ROLE_USER")),
        )
        val context = SecurityContextHolder.createEmptyContext().apply { this.authentication = authentication }
        SecurityContextHolder.setContext(context)
        // Session fixation protection: new id for an existing session, otherwise a fresh session.
        if (httpRequest.getSession(false) != null) httpRequest.changeSessionId() else httpRequest.getSession(true)
        securityContextRepository.saveContext(context, httpRequest, httpResponse)

        return checkNotNull(userService.findUser(userId)) { "User $userId vanished during login" }
    }

    @PostMapping("/password-reset/request")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun requestPasswordReset(@Valid @RequestBody request: PasswordResetRequest) {
        passwordResetService.requestReset(request.email)
    }

    @PostMapping("/password-reset/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun confirmPasswordReset(@Valid @RequestBody request: PasswordResetConfirmRequest) {
        passwordResetService.confirmReset(request.token, request.password)
    }
}
