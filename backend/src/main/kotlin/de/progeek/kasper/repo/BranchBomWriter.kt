package de.progeek.kasper.repo

import de.progeek.kasper.ingest.KasperBomProfile
import org.cyclonedx.Version
import org.cyclonedx.generators.json.BomJsonGenerator
import org.cyclonedx.model.Bom
import org.cyclonedx.model.Component
import org.cyclonedx.model.Dependency
import org.cyclonedx.model.Evidence
import org.cyclonedx.model.ExternalReference
import org.cyclonedx.model.Metadata
import org.cyclonedx.model.Property
import org.cyclonedx.model.component.evidence.Occurrence
import org.springframework.stereotype.Component as SpringComponent
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

@SpringComponent
class BranchBomWriter(private val jsonMapper: JsonMapper) {

    fun write(
        remoteUrl: String,
        branch: BranchExportRow,
        components: List<ComponentExport>,
        dependencies: List<DependencyView>,
    ): JsonNode {
        val bom = Bom()
        bom.metadata = metadata(remoteUrl, branch)
        bom.components = components.map(::toComponent)
        bom.dependencies = listOf(rootDependency(components)) + dependencies.map { dependency ->
            Dependency(refOf(dependency.ref)).apply {
                this.dependencies = dependency.dependsOn.map { Dependency(refOf(it)) }
            }
        }
        val json = BomJsonGenerator(bom, Version.VERSION_16).toJsonString()
        return jsonMapper.readTree(json)
    }

    private fun metadata(remoteUrl: String, branch: BranchExportRow) = Metadata().apply {
        component = Component().apply {
            type = Component.Type.APPLICATION
            bomRef = KasperBomProfile.ROOT_REF
            name = KasperBomProfile.repositoryName(remoteUrl)
            if (remoteUrl.isNotEmpty()) {
                externalReferences = listOf(
                    ExternalReference().apply {
                        type = ExternalReference.Type.VCS
                        url = remoteUrl
                    },
                )
            }
        }
        properties = listOfNotNull(
            Property(KasperBomProfile.BRANCH_PROPERTY, branch.name),
            branch.lastCommit?.let { Property(KasperBomProfile.COMMIT_PROPERTY, it) },
        )
    }

    private fun toComponent(component: ComponentExport) = Component().apply {
        bomRef = refOf(component.id)
        type = componentType(component.type)
        group = component.group
        name = component.name
        version = component.version?.ifEmpty { null }
        purl = component.purl
        component.location?.let { location ->
            evidence = Evidence().apply { occurrences = listOf(Occurrence().apply { this.location = location }) }
        }
    }

    private fun rootDependency(components: List<ComponentExport>) = Dependency(KasperBomProfile.ROOT_REF).apply {
        dependencies = components.filter { it.direct }.map { Dependency(refOf(it.id)) }
    }

    private fun componentType(type: String): Component.Type =
        Component.Type.entries.firstOrNull { it.typeName == type } ?: Component.Type.LIBRARY

    private fun refOf(componentId: Long) = KasperBomProfile.EXPORT_COMPONENT_REF_PREFIX + componentId
}
