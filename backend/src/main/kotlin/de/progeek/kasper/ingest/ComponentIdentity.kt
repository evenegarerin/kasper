package de.progeek.kasper.ingest

data class ComponentName(val group: String?, val name: String)

object ComponentIdentity {

    const val MAVEN = "Maven"
    const val RUNTIME_ECOSYSTEM = "runtime"
    const val DOCKER_ECOSYSTEM = "docker"

    const val MAX_FULL_NAME_LENGTH = 400
    const val MAX_VERSION_LENGTH = 128
    const val MAX_TYPE_LENGTH = 32
    const val MAX_ECOSYSTEM_LENGTH = 32

    private const val MAVEN_SEPARATOR = ':'
    private const val PATH_SEPARATOR = '/'
    private val PATH_GROUPED_ECOSYSTEMS = setOf("npm", "Go", "Packagist", "SwiftURL", "GitHub Actions")

    fun fullName(ecosystem: String, group: String?, name: String): String = when {
        group == null -> name
        ecosystem == MAVEN -> "$group$MAVEN_SEPARATOR$name"
        else -> "$group$PATH_SEPARATOR$name"
    }

    fun split(ecosystem: String, fullName: String): ComponentName {
        val separatorIndex = when (ecosystem) {
            MAVEN -> fullName.indexOf(MAVEN_SEPARATOR)
            in PATH_GROUPED_ECOSYSTEMS -> fullName.lastIndexOf(PATH_SEPARATOR)
            else -> -1
        }
        if (separatorIndex < 0) return ComponentName(null, fullName)
        return ComponentName(fullName.substring(0, separatorIndex), fullName.substring(separatorIndex + 1))
    }

    fun limitViolation(type: String, ecosystem: String, fullName: String, version: String): String? = when {
        type.codePointCount(0, type.length) > MAX_TYPE_LENGTH -> "component type exceeds $MAX_TYPE_LENGTH characters"
        ecosystem.codePointCount(0, ecosystem.length) > MAX_ECOSYSTEM_LENGTH -> "component ecosystem exceeds $MAX_ECOSYSTEM_LENGTH characters"
        fullName.codePointCount(0, fullName.length) > MAX_FULL_NAME_LENGTH -> "component name exceeds $MAX_FULL_NAME_LENGTH characters"
        version.codePointCount(0, version.length) > MAX_VERSION_LENGTH -> "component version exceeds $MAX_VERSION_LENGTH characters"
        else -> null
    }
}

object ComponentTypes {
    const val LIBRARY = "library"
    const val CONTAINER = "container"
    const val PLATFORM = "platform"
}
