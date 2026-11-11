package de.progeek.kasper.auth

import de.progeek.kasper.common.RateLimiter
import de.progeek.kasper.config.KasperProperties
import de.progeek.kasper.web.RateLimitedException
import org.springframework.stereotype.Component

@Component
class LoginRateLimiter(
    private val limiter: RateLimiter,
    properties: KasperProperties,
) {

    private val limits = properties.rateLimit

    fun checkLogin(email: String, clientIp: String) =
        check(loginRules(email, clientIp), "Too many failed login attempts, try again later")

    fun recordLoginFailure(email: String, clientIp: String) = record(loginRules(email, clientIp))

    fun recordLoginSuccess(email: String, clientIp: String) {
        limiter.reset(accountAndClientKey(email, clientIp))
    }

    fun checkPasswordConfirmation(userId: Long, clientIp: String) =
        check(passwordConfirmationRules(userId, clientIp), "Too many failed password attempts, try again later")

    fun recordPasswordConfirmationFailure(userId: Long, clientIp: String) =
        record(passwordConfirmationRules(userId, clientIp))

    fun recordPasswordConfirmationSuccess(userId: Long) {
        limiter.reset(passwordConfirmationKey(userId))
    }

    private fun loginRules(email: String, clientIp: String) = listOf(
        accountAndClientKey(email, clientIp) to limits.loginPerAccountAndClient,
        "login:account:$email" to limits.loginPerAccount,
        passwordClientKey(clientIp) to limits.passwordPerClient,
    )

    private fun passwordConfirmationRules(userId: Long, clientIp: String) = listOf(
        passwordConfirmationKey(userId) to limits.passwordConfirmPerUser,
        passwordClientKey(clientIp) to limits.passwordPerClient,
    )

    private fun accountAndClientKey(email: String, clientIp: String) = "login:account-client:$email|$clientIp"

    private fun passwordConfirmationKey(userId: Long) = "password-confirm:user:$userId"

    private fun passwordClientKey(clientIp: String) = "password:client:$clientIp"

    private fun check(rules: List<Pair<String, KasperProperties.Limit>>, message: String) {
        val retryAfter = rules.mapNotNull { (key, limit) -> limiter.retryAfter(key, limit.max, limit.window) }.maxOrNull()
        if (retryAfter != null) throw RateLimitedException(retryAfter, message)
    }

    private fun record(rules: List<Pair<String, KasperProperties.Limit>>) {
        rules.forEach { (key, limit) -> limiter.record(key, limit.window) }
    }
}
