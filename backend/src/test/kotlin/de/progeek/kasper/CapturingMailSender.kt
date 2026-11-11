package de.progeek.kasper

import jakarta.mail.internet.MimeMessage
import org.springframework.mail.javamail.JavaMailSenderImpl
import java.util.concurrent.CopyOnWriteArrayList

/** JavaMailSender that keeps sent messages in memory instead of talking to SMTP. */
class CapturingMailSender : JavaMailSenderImpl() {

    private val sent = CopyOnWriteArrayList<MimeMessage>()

    override fun doSend(mimeMessages: Array<out MimeMessage>, originalMessages: Array<out Any>?) {
        mimeMessages.forEach { it.saveChanges() }
        sent.addAll(mimeMessages)
    }

    fun messagesTo(address: String): List<MimeMessage> =
        sent.filter { message -> message.allRecipients.orEmpty().any { it.toString().equals(address, ignoreCase = true) } }

    fun lastMessageTo(address: String): MimeMessage =
        checkNotNull(messagesTo(address).lastOrNull()) { "No mail sent to $address" }

    /** Extracts the `token` query parameter from the first link in the last mail to [address]. */
    fun lastTokenSentTo(address: String): String {
        val html = lastMessageTo(address).htmlBody()
        return checkNotNull(TOKEN.find(html)?.groupValues?.get(1)) { "No token link in mail" }
    }

    private companion object {
        val TOKEN = Regex("token=([A-Za-z0-9_%-]+)")
    }
}
