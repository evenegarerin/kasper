package de.progeek.kasper.notification

enum class NotificationMode {
    ON,
    OFF,
    ;

    companion object {
        val DEFAULT = ON
    }
}

object NotificationKind {
    const val ALERT = "alert"
    const val HOOK_UPDATE = "hook_update"
}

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
    val eolDate: String?,
)

data class AlertItem(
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

data class AlertPayload(val items: List<AlertItem>)

data class HookUpdatePayload(val version: Int)

data class NewAdvisoryMatch(val technologyId: Long, val advisoryId: String)

internal fun repoDisplayName(normalizedRemoteUrl: String): String {
    val withoutScheme = normalizedRemoteUrl.substringAfter("://")
    val withoutUser = withoutScheme.substringAfter('@')
    val path = withoutUser.substringAfter('/', missingDelimiterValue = "")
        .ifEmpty { withoutUser.substringAfter(':', missingDelimiterValue = "") }
    return path.removeSuffix(".git").trim('/').ifEmpty { normalizedRemoteUrl }
}
