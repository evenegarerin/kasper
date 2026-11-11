package de.progeek.kasper

import jakarta.mail.Multipart
import jakarta.mail.Part

fun Part.htmlBody(): String = checkNotNull(findBody("text/html")) { "Mail has no text/html part" }

fun Part.textBody(): String = checkNotNull(findBody("text/plain")) { "Mail has no text/plain part" }

private fun Part.findBody(mimeType: String): String? {
    if (isMimeType(mimeType) && disposition == null) return content as String
    val multipart = content as? Multipart ?: return null
    return (0 until multipart.count).firstNotNullOfOrNull { index -> multipart.getBodyPart(index).findBody(mimeType) }
}
