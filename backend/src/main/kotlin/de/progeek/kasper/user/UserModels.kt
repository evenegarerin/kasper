package de.progeek.kasper.user

import java.time.Instant
import java.util.Locale

/** Emails are stored and compared trimmed and lowercased. */
fun normalizeEmail(raw: String): String = raw.trim().lowercase(Locale.ROOT)

/** A row of `user_email`. */
data class UserEmailRecord(
    val id: Long,
    val userId: Long,
    val email: String,
    val isPrimary: Boolean,
    val verifiedAt: Instant?,
) {
    val verified: Boolean get() = verifiedAt != null
}

/** API representation of a user. `email` is the primary email. */
data class UserResponse(
    val id: Long,
    val email: String,
    val emails: List<UserEmailResponse>,
    val createdAt: Instant,
    val mailLanguage: String,
)

data class UserEmailResponse(val email: String, val verified: Boolean)

enum class MailLanguage(val code: String, val locale: Locale) {
    EN("en", Locale.ENGLISH),
    DE("de", Locale.GERMAN),
    ;

    companion object {
        val DEFAULT = EN

        fun fromCode(code: String?): MailLanguage? = entries.firstOrNull { it.code == code }
    }
}

data class MailRecipient(val email: String, val language: MailLanguage)
