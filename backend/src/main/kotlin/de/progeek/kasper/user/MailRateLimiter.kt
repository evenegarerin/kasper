package de.progeek.kasper.user

import de.progeek.kasper.common.RateLimiter
import de.progeek.kasper.config.KasperProperties
import de.progeek.kasper.web.RateLimitedException
import org.springframework.stereotype.Component

@Component
class MailRateLimiter(
    private val limiter: RateLimiter,
    properties: KasperProperties,
) {

    private val limits = properties.rateLimit

    fun acquireForClient(clientIp: String) = acquire("mail:client:$clientIp", limits.mailPerClient)

    fun acquireForUser(userId: Long) = acquire("mail:user:$userId", limits.mailPerClient)

    fun tryAcquireForAddress(email: String): Boolean {
        val limit = limits.mailPerAddress
        return limiter.tryAcquire("mail:address:${normalizeEmail(email)}", limit.max, limit.window) == null
    }

    private fun acquire(key: String, limit: KasperProperties.Limit) {
        val retryAfter = limiter.tryAcquire(key, limit.max, limit.window) ?: return
        throw RateLimitedException(retryAfter, "Too many requests that send mail, try again later")
    }
}
