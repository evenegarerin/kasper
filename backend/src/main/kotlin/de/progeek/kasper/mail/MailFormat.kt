package de.progeek.kasper.mail

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle
import java.util.Locale

class MailFormat(private val locale: Locale) {

    private val dateFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)

    fun date(isoDate: String?): String? {
        if (isoDate == null) return null
        return try {
            LocalDate.parse(isoDate).format(dateFormatter)
        } catch (_: DateTimeParseException) {
            isoDate
        }
    }
}
