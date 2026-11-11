package de.progeek.kasper.notification

import de.progeek.kasper.user.UserService
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class UnsubscribeService(
    private val userService: UserService,
    private val settings: NotificationSettingsService,
    private val outbox: NotificationOutbox,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional
    fun unsubscribe(token: String?): Boolean {
        val userId = token?.let { userService.findUserIdByUnsubscribeToken(it) } ?: return false
        settings.turnOffAll(userId)
        val discarded = outbox.discardPending(userId)
        log.info("User {} unsubscribed from notification mails; discarded {} pending notifications", userId, discarded)
        return true
    }
}
