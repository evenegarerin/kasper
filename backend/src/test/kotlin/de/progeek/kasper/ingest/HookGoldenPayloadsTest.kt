package de.progeek.kasper.ingest

import de.progeek.kasper.IntegrationTest
import de.progeek.kasper.web.ApiException
import org.junit.jupiter.api.DynamicNode
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.springframework.beans.factory.annotation.Autowired
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.fail

class HookGoldenPayloadsTest : IntegrationTest() {

    @Autowired
    private lateinit var parser: CycloneDxBomParser

    @TestFactory
    fun `hook golden BOMs are accepted by the CycloneDX parser`(): List<DynamicNode> {
        val goldens = findGoldens()
        if (goldens.none { it.name == EXPECTED }) {
            fail("No hook golden BOMs found: expected ${CASES_DIR.toAbsolutePath().normalize()}/<case>/$EXPECTED")
        }
        return goldens.map { file ->
            dynamicTest("${file.parent.name}/${file.name}") {
                val parsed = parseGolden(file)
                assertEquals("hook-v1", parsed.scan.scannerVersion)
                assertEquals(KasperBomProfile.SPEC_VERSION, parsed.scan.specVersion)
            }
        }
    }

    @Test
    fun `the monorepo golden maps onto components, directness, locations and edges`() {
        val scan = parseGolden(CASES_DIR.resolve("monorepo").resolve(EXPECTED)).scan
        val components = scan.components.associateBy { it.ref }

        val net = components.getValue("pkg:golang/golang.org/x/net@v0.23.0")
        assertEquals(listOf("Go", "golang.org/x", "net", "golang.org/x/net", "v0.23.0"), listOf(net.ecosystem, net.group, net.name, net.fullName, net.version))
        assertEquals(true, net.direct)
        assertEquals("services/worker/go.mod", net.location)

        val spring = components.getValue("pkg:maven/org.springframework/spring-core@6.1.5")
        assertEquals("Maven" to "org.springframework:spring-core", spring.ecosystem to spring.fullName)
        assertEquals("services/api/pom.xml", spring.location)

        val envify = components.getValue("pkg:npm/loose-envify@1.4.0")
        assertEquals("npm" to false, envify.ecosystem to envify.direct)

        val java = components.getValue("runtime:java@21")
        assertEquals(listOf("platform", "runtime", "java", "21"), listOf(java.type, java.ecosystem, java.fullName, java.version))
        assertNull(java.purl)
        assertEquals(false, java.direct)

        assertEquals(
            listOf(ComponentScan.ScannedDependency("pkg:npm/react@18.2.0", listOf("pkg:npm/loose-envify@1.4.0"))),
            scan.dependencies,
        )
        assertEquals(ComponentScan.ScannedRepository("git@github.com:acme/shop.git", "main", "48d944c8296e91a747ec89d6a0692f203eb0a499"), scan.repository)
    }

    @Test
    fun `the container and GitHub Actions goldens map onto docker and GitHub Actions components`() {
        val compose = parseGolden(CASES_DIR.resolve("container-compose").resolve(EXPECTED)).scan.components.associateBy { it.ref }
        val base = compose.getValue("container-image:docker:ghcr.io%2Facme%2Fbase@3.1")
        assertEquals(listOf("container", "docker", "ghcr.io/acme/base", "3.1"), listOf(base.type, base.ecosystem, base.fullName, base.version))
        assertEquals(true, base.direct)
        assertEquals("docker-compose.yml", base.location)
        assertEquals("", compose.getValue("container-image:docker:nginx").version)

        val actions = parseGolden(CASES_DIR.resolve("github-actions-workflows").resolve(EXPECTED)).scan.components.associateBy { it.ref }
        val checkout = actions.getValue("pkg:githubactions/actions/checkout@4.1.1")
        assertEquals(listOf("GitHub Actions", "actions", "checkout", "actions/checkout", "4.1.1"), listOf(checkout.ecosystem, checkout.group, checkout.name, checkout.fullName, checkout.version))
        assertEquals("pkg:githubactions/actions/checkout@4.1.1", checkout.purl)
        assertEquals(".github/workflows/release.yaml", checkout.location)
    }

    private fun parseGolden(file: Path): ParsedBom {
        val text = file.readText().replace(COMMIT_PLACEHOLDER, SUBSTITUTED_COMMIT)
        return try {
            parser.parse(text.toByteArray())
        } catch (e: ApiException) {
            fail("$file rejected: ${e.code}: ${e.message}")
        }
    }

    private fun findGoldens(): List<Path> {
        if (!CASES_DIR.isDirectory()) return emptyList()
        return CASES_DIR.listDirectoryEntries()
            .filter { it.isDirectory() }
            .flatMap { listOf(it.resolve(EXPECTED), it.resolve(EXPECTED_STDOUT)) }
            .filter { it.isRegularFile() && Files.isReadable(it) }
            .sortedBy { "${it.parent.name}/${it.name}" }
    }

    private companion object {
        val CASES_DIR: Path = Path.of("..", "hook", "test", "cases")
        const val EXPECTED = "expected.json"
        const val EXPECTED_STDOUT = "expected-stdout.json"
        const val COMMIT_PLACEHOLDER = "\"@commit\""
        const val SUBSTITUTED_COMMIT = "\"0123456789abcdef0123456789abcdef01234567\""
    }
}
