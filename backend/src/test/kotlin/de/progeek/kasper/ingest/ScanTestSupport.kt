package de.progeek.kasper.ingest

import de.progeek.kasper.IntegrationTest
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ArrayNode
import tools.jackson.databind.node.ObjectNode
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

abstract class ScanTestSupport : IntegrationTest() {

    @Autowired
    protected lateinit var jsonMapper: JsonMapper

    @Autowired
    protected lateinit var jdbc: JdbcClient

    protected data class TestUser(val id: Long, val email: String, val session: MockHttpSession, val token: String)

    protected data class Node(
        val id: String,
        val name: String,
        val version: String? = "1.0.0",
        val direct: Boolean? = null,
        val dependsOn: List<String> = emptyList(),
        val kind: String = "package",
        val ecosystem: String = "npm",
        val purl: String? = null,
        val generatePurl: Boolean = true,
        val location: String? = null,
    )

    protected fun newUser(): TestUser {
        val email = uniqueEmail()
        val session = registerVerifiedAndLogin(email)
        val me = mockMvc.get("/api/me") { this.session = session }.andReturn().response.contentAsString
        val tokenJson = mockMvc.post("/api/tokens") {
            this.session = session
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"name":"scanner"}"""
        }.andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return TestUser(
            id = jsonMapper.readTree(me)["id"].asLong(),
            email = email,
            session = session,
            token = jsonMapper.readTree(tokenJson)["token"].asString(),
        )
    }

    protected fun postScan(
        token: String?,
        body: String,
        params: Map<String, String> = emptyMap(),
        mediaType: String = ScanController.CYCLONEDX_JSON_VALUE,
    ): ResultActionsDsl =
        mockMvc.post("/api/v1/scans") {
            if (token != null) header("Authorization", "Bearer $token")
            params.forEach { (name, value) -> param(name, value) }
            contentType = MediaType.parseMediaType(mediaType)
            content = body
        }

    protected fun ingest(user: TestUser, body: String) {
        postScan(user.token, body).andExpect { status { isAccepted() } }
    }

    protected fun validBasicPayload(email: String): String {
        val tree = jsonMapper.readTree(Files.readString(Path.of(HOOK_BASIC_BOM))) as ObjectNode
        ((tree["metadata"]["authors"] as ArrayNode)[0] as ObjectNode).put("email", email)
        return jsonMapper.writeValueAsString(tree)
    }

    protected fun payload(
        email: String?,
        nodes: List<Node>,
        remoteUrl: String? = "git@github.com:acme/shop.git",
        branch: String? = "main",
        commit: String? = "c0ffee",
    ): String {
        val components = nodes.map { node ->
            val type = TYPE_BY_KIND[node.kind] ?: node.kind
            val split = ComponentIdentity.split(node.ecosystem, node.name)
            val purl = node.purl ?: if (node.generatePurl && type == "library") purlOf(node) else null
            buildMap {
                put("bom-ref", node.id)
                put("type", type)
                if (split.group != null) put("group", split.group)
                put("name", split.name)
                if (node.version != null) put("version", node.version)
                if (purl != null) put("purl", purl)
                if (node.location != null) put("evidence", mapOf("occurrences" to listOf(mapOf("location" to node.location))))
            }
        }
        val dependencies = listOf(
            mapOf("ref" to ROOT_REF, "dependsOn" to nodes.filter { it.direct == true }.map { it.id }.distinct()),
        ) + nodes.filter { it.dependsOn.isNotEmpty() }.map { mapOf("ref" to it.id, "dependsOn" to it.dependsOn) }
        val metadata = buildMap {
            put("tools", mapOf("components" to listOf(mapOf("type" to "application", "name" to "kasper-hook", "version" to "v1"))))
            if (email != null) put("authors", listOf(mapOf("email" to email)))
            put(
                "component",
                buildMap {
                    put("type", "application")
                    put("bom-ref", ROOT_REF)
                    put("name", "shop")
                    if (remoteUrl != null) put("externalReferences", listOf(mapOf("type" to "vcs", "url" to remoteUrl)))
                },
            )
            put(
                "properties",
                listOfNotNull(
                    branch?.let { mapOf("name" to "kasper:git:branch", "value" to it) },
                    commit?.let { mapOf("name" to "kasper:git:commit", "value" to it) },
                ),
            )
        }
        return jsonMapper.writeValueAsString(
            mapOf(
                "bomFormat" to "CycloneDX",
                "specVersion" to "1.6",
                "version" to 1,
                "metadata" to metadata,
                "components" to components,
                "dependencies" to dependencies,
            ),
        )
    }

    private fun purlOf(node: Node): String {
        val type = PURL_TYPE_BY_ECOSYSTEM[node.ecosystem] ?: node.ecosystem.lowercase()
        val path = if (node.ecosystem == ComponentIdentity.MAVEN) node.name.replace(':', '/') else node.name
        val version = node.version?.let { "@" + encodePurlSegment(it) }.orEmpty()
        return "pkg:$type/" + path.split('/').joinToString("/") { encodePurlSegment(it) } + version
    }

    protected fun encodePurlSegment(segment: String): String =
        URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20")

    protected fun uniqueName(prefix: String = "pkg"): String = "$prefix-${UUID.randomUUID()}"

    protected companion object {
        const val ROOT_REF = "kasper:repository"
        const val HOOK_BASIC_BOM = "src/test/resources/cyclonedx/hook-basic.json"

        val TYPE_BY_KIND = mapOf("package" to "library", "container-image" to "container", "runtime" to "platform")

        val PURL_TYPE_BY_ECOSYSTEM = mapOf(
            "npm" to "npm", "Maven" to "maven", "PyPI" to "pypi", "Go" to "golang", "crates.io" to "cargo",
            "Packagist" to "composer", "RubyGems" to "gem", "NuGet" to "nuget", "SwiftURL" to "swift", "Pub" to "pub",
            "GitHub Actions" to "githubactions",
        )
    }

    protected fun technologyId(name: String, version: String = "1.0.0"): Long =
        jdbc.sql("SELECT id FROM component WHERE full_name = :name AND version = :version")
            .param("name", name)
            .param("version", version)
            .query(Long::class.javaObjectType)
            .single()

    protected fun repositoryId(userId: Long, normalizedRemoteUrl: String = "github.com/acme/shop"): Long =
        jdbc.sql("SELECT id FROM repository WHERE user_id = :userId AND normalized_remote_url = :url")
            .param("userId", userId)
            .param("url", normalizedRemoteUrl)
            .query(Long::class.javaObjectType)
            .single()

    protected fun branchId(repositoryId: Long, name: String): Long =
        jdbc.sql("SELECT id FROM branch WHERE repository_id = :repositoryId AND name = :name")
            .param("repositoryId", repositoryId)
            .param("name", name)
            .query(Long::class.javaObjectType)
            .single()
}
