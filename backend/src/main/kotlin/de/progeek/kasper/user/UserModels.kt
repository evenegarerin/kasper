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
)

data class UserEmailResponse(val email: String, val verified: Boolean)
