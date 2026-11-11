package de.progeek.kasper.account

import de.progeek.kasper.auth.LoginRateLimiter
import de.progeek.kasper.notification.NotificationSettingsService
import de.progeek.kasper.repo.RepoService
import de.progeek.kasper.token.ApiTokenService
import de.progeek.kasper.user.UserService
import de.progeek.kasper.web.ApiException
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class AccountService(
    private val userService: UserService,
    private val apiTokens: ApiTokenService,
    private val notificationSettings: NotificationSettingsService,
    private val repos: RepoService,
    private val passwordEncoder: PasswordEncoder,
    private val loginRateLimiter: LoginRateLimiter,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun deleteAccount(userId: Long, password: String, clientIp: String) {
        loginRateLimiter.checkPasswordConfirmation(userId, clientIp)
        val passwordHash = userService.findPasswordHash(userId)
            ?: throw AuthenticationCredentialsNotFoundException("Unknown user")
        if (!passwordEncoder.matches(password, passwordHash)) {
            loginRateLimiter.recordPasswordConfirmationFailure(userId, clientIp)
            throw ApiException(HttpStatus.FORBIDDEN, "invalid_password", "The password is incorrect")
        }
        loginRateLimiter.recordPasswordConfirmationSuccess(userId)
        userService.deleteUser(userId)
        log.info("Deleted account {}", userId)
    }

    @Transactional(readOnly = true)
    fun export(userId: Long): AccountExport {
        val user = userService.findUser(userId) ?: throw AuthenticationCredentialsNotFoundException("Unknown user")
        return AccountExport(
            exportedAt = clock.instant(),
            account = AccountInfo(user.id, user.createdAt, user.mailLanguage),
            emails = user.emails.map { EmailExport(it.email, it.verified, it.email == user.email) },
            apiTokens = apiTokens.list(userId),
            notificationSettings = notificationSettings.get(userId),
            repos = repos.export(userId),
            scans = repos.exportScans(userId),
        )
    }
}
