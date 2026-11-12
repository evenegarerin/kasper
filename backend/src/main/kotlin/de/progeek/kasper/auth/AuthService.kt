package de.progeek.kasper.auth

import de.progeek.kasper.user.EmailVerificationService
import de.progeek.kasper.user.MailRateLimiter
import de.progeek.kasper.user.UserService
import de.progeek.kasper.user.normalizeEmail
import de.progeek.kasper.web.ApiException
import org.springframework.http.HttpStatus
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service

data class AuthenticatedUser(val userId: Long, val credentialVersion: Int)

@Service
class AuthService(
    private val userService: UserService,
    private val emailVerification: EmailVerificationService,
    private val passwordEncoder: PasswordEncoder,
    private val rateLimiter: LoginRateLimiter,
    private val mailRateLimiter: MailRateLimiter,
) {

    private val dummyHash: String by lazy { checkNotNull(passwordEncoder.encode("kasper-dummy-password-for-timing")) }

    fun register(email: String, password: String, clientIp: String) {
        mailRateLimiter.acquireForClient(clientIp)
        val passwordHash = checkNotNull(passwordEncoder.encode(password))
        val normalized = normalizeEmail(email)
        if (!mailRateLimiter.tryAcquireForAddress(normalized)) return
        val emailIdToVerify = userService.registerUnverified(normalized, passwordHash) ?: return
        emailVerification.requestVerification(emailIdToVerify)
    }

    fun verifyEmail(token: String) = emailVerification.verify(token)

    fun authenticate(email: String, password: String, clientIp: String): AuthenticatedUser {
        val normalized = normalizeEmail(email)
        rateLimiter.checkLogin(normalized, clientIp)

        val record = userService.findEmail(normalized)?.takeIf { it.isPrimary || it.verified }
        val credentials = record?.let { userService.findCredentials(it.userId) }
        val matches = passwordEncoder.matches(password, credentials?.passwordHash ?: dummyHash)
        if (record == null || credentials == null || !matches) {
            rateLimiter.recordLoginFailure(normalized, clientIp)
            throw ApiException(HttpStatus.UNAUTHORIZED, "invalid_credentials", "Invalid email or password")
        }

        rateLimiter.recordLoginSuccess(normalized, clientIp)
        if (!userService.isPrimaryEmailVerified(record.userId)) {
            throw ApiException(HttpStatus.FORBIDDEN, "email_not_verified", "Please verify your email address first")
        }
        return AuthenticatedUser(record.userId, credentials.credentialVersion)
    }
}
