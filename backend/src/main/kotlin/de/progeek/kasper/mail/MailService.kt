package de.progeek.kasper.mail

import de.progeek.kasper.config.KasperProperties
import org.slf4j.LoggerFactory
import org.springframework.context.MessageSource
import org.springframework.mail.MailException
import org.springframework.mail.javamail.JavaMailSender
import org.springframework.mail.javamail.MimeMessageHelper
import org.springframework.stereotype.Service
import org.thymeleaf.ITemplateEngine
import org.thymeleaf.context.Context
import java.util.Locale

enum class MailCategory {
    TRANSACTIONAL,

    NOTIFICATION,
}

class MailDeliveryException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

@Service
class MailService(
    private val mailSender: JavaMailSender,
    private val templateEngine: ITemplateEngine,
    private val messageSource: MessageSource,
    private val properties: KasperProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun send(
        to: String,
        locale: Locale,
        subjectKey: String,
        subjectArgs: List<Any>,
        template: String,
        model: Map<String, Any?>,
        category: MailCategory = MailCategory.TRANSACTIONAL,
    ) {
        require(TEMPLATE_NAME.matches(template)) { "Invalid mail template name: $template" }
        try {
            val subject = messageSource.getMessage(subjectKey, subjectArgs.toTypedArray(), locale)
            val variables = model + mapOf("baseUrl" to properties.baseUrl.trimEnd('/'), "fmt" to MailFormat(locale))
            val context = Context(locale, variables)
            val html = templateEngine.process("mail/$template", context)
            val message = mailSender.createMimeMessage()
            MimeMessageHelper(message, MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED, Charsets.UTF_8.name()).apply {
                setFrom(properties.mail.from)
                properties.mail.replyTo?.takeIf { it.isNotBlank() }?.let { setReplyTo(it) }
                setTo(to)
                setSubject(subject)
                setText(HtmlToText.convert(html), html)
            }
            if (category == MailCategory.NOTIFICATION) {
                message.setHeader("List-Unsubscribe", "<${properties.link(SETTINGS_PATH)}>")
                message.setHeader("Auto-Submitted", "auto-generated")
            }
            mailSender.send(message)
            log.debug("Sent mail using template '{}'", template)
        } catch (ex: Exception) {
            log.warn("Failed to send mail using template '{}': {}", template, ex.javaClass.simpleName)
            throw MailDeliveryException("Failed to send mail using template '$template'", ex.takeIf { it !is MailException })
        }
    }

    private companion object {
        val TEMPLATE_NAME = Regex("[a-z0-9][a-z0-9-]*")

        const val SETTINGS_PATH = "/app/settings"
    }
}
