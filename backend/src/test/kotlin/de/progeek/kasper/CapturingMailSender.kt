package de.progeek.kasper

import jakarta.mail.internet.MimeMessage
import org.springframework.mail.MailException
import org.springframework.mail.javamail.JavaMailSenderImpl
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class CapturingMailSender : JavaMailSenderImpl() {

    private val sent = CopyOnWriteArrayList<MimeMessage>()
    private val failures = ConcurrentHashMap<String, () -> MailException>()
    private val attempts = ConcurrentHashMap<String, AtomicInteger>()

    override fun doSend(mimeMessages: Array<out MimeMessage>, originalMessages: Array<out Any>?) {
        mimeMessages.forEach { message ->
            val recipients = message.allRecipients.orEmpty().map { it.toString().lowercase() }
            recipients.forEach { attempts.computeIfAbsent(it) { AtomicInteger() }.incrementAndGet() }
            recipients.firstNotNullOfOrNull { failures[it] }?.let { throw it() }
        }
        mimeMessages.forEach { it.saveChanges() }
        sent.addAll(mimeMessages)
    }

    fun failFor(address: String, failure: () -> MailException) {
        failures[address.lowercase()] = failure
    }

    fun stopFailingFor(address: String) {
        failures.remove(address.lowercase())
    }

    fun attemptsTo(address: String): Int = attempts[address.lowercase()]?.get() ?: 0

    fun messagesTo(address: String): List<MimeMessage> =
        sent.filter { message -> message.allRecipients.orEmpty().any { it.toString().equals(address, ignoreCase = true) } }

    fun lastMessageTo(address: String): MimeMessage =
        checkNotNull(messagesTo(address).lastOrNull()) { "No mail sent to $address" }

    fun lastTokenSentTo(address: String): String {
        val html = lastMessageTo(address).htmlBody()
        return checkNotNull(TOKEN.find(html)?.groupValues?.get(1)) { "No token link in mail" }
    }

    private companion object {
        val TOKEN = Regex("token=([A-Za-z0-9_%-]+)")
    }
}
