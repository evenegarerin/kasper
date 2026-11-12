package de.progeek.kasper.ingest

object ScanV1Components {

    const val SPEC_VERSION = "scan-v1"

    private val TYPE_BY_KIND = mapOf(
        "package" to ComponentTypes.LIBRARY,
        "container-image" to ComponentTypes.CONTAINER,
        "runtime" to ComponentTypes.PLATFORM,
    )

    fun toComponentScan(payload: ScanPayload): ComponentScan = ComponentScan(
        specVersion = SPEC_VERSION,
        scannerVersion = payload.scanner.version,
        repository = ComponentScan.ScannedRepository(
            remoteUrl = payload.repository.remoteUrl,
            branch = payload.repository.branch,
            commit = payload.repository.commit,
        ),
        components = payload.technologies.map(::toComponent),
        dependencies = payload.technologies
            .filter { !it.dependsOn.isNullOrEmpty() }
            .map { ComponentScan.ScannedDependency(it.id, it.dependsOn.orEmpty()) },
    )

    fun typeOf(kind: String): String = TYPE_BY_KIND[kind] ?: ComponentTypes.LIBRARY

    private fun toComponent(node: ScanPayload.TechnologyNode): ComponentScan.ScannedComponent {
        val split = ComponentIdentity.split(node.ecosystem, node.name)
        return ComponentScan.ScannedComponent(
            ref = node.id,
            type = typeOf(node.kind),
            group = split.group,
            name = split.name,
            fullName = node.name,
            version = node.version.orEmpty(),
            purl = node.purl,
            ecosystem = node.ecosystem,
            direct = node.direct ?: false,
            location = null,
        )
    }
}
