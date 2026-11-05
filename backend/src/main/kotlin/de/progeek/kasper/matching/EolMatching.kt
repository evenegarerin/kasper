package de.progeek.kasper.matching

/** Maps Kasper technologies to endoflife.date products. Unknown technologies map to null (not checked). */
object EolProducts {

    /**
     * Runtimes. Java maps to `eclipse-temurin`: endoflife.date has no vendor-neutral "java" product, and
     * Temurin (Adoptium) is the most widely used OpenJDK distribution, with one cycle per feature release
     * (`8`, `11`, `17`, `21`, `25`, ...) matching the major version a runtime scan reports.
     */
    private val RUNTIMES = mapOf(
        "nodejs" to "nodejs",
        "python" to "python",
        "go" to "go",
        "java" to "eclipse-temurin",
    )

    /** Container images, keyed by the last path segment of the image name. */
    private val IMAGES = mapOf(
        "node" to "nodejs",
        "python" to "python",
        "golang" to "go",
        "eclipse-temurin" to "eclipse-temurin",
        "openjdk" to "eclipse-temurin",
        "postgres" to "postgresql",
        "mysql" to "mysql",
        "mariadb" to "mariadb",
        "redis" to "redis",
        "nginx" to "nginx",
        "alpine" to "alpine",
        "debian" to "debian",
        "ubuntu" to "ubuntu",
    )

    fun productFor(kind: String, name: String): String? = when (kind) {
        "runtime" -> RUNTIMES[name.lowercase()]
        "container-image" -> IMAGES[name.substringAfterLast('/').lowercase()]
        else -> null
    }
}

/** Picks the endoflife.date release cycle for a version or image tag. */
object EolCycles {

    private val LEADING_NUMBER = Regex("^v?(\\d+(?:\\.\\d+)*)")
    private val LEADING_WORD = Regex("^[a-z]+")

    /**
     * - numeric versions/tags use their leading numeric part (`18-alpine` -> `18`, `3.12.1` -> `3.12.1`) and pick
     *   the longest cycle that equals it or is a dotted prefix of it (`3.12` wins over `3`);
     * - word tags (`bookworm`, `jammy-20240101`) match a cycle by codename (case-insensitive, first word);
     * - empty versions and `latest` (or anything else) yield null.
     */
    fun select(version: String, cycles: List<EolCycle>): EolCycle? {
        val value = version.trim().lowercase()
        if (value.isEmpty() || value == "latest") return null
        val numeric = LEADING_NUMBER.find(value)?.groupValues?.get(1)
        if (numeric != null) {
            return cycles
                .filter { numeric == it.cycle || numeric.startsWith(it.cycle + ".") }
                .maxByOrNull { it.cycle.length }
        }
        val word = LEADING_WORD.find(value)?.value ?: return null
        return cycles.firstOrNull { cycle ->
            val codename = cycle.codename?.lowercase() ?: return@firstOrNull false
            codename == word || codename.substringBefore(' ') == word
        }
    }
}
