package de.progeek.kasper.ingest

import java.io.ByteArrayOutputStream

data class PackageUrl(
    val type: String,
    val namespace: String?,
    val name: String,
    val version: String?,
    val qualifiers: Map<String, String>,
) {
    companion object {
        private const val SCHEME = "pkg:"
        private val TYPE_PATTERN = Regex("^[A-Za-z.+-][A-Za-z0-9.+-]*$")

        fun parse(purl: String): PackageUrl? {
            if (!purl.regionMatches(0, SCHEME, 0, SCHEME.length, ignoreCase = true)) return null
            val withoutSubpath = purl.substring(SCHEME.length).substringBefore('#')
            val qualifierText = withoutSubpath.substringAfter('?', "")
            val remainder = withoutSubpath.substringBefore('?').trimStart('/')

            val type = remainder.substringBefore('/', "")
            if (!TYPE_PATTERN.matches(type)) return null
            val afterType = remainder.substring(type.length + 1)

            val versionStart = afterType.lastIndexOf('@')
            val path = if (versionStart >= 0) afterType.substring(0, versionStart) else afterType
            val version = if (versionStart >= 0) decode(afterType.substring(versionStart + 1)) ?: return null else null

            val segments = path.split('/').filter { it.isNotEmpty() }.map { decode(it) ?: return null }
            val name = segments.lastOrNull()?.takeIf { it.isNotEmpty() } ?: return null
            val namespace = segments.dropLast(1).joinToString("/").ifEmpty { null }
            val qualifiers = parseQualifiers(qualifierText) ?: return null

            return PackageUrl(type.lowercase(), namespace, name, version?.ifEmpty { null }, qualifiers)
        }

        private fun parseQualifiers(text: String): Map<String, String>? {
            if (text.isEmpty()) return emptyMap()
            val qualifiers = LinkedHashMap<String, String>()
            text.split('&').filter { it.isNotEmpty() }.forEach { pair ->
                val key = pair.substringBefore('=', "").lowercase()
                if (key.isEmpty()) return null
                val value = decode(pair.substringAfter('=')) ?: return null
                if (value.isNotEmpty()) qualifiers[key] = value
            }
            return qualifiers
        }

        private fun decode(text: String): String? {
            if ('%' !in text) return text
            val bytes = ByteArrayOutputStream(text.length)
            var index = 0
            while (index < text.length) {
                if (text[index] == '%') {
                    if (index + 2 >= text.length) return null
                    val high = Character.digit(text[index + 1], 16)
                    val low = Character.digit(text[index + 2], 16)
                    if (high < 0 || low < 0) return null
                    bytes.write(high * 16 + low)
                    index += 3
                } else {
                    val runEnd = text.indexOf('%', index).let { if (it < 0) text.length else it }
                    bytes.writeBytes(text.substring(index, runEnd).toByteArray(Charsets.UTF_8))
                    index = runEnd
                }
            }
            return bytes.toString(Charsets.UTF_8)
        }
    }
}
