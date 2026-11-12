package de.progeek.kasper.ingest

import de.progeek.kasper.common.EmailAddressRule
import de.progeek.kasper.ingest.IngestErrors.checkLength
import de.progeek.kasper.ingest.IngestErrors.invalidPayload
import org.cyclonedx.model.Bom
import org.cyclonedx.model.Component
import org.cyclonedx.model.Dependency
import org.cyclonedx.model.ExternalReference
import org.cyclonedx.model.Metadata

data class RepositoryHints(val remoteUrl: String? = null, val branch: String? = null, val commit: String? = null)

data class ParsedBom(val authorEmail: String?, val scan: ComponentScan)

object CycloneDxScanMapper {

    const val UNKNOWN_ECOSYSTEM = "unknown"
    const val UNKNOWN_SCANNER = "unknown"

    const val MAX_COMPONENTS = 50_000
    const val MAX_DEPENDS_ON = 10_000
    const val MAX_DEPENDENCY_ENTRIES = 50_001
    const val MAX_REF_LENGTH = 2048
    const val MAX_PURL_LENGTH = 2048
    const val MAX_LOCATION_LENGTH = 4096
    const val MAX_REPOSITORY_FIELD_LENGTH = 512
    const val MAX_COMMIT_LENGTH = 64
    const val MAX_TOOL_FIELD_LENGTH = 64
    const val MAX_SCANNER_VERSION_LENGTH = 64

    private val SKIPPED_TYPES = setOf(
        "file", "data", "device", "device-driver", "firmware", "machine-learning-model", "cryptographic-asset",
    )

    private val ECOSYSTEM_BY_PURL_TYPE = mapOf(
        "npm" to "npm",
        "maven" to ComponentIdentity.MAVEN,
        "pypi" to "PyPI",
        "golang" to "Go",
        "cargo" to "crates.io",
        "composer" to "Packagist",
        "gem" to "RubyGems",
        "nuget" to "NuGet",
        "swift" to "SwiftURL",
        "pub" to "Pub",
        "githubactions" to "GitHub Actions",
        "github" to "GitHub Actions",
        "docker" to ComponentIdentity.DOCKER_ECOSYSTEM,
        "oci" to ComponentIdentity.DOCKER_ECOSYSTEM,
    )

    private val IMAGE_PURL_TYPES = setOf("docker", "oci")
    private const val REPOSITORY_URL_QUALIFIER = "repository_url"
    private const val NUL = '\u0000'
    private const val MAX_ECHO = 100

    fun map(bom: Bom, specVersion: String, hints: RepositoryHints): ParsedBom {
        val metadata = bom.metadata
        val root = metadata?.component
        val rootRef = root?.bomRef?.ifEmpty { null }

        val authorEmail = authorEmail(metadata)
        val repository = repository(metadata, root, hints)
        val scannerVersion = scannerVersion(metadata)

        val dependencies = bom.dependencies.orEmpty()
        checkDependencyLimits(dependencies)

        val components = keptComponents(bom)
        val directRefs = if (rootRef == null) {
            emptySet()
        } else {
            dependencies.filter { it.ref == rootRef }.flatMap { entry -> entry.dependencies.orEmpty().map { it.ref } }.toSet()
        }
        val scannedComponents = components.mapIndexed { index, component -> toScannedComponent(index, component, directRefs) }
        val knownRefs = scannedComponents.mapNotNullTo(HashSet()) { it.ref }

        val scan = ComponentScan(
            specVersion = specVersion,
            scannerVersion = scannerVersion,
            repository = repository,
            components = scannedComponents,
            dependencies = scannedDependencies(dependencies, rootRef, knownRefs),
        )
        if (containsNul(scan) || authorEmail.hasNul()) throw invalidPayload("Strings must not contain the NUL character (U+0000)")
        return ParsedBom(authorEmail, scan)
    }

    fun ecosystemOf(type: String, purl: PackageUrl?): String = when {
        purl != null -> ECOSYSTEM_BY_PURL_TYPE[purl.type] ?: purl.type
        type == ComponentTypes.CONTAINER -> ComponentIdentity.DOCKER_ECOSYSTEM
        type == ComponentTypes.PLATFORM -> ComponentIdentity.RUNTIME_ECOSYSTEM
        else -> UNKNOWN_ECOSYSTEM
    }

    private fun authorEmail(metadata: Metadata?): String? {
        val email = metadata?.authors.orEmpty().firstNotNullOfOrNull { author -> author.email?.takeIf { it.isNotBlank() } }
            ?: return null
        checkLength(email, EmailAddressRule.MAX_LENGTH, "metadata.authors[].email")
        if (!email.hasNul() && !EmailAddressRule.isValid(email)) {
            throw invalidPayload("metadata.authors[].email is not a valid email address")
        }
        return email
    }

    private fun repository(metadata: Metadata?, root: Component?, hints: RepositoryHints): ComponentScan.ScannedRepository {
        checkLength(root?.name, MAX_REPOSITORY_FIELD_LENGTH, "metadata.component.name")
        val bomRemoteUrl = root?.externalReferences.orEmpty()
            .firstOrNull { it.type == ExternalReference.Type.VCS && !it.url.isNullOrEmpty() }?.url
        val properties = metadata?.properties.orEmpty()
        val bomBranch = properties.firstOrNull { it.name == KasperBomProfile.BRANCH_PROPERTY }?.value
        val bomCommit = properties.firstOrNull { it.name == KasperBomProfile.COMMIT_PROPERTY }?.value

        val remoteUrl = merge("repository", bomRemoteUrl, hints.remoteUrl)
        val branch = merge("branch", bomBranch, hints.branch)
        val commit = merge("commit", bomCommit, hints.commit)
        checkLength(remoteUrl, MAX_REPOSITORY_FIELD_LENGTH, "repository (metadata.component vcs externalReference)")
        checkLength(branch, MAX_REPOSITORY_FIELD_LENGTH, "branch (${KasperBomProfile.BRANCH_PROPERTY})")
        checkLength(commit, MAX_COMMIT_LENGTH, "commit (${KasperBomProfile.COMMIT_PROPERTY})")
        if (RemoteUrlNormalizer.normalize(remoteUrl).isEmpty()) throw invalidPayload("The repository URL is empty")
        return ComponentScan.ScannedRepository(remoteUrl, branch, commit)
    }

    private fun merge(field: String, fromBom: String?, fromQuery: String?): String {
        val bomValue = fromBom?.ifEmpty { null }
        val queryValue = fromQuery?.ifEmpty { null }
        if (bomValue != null && queryValue != null && bomValue != queryValue) {
            throw invalidPayload("The $field query parameter differs from the $field in the BOM")
        }
        return bomValue ?: queryValue
            ?: throw invalidPayload("The $field is missing: put it into the BOM or pass the $field query parameter")
    }

    private data class Tool(val name: String?, val version: String?)

    private fun scannerVersion(metadata: Metadata?): String {
        val tools = buildList {
            metadata?.tools.orEmpty().forEach { add(Tool(it.name, it.version)) }
            metadata?.toolChoice?.components.orEmpty().forEach { add(Tool(it.name, it.version)) }
            metadata?.toolChoice?.services.orEmpty().forEach { add(Tool(it.name, it.version)) }
        }
        val hook = tools.firstOrNull { it.name == KasperBomProfile.HOOK_TOOL_NAME }
        val tool = hook ?: tools.firstOrNull { !it.name.isNullOrBlank() } ?: return UNKNOWN_SCANNER
        checkLength(tool.name, MAX_TOOL_FIELD_LENGTH, "metadata.tools name")
        checkLength(tool.version, MAX_TOOL_FIELD_LENGTH, "metadata.tools version")
        val version = tool.version?.ifEmpty { null }
        val scanner = when {
            hook != null && version != null -> KasperBomProfile.HOOK_SCANNER_PREFIX + version
            version != null -> "${tool.name}@$version"
            else -> tool.name.orEmpty()
        }
        return truncate(scanner, MAX_SCANNER_VERSION_LENGTH)
    }

    private fun truncate(value: String, maxCodePoints: Int): String {
        if (value.codePointCount(0, value.length) <= maxCodePoints) return value
        return value.substring(0, value.offsetByCodePoints(0, maxCodePoints))
    }

    private fun checkDependencyLimits(dependencies: List<Dependency>) {
        if (dependencies.size > MAX_DEPENDENCY_ENTRIES) {
            throw IngestErrors.payloadTooLarge(
                "Payload exceeds a size limit: dependencies has more than $MAX_DEPENDENCY_ENTRIES entries",
            )
        }
        dependencies.forEachIndexed { index, entry ->
            checkLength(entry.ref, MAX_REF_LENGTH, "dependencies[$index].ref")
            val children = entry.dependencies.orEmpty()
            if (children.size > MAX_DEPENDS_ON) {
                throw IngestErrors.payloadTooLarge(
                    "Payload exceeds a size limit: dependencies[$index].dependsOn has more than $MAX_DEPENDS_ON entries",
                )
            }
            children.forEach { checkLength(it.ref, MAX_REF_LENGTH, "dependencies[$index].dependsOn[]") }
        }
    }

    private fun keptComponents(bom: Bom): List<Component> {
        val flattened = ArrayList<Component>()
        fun collect(components: List<Component>?) {
            components.orEmpty().forEach { component ->
                flattened.add(component)
                collect(component.components)
            }
        }
        collect(bom.components)

        val refs = HashSet<String>()
        flattened.forEach { component ->
            val ref = component.bomRef?.ifEmpty { null } ?: return@forEach
            if (!refs.add(ref)) throw invalidPayload("Duplicate bom-ref '${ref.take(MAX_ECHO)}'")
        }

        val kept = flattened.filter { typeOf(it) !in SKIPPED_TYPES }
        if (kept.size > MAX_COMPONENTS) {
            throw IngestErrors.payloadTooLarge("Payload exceeds a size limit: components has more than $MAX_COMPONENTS entries")
        }
        return kept
    }

    private fun typeOf(component: Component): String = component.type?.typeName.orEmpty()

    private fun toScannedComponent(index: Int, component: Component, directRefs: Set<String>): ComponentScan.ScannedComponent {
        val field = "components[$index]"
        val ref = component.bomRef?.ifEmpty { null }
        checkLength(ref, MAX_REF_LENGTH, "$field.bom-ref")
        checkLength(component.purl, MAX_PURL_LENGTH, "$field.purl")

        val type = typeOf(component)
        val purl = component.purl?.ifEmpty { null }?.let { text -> PackageUrl.parse(text)?.let { text to it } }
        val ecosystem = ecosystemOf(type, purl?.second)
        val group = component.group
        val name = component.name.orEmpty()
        val fullName = fullName(ecosystem, group?.ifEmpty { null }, name, purl?.second)
        val version = component.version.orEmpty()
        val location = component.evidence?.occurrences.orEmpty().firstNotNullOfOrNull { it.location }

        checkLength(location, MAX_LOCATION_LENGTH, "$field.evidence.occurrences[].location")
        checkLength(fullName, ComponentIdentity.MAX_FULL_NAME_LENGTH, "$field name (group and name joined)")
        checkLength(version, ComponentIdentity.MAX_VERSION_LENGTH, "$field.version")
        checkLength(type, ComponentIdentity.MAX_TYPE_LENGTH, "$field.type")
        checkLength(ecosystem, ComponentIdentity.MAX_ECOSYSTEM_LENGTH, "$field ecosystem (purl type)")

        return ComponentScan.ScannedComponent(
            ref = ref,
            type = type,
            group = group,
            name = name,
            fullName = fullName,
            version = version,
            purl = purl?.first,
            ecosystem = ecosystem,
            direct = ref != null && ref in directRefs,
            location = location,
        )
    }

    private fun fullName(ecosystem: String, group: String?, name: String, purl: PackageUrl?): String = when {
        purl != null && purl.type in IMAGE_PURL_TYPES -> imageName(purl)
        ecosystem == ComponentIdentity.RUNTIME_ECOSYSTEM && purl == null ->
            ComponentIdentity.fullName(ecosystem, group, name).lowercase()
        else -> ComponentIdentity.fullName(ecosystem, group, name)
    }

    private fun imageName(purl: PackageUrl): String {
        val path = listOfNotNull(purl.namespace, purl.name).joinToString("/")
        val registry = purl.qualifiers[REPOSITORY_URL_QUALIFIER]?.trimEnd('/')?.ifEmpty { null } ?: return path
        return if (registry == path || registry.endsWith("/$path")) registry else "$registry/$path"
    }

    private fun scannedDependencies(
        dependencies: List<Dependency>,
        rootRef: String?,
        knownRefs: Set<String>,
    ): List<ComponentScan.ScannedDependency> = dependencies
        .filter { it.ref != null && it.ref != rootRef && it.ref in knownRefs }
        .mapNotNull { entry ->
            val children = entry.dependencies.orEmpty().map { it.ref }.filter { it != entry.ref && it in knownRefs }
            if (children.isEmpty()) null else ComponentScan.ScannedDependency(entry.ref, children)
        }

    private fun containsNul(scan: ComponentScan): Boolean {
        val repository = scan.repository
        if (listOf(scan.scannerVersion, repository.remoteUrl, repository.branch, repository.commit).any { it.hasNul() }) {
            return true
        }
        return scan.components.any { component ->
            listOf(
                component.type, component.group, component.name, component.fullName, component.version,
                component.purl, component.ecosystem, component.location,
            ).any { it.hasNul() }
        }
    }

    private fun String?.hasNul(): Boolean = this != null && indexOf(NUL) >= 0
}
