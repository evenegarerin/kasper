package de.progeek.kasper.auth

import de.progeek.kasper.user.EmailVerificationService
import de.progeek.kasper.user.UserService
import de.progeek.kasper.user.normalizeEmail
import de.progeek.kasper.web.ApiException
import org.springframework.http.HttpStatus
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service

@Service
class AuthService(
    private val userService: UserService,
    private val emailVerification: EmailVerificationService,
    private val passwordEncoder: PasswordEncoder,
    private val rateLimiter: LoginRateLimiter,
) {

    private val dummyHash: String by lazy { checkNotNull(passwordEncoder.encode("kasper-dummy-password-for-timing")) }

    fun register(email: String, password: String) {
        val passwordHash = checkNotNull(passwordEncoder.encode(password))
        val normalized = normalizeEmail(email)
        val emailIdToVerify = userService.registerOrRefreshUnverified(normalized, passwordHash) ?: return
        emailVerification.sendVerification(emailIdToVerify, normalized)
    }

    fun verifyEmail(token: String) = emailVerification.verify(token)

    fun authenticate(email: String, password: String, clientIp: String): Long {
        val normalized = normalizeEmail(email)
        val limiterKey = "$normalized|$clientIp"
        if (rateLimiter.isBlocked(limiterKey)) {
            throw ApiException(HttpStatus.TOO_MANY_REQUESTS, "too_many_requests", "Too many failed login attempts, try again later")
        }

        val record = userService.findEmail(normalized)?.takeIf { it.isPrimary || it.verified }
        val passwordHash = record?.let { userService.findPasswordHash(it.userId) }
        val matches = passwordEncoder.matches(password, passwordHash ?: dummyHash)
        if (record == null || passwordHash == null || !matches) {
            rateLimiter.recordFailure(limiterKey)
            throw ApiException(HttpStatus.UNAUTHORIZED, "invalid_credentials", "Invalid email or password")
        }

        rateLimiter.reset(limiterKey)
        if (!userService.isPrimaryEmailVerified(record.userId)) {
            throw ApiException(HttpStatus.FORBIDDEN, "email_not_verified", "Please verify your email address first")
        }
        return record.userId
    }
}
