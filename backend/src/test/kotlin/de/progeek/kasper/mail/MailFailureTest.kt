package de.progeek.kasper.mail

import de.progeek.kasper.SmtpFailures
import jakarta.mail.internet.AddressException
import org.junit.jupiter.api.Test
import org.springframework.mail.MailException
import org.springframework.mail.javamail.JavaMailSenderImpl
import org.springframework.mail.javamail.MimeMessageHelper
import java.net.ServerSocket
import java.util.Properties
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MailFailureTest {

    @Test
    fun `an unreachable mail server is a server-side failure`() {
        val closedPort = ServerSocket(0).use { it.localPort }
        val sender = JavaMailSenderImpl().apply {
            host = "127.0.0.1"
            port = closedPort
            javaMailProperties = Properties().apply { setProperty("mail.smtp.connectiontimeout", "2000") }
        }
        val message = sender.createMimeMessage()
        MimeMessageHelper(message).apply {
            setFrom("kasper@example.com")
            setTo("someone@example.com")
            setSubject("test")
            setText("test")
        }

        val failure = assertFailsWith<MailException> { sender.send(message) }

        assertEquals(MailFailure.SERVER_UNAVAILABLE, MailFailure.classify(failure))
    }

    @Test
    fun `timeouts, failed authentication, a rejected sender and service-unavailable replies are server-side failures`() {
        listOf(
            SmtpFailures.connectionRefused(),
            SmtpFailures.readTimeout(),
            SmtpFailures.authenticationFailed(),
            SmtpFailures.senderRejected(553),
            SmtpFailures.messageRejected(421),
            SmtpFailures.messageRejected(530),
        ).forEach { assertEquals(MailFailure.SERVER_UNAVAILABLE, MailFailure.classify(it), it.toString()) }
    }

    @Test
    fun `5xx replies about the recipient or the message and malformed addresses are permanent`() {
        listOf(
            SmtpFailures.recipientRejected("gone@example.com", 550),
            SmtpFailures.recipientRejected("gone@example.com", 553),
            SmtpFailures.messageRejected(552),
            SmtpFailures.messageRejected(554),
            AddressException("Missing final '>'", "unterminated <x@example.com"),
        ).forEach { assertEquals(MailFailure.PERMANENT, MailFailure.classify(it), it.toString()) }
    }

    @Test
    fun `4xx replies and unknown errors are transient`() {
        listOf(
            SmtpFailures.recipientRejected("busy@example.com", 450),
            SmtpFailures.recipientRejected("full@example.com", 452),
            SmtpFailures.messageRejected(451),
            IllegalStateException("template broke"),
        ).forEach { assertEquals(MailFailure.TRANSIENT, MailFailure.classify(it), it.toString()) }
    }
}
