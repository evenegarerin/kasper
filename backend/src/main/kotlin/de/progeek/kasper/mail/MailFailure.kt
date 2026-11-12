package de.progeek.kasper.mail

import jakarta.mail.AuthenticationFailedException
import jakarta.mail.MessagingException
import jakarta.mail.SendFailedException
import jakarta.mail.internet.AddressException
import org.springframework.mail.MailAuthenticationException
import org.springframework.mail.MailSendException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

enum class MailFailure {
    PERMANENT,
    TRANSIENT,
    SERVER_UNAVAILABLE,
    ;

    companion object {
        private val SMTP_REPLY_CODE = Regex("""^\s*([2-5]\d\d)(?:[ -]|$)""")
        private val SERVER_SIDE_REPLY_CODES = setOf(421, 530, 534, 535, 538)
        private const val SENDER_REJECTED_EXCEPTION = "SMTPSenderFailedException"

        fun classify(error: Throwable): MailFailure {
            val causes = causesOf(error)
            val replyCodes = causes.mapNotNull(::smtpReplyCode)
            return when {
                causes.any(::isServerSide) || replyCodes.any { it in SERVER_SIDE_REPLY_CODES } -> SERVER_UNAVAILABLE
                causes.any { it is AddressException } || replyCodes.any { it in 500..599 } -> PERMANENT
                causes.any { it is SendFailedException && !it.invalidAddresses.isNullOrEmpty() && replyCodes.isEmpty() } -> PERMANENT
                else -> TRANSIENT
            }
        }

        private fun isServerSide(error: Throwable): Boolean =
            error is MailAuthenticationException ||
                error is AuthenticationFailedException ||
                error is SocketException ||
                error is SocketTimeoutException ||
                error is UnknownHostException ||
                error is SSLException ||
                error.javaClass.simpleName == SENDER_REJECTED_EXCEPTION

        private fun smtpReplyCode(error: Throwable): Int? =
            (error as? SendFailedException)?.message?.let { SMTP_REPLY_CODE.find(it) }?.groupValues?.get(1)?.toInt()

        private fun causesOf(error: Throwable): List<Throwable> {
            val seen = LinkedHashSet<Throwable>()
            val pending = ArrayDeque(listOf(error))
            while (pending.isNotEmpty()) {
                val current = pending.removeFirst()
                if (!seen.add(current)) continue
                current.cause?.let(pending::add)
                if (current is MessagingException) current.nextException?.let(pending::add)
                if (current is MailSendException) pending.addAll(current.messageExceptions)
                pending.addAll(current.suppressed)
            }
            return seen.toList()
        }
    }
}
