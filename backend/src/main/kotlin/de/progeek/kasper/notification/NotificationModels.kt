package de.progeek.kasper.notification

/** How a user wants to be notified about a repository. */
enum class NotificationMode {
    EVERY_SCAN,
    FINDINGS_ONLY,
    DAILY_DIGEST,
    OFF,
    ;

    companion object {
        val DEFAULT = FINDINGS_ONLY
    }
}

/** Values of `notification.kind`. */
object NotificationKind {
    const val SCAN_REPORT = "scan_report"
    const val ALERT = "alert"
    const val DIGEST_ITEM = "digest_item"
    const val HOOK_UPDATE = "hook_update"
}

// ---------------------------------------------------------------------------
// Outbox payloads (stored as jsonb). They contain everything the mail templates need,
// so sending never has to re-read the technology graph.
// ---------------------------------------------------------------------------

data class TechnologyRef(
    val id: Long,
    val kind: String,
    val ecosystem: String,
    val name: String,
    val version: String,
)

data class AdvisoryRef(
    val id: String,
    val severity: String?,
    val summary: String,
    val url: String?,
)

data class EolRef(
    val product: String,
    val cycle: String,
    /** ISO date (`YYYY-MM-DD`) or null when the product is EOL without a known date. */
    val eolDate: String?,
)

/** One technology of a branch with its known problems. */
data class Finding(
    val technology: TechnologyRef,
    val advisories: List<AdvisoryRef>,
    val eol: EolRef?,
)

/** Payload of `scan_report` rows and of digest items created from a scan. */
data class ScanReportPayload(
    val scanId: Long,
    val repositoryId: Long,
    val repoName: String,
    val branchId: Long,
    val branchName: String,
    val commit: String?,
    val technologyCount: Int,
    val findings: List<Finding>,
)

/** A newly detected vulnerability or end-of-life transition affecting one branch. */
data class AlertItem(
    /** `vulnerability` or `eol`. */
    val type: String,
    val repositoryId: Long,
    val repoName: String,
    val branchId: Long,
    val branchName: String,
    val technology: TechnologyRef,
    val advisory: AdvisoryRef? = null,
    val eol: EolRef? = null,
) {
    companion object {
        const val VULNERABILITY = "vulnerability"
        const val EOL = "eol"
    }
}

/** Payload of `alert` rows: all alert items for one user from one detection run. */
data class AlertPayload(val items: List<AlertItem>)

/** Payload of `digest_item` rows: either a scan report or alert items. */
data class DigestItemPayload(
    val scanReport: ScanReportPayload? = null,
    val alerts: List<AlertItem> = emptyList(),
)

/** Payload of `hook_update` rows. */
data class HookUpdatePayload(val version: Int)

/** A newly linked (technology, advisory) pair. */
data class NewAdvisoryMatch(val technologyId: Long, val advisoryId: String)

/** Repository display name: the normalized remote URL without scheme, credentials and host. */
internal fun repoDisplayName(normalizedRemoteUrl: String): String {
    val withoutScheme = normalizedRemoteUrl.substringAfter("://")
    val withoutUser = withoutScheme.substringAfter('@')
    val path = withoutUser.substringAfter('/', missingDelimiterValue = "")
        .ifEmpty { withoutUser.substringAfter(':', missingDelimiterValue = "") }
    return path.removeSuffix(".git").trim('/').ifEmpty { normalizedRemoteUrl }
}
