package de.progeek.kasper.ingest

object KasperBomProfile {

    const val SPEC_VERSION = "1.6"
    const val ROOT_REF = "kasper:repository"
    const val BRANCH_PROPERTY = "kasper:git:branch"
    const val COMMIT_PROPERTY = "kasper:git:commit"
    const val HOOK_TOOL_NAME = "kasper-hook"
    const val HOOK_SCANNER_PREFIX = "hook-"
    const val EXPORT_COMPONENT_REF_PREFIX = "kasper:component:"
    private const val FALLBACK_REPOSITORY_NAME = "repository"

    fun repositoryName(remoteUrl: String?): String {
        val trimmed = remoteUrl?.trim()?.trimEnd('/')?.removeSuffix(".git").orEmpty()
        val lastSegment = if ('/' in trimmed) trimmed.substringAfterLast('/') else trimmed.substringAfterLast(':')
        return lastSegment.ifEmpty { FALLBACK_REPOSITORY_NAME }
    }
}
