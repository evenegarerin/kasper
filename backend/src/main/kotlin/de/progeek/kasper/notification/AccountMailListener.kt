package de.progeek.kasper.notification

import de.progeek.kasper.auth.PasswordResetRequested
import de.progeek.kasper.user.EmailVerificationRequested
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

@Component
class AccountMailListener(private val outbox: NotificationOutbox) {

    @EventListener
    fun onEmailVerificationRequested(event: EmailVerificationRequested) {
        outbox.enqueueAccountMail(event.userId, NotificationKind.EMAIL_VERIFICATION, event.userEmailId)
    }

    @EventListener
    fun onPasswordResetRequested(event: PasswordResetRequested) {
        outbox.enqueueAccountMail(event.userId, NotificationKind.PASSWORD_RESET, event.userEmailId)
    }
}
