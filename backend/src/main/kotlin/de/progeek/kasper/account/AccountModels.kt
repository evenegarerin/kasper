package de.progeek.kasper.account

import de.progeek.kasper.notification.NotificationSettings
import de.progeek.kasper.repo.RepoExport
import de.progeek.kasper.repo.ScanExport
import de.progeek.kasper.token.ApiTokenSummary
import jakarta.validation.constraints.NotBlank
import java.time.Instant

data class DeleteAccountRequest(@field:NotBlank val password: String?)

data class AccountExport(
    val exportedAt: Instant,
    val account: AccountInfo,
    val emails: List<EmailExport>,
    val apiTokens: List<ApiTokenSummary>,
    val notificationSettings: NotificationSettings,
    val repos: List<RepoExport>,
    val scans: List<ScanExport>,
)

data class AccountInfo(val id: Long, val createdAt: Instant, val mailLanguage: String)

data class EmailExport(val email: String, val verified: Boolean, val primary: Boolean)
