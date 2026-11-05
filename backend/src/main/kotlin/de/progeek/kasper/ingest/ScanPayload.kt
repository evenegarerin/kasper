package de.progeek.kasper.ingest

/** A scan payload (schema `scan-v1.json`) after schema and semantic validation. Unknown properties are ignored. */
data class ScanPayload(
    val schemaVersion: Int,
    val scanner: Scanner,
    val author: Author,
    val repository: RepositoryRef,
    val technologies: List<TechnologyNode>,
) {
    data class Scanner(val version: String, val os: String? = null, val arch: String? = null)

    data class Author(val email: String)

    data class RepositoryRef(val remoteUrl: String, val branch: String, val commit: String)

    data class TechnologyNode(
        val id: String,
        val kind: String,
        val ecosystem: String,
        val name: String,
        val version: String? = null,
        val purl: String? = null,
        val direct: Boolean? = null,
        val dependsOn: List<String>? = null,
    )
}
