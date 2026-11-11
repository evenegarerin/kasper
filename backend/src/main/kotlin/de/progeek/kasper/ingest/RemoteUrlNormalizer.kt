package de.progeek.kasper.ingest

object RemoteUrlNormalizer {

    private val SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]*://")
    private val SCP_LIKE = Regex("^(?:[^@/]+@)?([^/:@]+):(.*)$")
    private val SSH_SCHEMES = setOf("ssh", "git+ssh", "ssh+git")

    fun normalize(url: String): String {
        val trimmed = url.trim()
        val (host, rawPath) = splitHostAndPath(trimmed)
        val path = rawPath
            .substringBefore('#')
            .substringBefore('?')
            .trim('/')
            .removeSuffix(".git")
            .trimEnd('/')
        val lowerHost = host.lowercase()
        return when {
            lowerHost.isEmpty() -> path
            path.isEmpty() -> lowerHost
            else -> "$lowerHost/$path"
        }
    }

    fun displayName(normalizedRemoteUrl: String): String =
        normalizedRemoteUrl.substringAfter('/', normalizedRemoteUrl).ifEmpty { normalizedRemoteUrl }

    fun redactCredentials(url: String): String {
        val trimmed = url.trim()
        val scheme = SCHEME.find(trimmed) ?: return trimmed
        val rest = trimmed.substring(scheme.range.last + 1)
        val authorityEnd = authorityEnd(rest)
        val authority = rest.substring(0, authorityEnd)
        val at = authority.lastIndexOf('@')
        if (at < 0) return trimmed
        val userInfo = authority.substring(0, at)
        val schemeName = scheme.value.removeSuffix("://").lowercase()
        val keptUser = if (schemeName in SSH_SCHEMES && ':' !in userInfo) "$userInfo@" else ""
        return scheme.value + keptUser + authority.substring(at + 1) + rest.substring(authorityEnd)
    }

    private fun splitHostAndPath(url: String): Pair<String, String> {
        val scheme = SCHEME.find(url)
        if (scheme != null) {
            val rest = url.substring(scheme.range.last + 1)
            val authorityEnd = authorityEnd(rest)
            val hostAndPort = rest.substring(0, authorityEnd).substringAfterLast('@')
            return stripPort(hostAndPort) to rest.substring(authorityEnd)
        }
        val scp = SCP_LIKE.matchEntire(url)
        if (scp != null) return scp.groupValues[1] to scp.groupValues[2]
        return "" to url
    }

    private fun authorityEnd(afterScheme: String): Int =
        afterScheme.indexOfFirst { it == '/' || it == '?' || it == '#' }.let { if (it < 0) afterScheme.length else it }

    private fun stripPort(hostAndPort: String): String =
        if (hostAndPort.startsWith("[")) {
            hostAndPort.substringBefore(']') + "]"
        } else {
            hostAndPort.substringBefore(':')
        }
}
