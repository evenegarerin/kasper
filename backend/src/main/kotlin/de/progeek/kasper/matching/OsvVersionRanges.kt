package de.progeek.kasper.matching

import org.slf4j.LoggerFactory
import tools.jackson.databind.JsonNode
import java.math.BigInteger

class RangeVersion private constructor(
    private val release: List<BigInteger>,
    private val preRelease: List<String>,
) : Comparable<RangeVersion> {

    override fun compareTo(other: RangeVersion): Int {
        val length = maxOf(release.size, other.release.size)
        for (index in 0 until length) {
            val compared = release.getOrElse(index) { BigInteger.ZERO }.compareTo(other.release.getOrElse(index) { BigInteger.ZERO })
            if (compared != 0) return compared
        }
        return comparePreRelease(preRelease, other.preRelease)
    }

    override fun equals(other: Any?): Boolean = other is RangeVersion && compareTo(other) == 0

    override fun hashCode(): Int = release.dropLastWhile { it == BigInteger.ZERO }.hashCode() * 31 + preRelease.hashCode()

    override fun toString(): String =
        release.joinToString(".") + if (preRelease.isEmpty()) "" else "-" + preRelease.joinToString(".")

    companion object {
        private val PATTERN = Regex("^[vV]?(\\d+(?:\\.\\d+)*)(?:-([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?(?:\\+[0-9A-Za-z.-]*)?$")
        private val NUMERIC = Regex("^\\d+$")

        fun parse(value: String): RangeVersion? {
            val match = PATTERN.matchEntire(value.trim()) ?: return null
            val release = match.groupValues[1].split('.').map(::BigInteger)
            val preRelease = match.groupValues[2].takeIf { it.isNotEmpty() }?.split('.').orEmpty()
            return RangeVersion(release, preRelease)
        }

        private fun comparePreRelease(left: List<String>, right: List<String>): Int {
            if (left.isEmpty() || right.isEmpty()) return right.size.coerceAtMost(1) - left.size.coerceAtMost(1)
            for (index in 0 until minOf(left.size, right.size)) {
                val compared = compareIdentifier(left[index], right[index])
                if (compared != 0) return compared
            }
            return left.size.compareTo(right.size)
        }

        private fun compareIdentifier(left: String, right: String): Int {
            val leftNumeric = NUMERIC.matches(left)
            val rightNumeric = NUMERIC.matches(right)
            return when {
                leftNumeric && rightNumeric -> BigInteger(left).compareTo(BigInteger(right))
                leftNumeric -> -1
                rightNumeric -> 1
                else -> left.compareTo(right)
            }
        }
    }
}

object OsvVersionRanges {

    private val log = LoggerFactory.getLogger(OsvVersionRanges::class.java)
    private val EVALUATED_RANGE_TYPES = setOf("ECOSYSTEM", "SEMVER")
    private val VERSION_PREFIX = Regex("^[vV]")

    fun evaluatesLocally(ecosystem: String): Boolean = ecosystem == OsvEcosystems.GITHUB_ACTIONS

    fun affects(vuln: JsonNode, ecosystem: String, packageName: String, version: String): Boolean {
        val id = vuln.path("id").textOrNull()
        if (vuln.path("withdrawn").textOrNull() != null) return false
        val entries = vuln.path("affected").filter { affected ->
            val pkg = affected.path("package")
            pkg.path("ecosystem").textOrNull().equals(ecosystem, ignoreCase = true) &&
                pkg.path("name").textOrNull()?.let { OsvEcosystems.affectsStoredName(ecosystem, it, packageName) } == true
        }
        if (entries.isEmpty()) return false
        if (entries.any { entry -> entry.path("versions").any { listed -> sameListedVersion(listed.textOrNull(), version) } }) return true
        val parsed = RangeVersion.parse(version)
        if (parsed == null) {
            log.debug("Version {} of {} is not comparable; {} not linked", version, packageName, id)
            return false
        }
        return entries.any { entry -> entry.path("ranges").any { range -> rangeContains(range, parsed, id) } }
    }

    internal fun rangeContains(range: JsonNode, version: RangeVersion, advisoryId: String?): Boolean {
        if (range.path("type").textOrNull() !in EVALUATED_RANGE_TYPES) return false
        val events = mutableListOf<Pair<String, RangeVersion>>()
        for (event in range.path("events").values()) {
            val property = event.properties().firstOrNull() ?: return false
            val kind = property.key
            val value = property.value.textOrNull()
            val bound = value?.let(RangeVersion::parse)
            if (bound == null) {
                log.debug("Range event {}={} of {} is not comparable; range skipped", kind, value, advisoryId)
                return false
            }
            events += kind to bound
        }
        var affected = false
        events.sortedWith(compareBy<Pair<String, RangeVersion>> { it.second }.thenBy { if (it.first == "introduced") 0 else 1 })
            .forEach { (kind, bound) ->
                when (kind) {
                    "introduced" -> if (version >= bound) affected = true
                    "fixed" -> if (version >= bound) affected = false
                    "last_affected" -> if (version > bound) affected = false
                    "limit" -> if (version >= bound) affected = false
                }
            }
        return affected
    }

    private fun sameListedVersion(listed: String?, version: String): Boolean =
        listed != null && listed.replaceFirst(VERSION_PREFIX, "") == version.replaceFirst(VERSION_PREFIX, "")
}
