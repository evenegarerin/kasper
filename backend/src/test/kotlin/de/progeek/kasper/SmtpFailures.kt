package de.progeek.kasper

import jakarta.mail.Address
import jakarta.mail.AuthenticationFailedException
import jakarta.mail.MessagingException
import jakarta.mail.SendFailedException
import jakarta.mail.internet.InternetAddress
import org.springframework.mail.MailAuthenticationException
import org.springframework.mail.MailException
import org.springframework.mail.MailSendException
import java.net.ConnectException
import java.net.SocketTimeoutException

object SmtpFailures {

    private const val SMTP_PACKAGE = "org.eclipse.angus.mail.smtp"

    fun recipientRejected(address: String, code: Int): MailException {
        val recipient = InternetAddress(address)
        val rejected = angus(
            "SMTPAddressFailedException",
            arrayOf(InternetAddress::class.java, String::class.java, Int::class.javaPrimitiveType!!, String::class.java),
            recipient, "RCPT TO:<$address>", code, "$code ${enhanced(code)} <$address>: Recipient address rejected\n",
        )
        val invalid = if (code >= 500) arrayOf<Address>(recipient) else emptyArray()
        val unsent = if (code >= 500) emptyArray() else arrayOf<Address>(recipient)
        return failedMessage(SendFailedException("Invalid Addresses", rejected, emptyArray(), unsent, invalid))
    }

    fun messageRejected(code: Int): MailException =
        failedMessage(
            angus(
                "SMTPSendFailedException",
                arrayOf(
                    String::class.java, Int::class.javaPrimitiveType!!, String::class.java, Exception::class.java,
                    Array<Address>::class.java, Array<Address>::class.java, Array<Address>::class.java,
                ),
                "DATA", code, "$code ${enhanced(code)} Message rejected\n", null, emptyArray<Address>(), emptyArray<Address>(), emptyArray<Address>(),
            ),
        )

    fun senderRejected(code: Int): MailException {
        val sender = InternetAddress("kasper@test.invalid")
        val top = angus(
            "SMTPSendFailedException",
            arrayOf(
                String::class.java, Int::class.javaPrimitiveType!!, String::class.java, Exception::class.java,
                Array<Address>::class.java, Array<Address>::class.java, Array<Address>::class.java,
            ),
            "MAIL FROM:<kasper@test.invalid>", code, "$code ${enhanced(code)} Sender rejected\n", null, null, null, null,
        )
        top.setNextException(
            angus(
                "SMTPSenderFailedException",
                arrayOf(InternetAddress::class.java, String::class.java, Int::class.javaPrimitiveType!!, String::class.java),
                sender, "MAIL FROM:<kasper@test.invalid>", code, "$code ${enhanced(code)} Sender rejected\n",
            ),
        )
        return failedMessage(top)
    }

    fun connectionRefused(): MailException =
        MailSendException("Mail server connection failed", MessagingException("Couldn't connect to host", ConnectException("Connection refused")))

    fun readTimeout(): MailException =
        failedMessage(MessagingException("Exception reading response", SocketTimeoutException("Read timed out")))

    fun authenticationFailed(): MailException =
        MailAuthenticationException(AuthenticationFailedException("535 5.7.8 Authentication credentials invalid"))

    private fun failedMessage(cause: Exception): MailException = MailSendException(mapOf<Any, Exception>(Any() to cause))

    private fun enhanced(code: Int) = "${code / 100}.0.0"

    private fun angus(simpleName: String, parameterTypes: Array<Class<*>>, vararg args: Any?): MessagingException =
        Class.forName("$SMTP_PACKAGE.$simpleName").getConstructor(*parameterTypes).newInstance(*args) as MessagingException
}
