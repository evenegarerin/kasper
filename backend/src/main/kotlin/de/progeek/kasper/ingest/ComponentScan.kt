package de.progeek.kasper.ingest

data class ComponentScan(
    val specVersion: String,
    val scannerVersion: String,
    val repository: ScannedRepository,
    val components: List<ScannedComponent>,
    val dependencies: List<ScannedDependency>,
) {
    data class ScannedRepository(val remoteUrl: String, val branch: String, val commit: String)

    data class ScannedComponent(
        val ref: String?,
        val type: String,
        val group: String?,
        val name: String,
        val fullName: String,
        val version: String,
        val purl: String?,
        val ecosystem: String,
        val direct: Boolean,
        val location: String?,
    )

    data class ScannedDependency(val ref: String, val dependsOn: List<String>)
}
