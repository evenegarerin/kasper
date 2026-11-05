package de.progeek.kasper.mail

import de.progeek.kasper.config.KasperProperties
import org.slf4j.LoggerFactory
import org.springframework.mail.MailException
import org.springframework.mail.javamail.JavaMailSender
import org.springframework.mail.javamail.MimeMessageHelper
import org.springframework.stereotype.Service
import org.thymeleaf.ITemplateEngine
import org.thymeleaf.context.Context
import java.util.Locale

/** Raised when a mail could not be rendered or delivered. The message never contains the recipient. */
class MailDeliveryException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/**
 * Renders `classpath:templates/mail/<template>.html` with Thymeleaf and sends it as HTML mail.
 *
 * Sends synchronously. On failure it logs (without recipient or secrets) and throws
 * [MailDeliveryException], so callers that need delivery guarantees (e.g. a notification outbox) can retry.
 * The model always contains `baseUrl` (the frontend URL).
 */
@Service
class MailService(
    private val mailSender: JavaMailSender,
    private val templateEngine: ITemplateEngine,
    private val properties: KasperProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun send(to: String, subject: String, template: String, model: Map<String, Any?>) {
        require(TEMPLATE_NAME.matches(template)) { "Invalid mail template name: $template" }
        try {
            val context = Context(Locale.ENGLISH, model + ("baseUrl" to properties.baseUrl.trimEnd('/')))
            val html = templateEngine.process("mail/$template", context)
            val message = mailSender.createMimeMessage()
            MimeMessageHelper(message, false, Charsets.UTF_8.name()).apply {
                setFrom(properties.mail.from)
                setTo(to)
                setSubject(subject)
                setText(html, true)
            }
            mailSender.send(message)
            log.debug("Sent mail using template '{}'", template)
        } catch (ex: Exception) {
            // Deliberately no recipient address and no exception message (it may echo addresses or server replies).
            log.warn("Failed to send mail using template '{}': {}", template, ex.javaClass.simpleName)
            throw MailDeliveryException("Failed to send mail using template '$template'", ex.takeIf { it !is MailException })
        }
    }

    private companion object {
        val TEMPLATE_NAME = Regex("[a-z0-9][a-z0-9-]*")
    }
}
