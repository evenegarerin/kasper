package de.progeek.kasper.ingest

import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.context.event.ApplicationEvents
import org.springframework.test.context.event.RecordApplicationEvents
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RecordApplicationEvents
class CycloneDxIngestIntegrationTest : ScanTestSupport() {

    @Autowired
    lateinit var events: ApplicationEvents

    private fun ingestedEvents(): List<ScanIngestedEvent> = events.stream(ScanIngestedEvent::class.java).toList()

    private data class StoredComponent(
        val type: String,
        val ecosystem: String,
        val group: String?,
        val name: String,
        val fullName: String,
        val version: String,
        val purl: String?,
        val direct: Boolean,
        val location: String?,
    )

    private fun storedComponents(branchId: Long): Map<String, StoredComponent> =
        jdbc.sql(
            """
            SELECT c.type, c.ecosystem, c.group_name, c.name, c.full_name, c.version, c.purl, bc.direct, bc.location
            FROM branch_component bc JOIN component c ON c.id = bc.component_id
            WHERE bc.branch_id = :branchId
            """,
        )
            .param("branchId", branchId)
            .query { rs, _ ->
                StoredComponent(
                    rs.getString("type"), rs.getString("ecosystem"), rs.getString("group_name"), rs.getString("name"),
                    rs.getString("full_name"), rs.getString("version"), rs.getString("purl"), rs.getBoolean("direct"),
                    rs.getString("location"),
                )
            }
            .list()
            .associateBy { it.fullName }

    private fun edgeNames(branchId: Long): Set<Pair<String, String>> =
        jdbc.sql(
            """
            SELECT p.full_name AS parent, c.full_name AS child FROM branch_dependency bd
            JOIN component p ON p.id = bd.parent_component_id
            JOIN component c ON c.id = bd.child_component_id
            WHERE bd.branch_id = :branchId
            """,
        )
            .param("branchId", branchId)
            .query { rs, _ -> rs.getString("parent") to rs.getString("child") }
            .set()

    private fun scanRow(branchId: Long): List<String> =
        jdbc.sql("SELECT commit, spec_version, scanner_version FROM scan WHERE branch_id = :branchId ORDER BY id DESC LIMIT 1")
            .param("branchId", branchId)
            .query { rs, _ -> listOf(rs.getString(1), rs.getString(2), rs.getString(3)) }
            .single()

    @Test
    fun `a syft-style 1_5 BOM without authors is ingested with repository, branch and commit from query parameters`() {
        val user = newUser()
        val suffix = uniqueName("s").removePrefix("s-")
        val bom = """
            {
              "${'$'}schema": "http://cyclonedx.org/schema/bom-1.5.schema.json",
              "bomFormat": "CycloneDX",
              "specVersion": "1.5",
              "serialNumber": "urn:uuid:3e671687-395b-41f5-a30f-a58921a69b79",
              "version": 1,
              "metadata": {
                "timestamp": "2024-05-01T10:00:00Z",
                "tools": {"components": [{"type": "application", "author": "anchore", "name": "syft", "version": "1.4.1"}]},
                "component": {"bom-ref": "af63bd4c8601b7f1", "type": "file", "name": "."}
              },
              "components": [
                {"bom-ref": "pkg:npm/%40babel/core-$suffix@7.24.0?package-id=1", "type": "library", "name": "@babel/core-$suffix", "version": "7.24.0",
                 "cpe": "cpe:2.3:a:babel:core:7.24.0:*:*:*:*:*:*:*", "purl": "pkg:npm/%40babel/core-$suffix@7.24.0",
                 "properties": [{"name": "syft:package:foundBy", "value": "javascript-lock-cataloger"}, {"name": "syft:location:0:path", "value": "/package-lock.json"}]},
                {"bom-ref": "gh-1", "type": "library", "name": "actions/checkout-$suffix", "version": "v4", "purl": "pkg:github/actions/checkout-$suffix@v4"},
                {"bom-ref": "go-1", "type": "library", "name": "golang.org/x/net-$suffix", "version": "v0.23.0", "purl": "pkg:golang/golang.org/x/net-$suffix@v0.23.0"},
                {"bom-ref": "mvn-1", "type": "library", "group": "org.acme.$suffix", "name": "log4j-core", "version": "2.17.1", "purl": "pkg:maven/org.acme.$suffix/log4j-core@2.17.1"},
                {"bom-ref": "img-1", "type": "container", "name": "alpine", "version": "3.19", "purl": "pkg:oci/alpine-$suffix@sha256%3Aabc?repository_url=ghcr.io/acme/alpine-$suffix&tag=3.19"},
                {"bom-ref": "os-1", "type": "operating-system", "name": "alpine-$suffix", "version": "3.19.1"},
                {"bom-ref": "bad-purl", "type": "library", "name": "broken-$suffix", "version": "1.0.0", "purl": "not a purl"},
                {"bom-ref": "file-1", "type": "file", "name": "/package-lock.json-$suffix"}
              ],
              "dependencies": [
                {"ref": "pkg:npm/%40babel/core-$suffix@7.24.0?package-id=1", "dependsOn": ["go-1", "unknown-ref", "file-1"]},
                {"ref": "unknown-parent", "dependsOn": ["mvn-1"]}
              ]
            }
        """.trimIndent()

        postScan(
            user.token,
            bom,
            params = mapOf("repository" to "https://github.com/acme/syft-$suffix.git", "branch" to "main", "commit" to "abc123"),
        ).andExpect { status { isAccepted() } }

        val branchId = branchId(repositoryId(user.id, "github.com/acme/syft-$suffix"), "main")
        assertEquals(listOf("abc123", "1.5", "syft@1.4.1"), scanRow(branchId))
        val components = storedComponents(branchId)
        assertEquals(
            mapOf(
                "@babel/core-$suffix" to StoredComponent("library", "npm", null, "@babel/core-$suffix", "@babel/core-$suffix", "7.24.0", "pkg:npm/%40babel/core-$suffix@7.24.0", false, null),
                "actions/checkout-$suffix" to StoredComponent("library", "GitHub Actions", null, "actions/checkout-$suffix", "actions/checkout-$suffix", "v4", "pkg:github/actions/checkout-$suffix@v4", false, null),
                "golang.org/x/net-$suffix" to StoredComponent("library", "Go", null, "golang.org/x/net-$suffix", "golang.org/x/net-$suffix", "v0.23.0", "pkg:golang/golang.org/x/net-$suffix@v0.23.0", false, null),
                "org.acme.$suffix:log4j-core" to StoredComponent("library", "Maven", "org.acme.$suffix", "log4j-core", "org.acme.$suffix:log4j-core", "2.17.1", "pkg:maven/org.acme.$suffix/log4j-core@2.17.1", false, null),
                "ghcr.io/acme/alpine-$suffix" to StoredComponent("container", "docker", null, "alpine", "ghcr.io/acme/alpine-$suffix", "3.19", "pkg:oci/alpine-$suffix@sha256%3Aabc?repository_url=ghcr.io/acme/alpine-$suffix&tag=3.19", false, null),
                "alpine-$suffix" to StoredComponent("operating-system", "unknown", null, "alpine-$suffix", "alpine-$suffix", "3.19.1", null, false, null),
                "broken-$suffix" to StoredComponent("library", "unknown", null, "broken-$suffix", "broken-$suffix", "1.0.0", null, false, null),
            ),
            components,
        )
        assertEquals(setOf("@babel/core-$suffix" to "golang.org/x/net-$suffix"), edgeNames(branchId))
    }

    @Test
    fun `a cdxgen-style 1_4 BOM with a tools array and nested components is ingested`() {
        val user = newUser()
        val suffix = uniqueName("c").removePrefix("c-")
        val group = "org.acme.$suffix"
        val core = "pkg:maven/$group/spring-core@6.1.5?type=jar"
        val jcl = "pkg:maven/$group/spring-jcl@6.1.5?type=jar"
        val bom = """
            {
              "bomFormat": "CycloneDX",
              "specVersion": "1.4",
              "serialNumber": "urn:uuid:1b671687-395b-41f5-a30f-a58921a69b79",
              "version": 1,
              "metadata": {
                "timestamp": "2024-05-01T10:00:00.000Z",
                "tools": [{"vendor": "cyclonedx", "name": "cdxgen", "version": "9.11.0"}],
                "authors": [{"name": "OWASP Foundation"}, {"name": "Dev", "email": "${user.email}"}],
                "component": {"group": "com.acme", "name": "api-$suffix", "version": "1.0.0", "type": "application",
                  "bom-ref": "pkg:maven/com.acme/api-$suffix@1.0.0", "purl": "pkg:maven/com.acme/api-$suffix@1.0.0",
                  "externalReferences": [{"type": "website", "url": "https://acme.example.com"}, {"type": "vcs", "url": "https://github.com/acme/cdx-$suffix.git"}]}
              },
              "components": [
                {"group": "$group", "name": "spring-core", "version": "6.1.5", "purl": "$core", "type": "library", "bom-ref": "$core", "scope": "required",
                 "components": [{"group": "$group", "name": "spring-jcl", "version": "6.1.5", "purl": "$jcl", "type": "library", "bom-ref": "$jcl"}]},
                {"name": "Toolkit-$suffix", "version": "20", "type": "framework", "bom-ref": "framework-toolkit"}
              ],
              "dependencies": [
                {"ref": "pkg:maven/com.acme/api-$suffix@1.0.0", "dependsOn": ["$core", "framework-toolkit"]},
                {"ref": "$core", "dependsOn": ["$jcl", "pkg:maven/missing/missing@1.0.0", "$core"]},
                {"ref": "$jcl", "dependsOn": []}
              ]
            }
        """.trimIndent()

        postScan(user.token, bom, params = mapOf("branch" to "develop", "commit" to "def456", "repository" to "https://github.com/acme/cdx-$suffix.git"))
            .andExpect { status { isAccepted() } }

        val branchId = branchId(repositoryId(user.id, "github.com/acme/cdx-$suffix"), "develop")
        assertEquals(listOf("def456", "1.4", "cdxgen@9.11.0"), scanRow(branchId))
        val components = storedComponents(branchId)
        assertEquals(setOf("$group:spring-core", "$group:spring-jcl", "Toolkit-$suffix"), components.keys)
        assertEquals(StoredComponent("library", "Maven", group, "spring-core", "$group:spring-core", "6.1.5", core, true, null), components.getValue("$group:spring-core"))
        assertEquals(StoredComponent("library", "Maven", group, "spring-jcl", "$group:spring-jcl", "6.1.5", jcl, false, null), components.getValue("$group:spring-jcl"))
        assertEquals(listOf("framework", "unknown", true), components.getValue("Toolkit-$suffix").let { listOf(it.type, it.ecosystem, it.direct) })
        assertEquals(setOf("$group:spring-core" to "$group:spring-jcl"), edgeNames(branchId))
    }

    private fun fixture(name: String): String = Files.readString(Path.of("src/test/resources/cyclonedx/$name"))

    private fun npm(name: String, version: String, direct: Boolean) =
        name to StoredComponent("library", "npm", null, name, name, version, "pkg:npm/$name@$version", direct, null)

    @Test
    fun `a syft 1_57 default 1_7 BOM is ingested with repository, branch and commit from query parameters`() {
        val user = newUser()
        val suffix = uniqueName("s17").removePrefix("s17-")

        postScan(
            user.token,
            fixture("syft-1.7.json"),
            params = mapOf("repository" to "https://github.com/acme/syft17-$suffix.git", "branch" to "release/1.7", "commit" to "17a5f7"),
        ).andExpect { status { isAccepted() } }

        val branchId = branchId(repositoryId(user.id, "github.com/acme/syft17-$suffix"), "release/1.7")
        assertEquals(listOf("17a5f7", "1.7", "syft@1.57.1"), scanRow(branchId))
        assertEquals(
            mapOf(npm("debug", "4.3.4", false), npm("kasper-fixture", "1.0.0", false), npm("ms", "2.1.2", false)),
            storedComponents(branchId),
        )
        assertEquals(setOf("kasper-fixture" to "debug", "debug" to "ms"), edgeNames(branchId))
    }

    @Test
    fun `a cyclonedx-npm 7 default 1_7 BOM is ingested with direct dependencies from the root entry`() {
        val user = newUser()
        val suffix = uniqueName("n17").removePrefix("n17-")

        postScan(
            user.token,
            fixture("cyclonedx-npm-1.7.json"),
            params = mapOf("repository" to "git@github.com:acme/npm17-$suffix.git", "branch" to "main", "commit" to "17b0b0"),
        ).andExpect { status { isAccepted() } }

        val branchId = branchId(repositoryId(user.id, "github.com/acme/npm17-$suffix"), "main")
        assertEquals(listOf("17b0b0", "1.7", "npm@10.9.0"), scanRow(branchId))
        assertEquals(
            mapOf(npm("debug", "4.3.4", true), npm("is-number", "7.0.0", true), npm("ms", "2.1.2", false)),
            storedComponents(branchId),
        )
        assertEquals(setOf("debug" to "ms"), edgeNames(branchId))
    }

    @Test
    fun `an unknown spec version is rejected with 400 even when the document is a valid 1_7 BOM`() {
        val user = newUser()
        val params = mapOf("repository" to "https://github.com/acme/${uniqueName("future")}.git", "branch" to "main", "commit" to "18c0de")

        listOf("1.8", "2.0").forEach { specVersion ->
            postScan(user.token, fixture("syft-1.7.json").replace("\"specVersion\": \"1.7\"", "\"specVersion\": \"$specVersion\""), params)
                .andExpect {
                    status { isBadRequest() }
                    jsonPath("$.error") { value("invalid_payload") }
                    jsonPath("$.message") { value(containsString("Unsupported specVersion; supported are 1.4, 1.5, 1.6, 1.7")) }
                }
        }
        assertTrue(ingestedEvents().isEmpty())
    }

    @Test
    fun `a query parameter that contradicts the BOM is rejected with 400`() {
        val user = newUser()
        val body = payload(user.email, listOf(Node("1", uniqueName())))

        listOf("branch" to "other", "commit" to "other", "repository" to "https://github.com/acme/other.git").forEach { param ->
            postScan(user.token, body, params = mapOf(param)).andExpect {
                status { isBadRequest() }
                jsonPath("$.error") { value("invalid_payload") }
                jsonPath("$.message") { value(containsString(param.first)) }
            }
        }
        postScan(user.token, body, params = mapOf("branch" to "main", "commit" to "c0ffee")).andExpect { status { isAccepted() } }
    }

    @Test
    fun `a missing branch, commit or repository is rejected with 400 unless a query parameter supplies it`() {
        val user = newUser()
        val nodes = listOf(Node("1", uniqueName()))

        postScan(user.token, payload(user.email, nodes, branch = null)).andExpect {
            status { isBadRequest() }
            jsonPath("$.error") { value("invalid_payload") }
            jsonPath("$.message") { value(containsString("branch is missing")) }
        }
        postScan(user.token, payload(user.email, nodes, commit = null)).andExpect {
            status { isBadRequest() }
            jsonPath("$.message") { value(containsString("commit is missing")) }
        }
        postScan(user.token, payload(user.email, nodes, remoteUrl = null)).andExpect {
            status { isBadRequest() }
            jsonPath("$.message") { value(containsString("repository is missing")) }
        }
        assertTrue(ingestedEvents().isEmpty())

        postScan(user.token, payload(user.email, nodes, branch = null), params = mapOf("branch" to "from-query")).andExpect { status { isAccepted() } }
        branchId(repositoryId(user.id), "from-query")
    }

    @Test
    fun `only CycloneDX JSON content types are accepted`() {
        val user = newUser()
        val body = payload(user.email, listOf(Node("1", uniqueName())))

        postScan(user.token, "<bom xmlns=\"http://cyclonedx.org/schema/bom/1.6\"/>", mediaType = "application/vnd.cyclonedx+xml")
            .andExpect { status { isUnsupportedMediaType() } }
        postScan(user.token, "<bom/>", mediaType = MediaType.APPLICATION_XML_VALUE).andExpect { status { isUnsupportedMediaType() } }
        postScan(user.token, body, mediaType = MediaType.TEXT_PLAIN_VALUE).andExpect { status { isUnsupportedMediaType() } }
        assertTrue(ingestedEvents().isEmpty())

        postScan(user.token, body, mediaType = "application/vnd.cyclonedx+json; version=1.6").andExpect { status { isAccepted() } }
        postScan(user.token, body, mediaType = MediaType.APPLICATION_JSON_VALUE).andExpect { status { isAccepted() } }
        assertEquals(2, ingestedEvents().size)
    }

    @Test
    fun `component types without a technology meaning are skipped`() {
        val user = newUser()
        val kept = uniqueName("kept")
        val skippedTypes = listOf("file", "data", "device", "device-driver", "firmware", "machine-learning-model", "cryptographic-asset")
        val nodes = listOf(Node("kept", kept, direct = true, dependsOn = skippedTypes)) +
            skippedTypes.map { type -> Node(type, uniqueName(type), kind = type, generatePurl = false, direct = true) }

        ingest(user, payload(user.email, nodes))

        val event = ingestedEvents().single()
        assertEquals(setOf(kept), storedComponents(event.branchId).keys)
        assertEquals(emptySet(), edgeNames(event.branchId))
    }

    @Test
    fun `dependency refs that name no component are ignored and components without a bom-ref are kept`() {
        val user = newUser()
        val (a, b, orphan) = List(3) { uniqueName() }
        val nodes = listOf(
            Node("a", a, direct = true, dependsOn = listOf("b", "ghost")),
            Node("b", b),
            Node("real", uniqueName(), dependsOn = listOf("a")),
            Node("orphan", orphan),
        )
        val body = payload(user.email, nodes).replace("\"ref\":\"real\"", "\"ref\":\"phantom\"").replace("\"bom-ref\":\"orphan\",", "")

        ingest(user, body)

        val event = ingestedEvents().single()
        assertEquals(setOf(a to b), edgeNames(event.branchId))
        assertEquals(false, storedComponents(event.branchId).getValue(orphan).direct)
    }

    @Test
    fun `a BOM without authors is accepted and a foreign author is rejected with 403`() {
        val user = newUser()
        val other = newUser()
        val nodes = listOf(Node("1", uniqueName()))

        postScan(user.token, payload(null, nodes)).andExpect { status { isAccepted() } }
        postScan(user.token, payload(other.email, nodes)).andExpect {
            status { isForbidden() }
            jsonPath("$.error") { value("email_not_verified") }
        }
        assertEquals(1, ingestedEvents().size)
    }
}
