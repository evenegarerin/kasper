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
import tools.jackson.databind.node.ObjectNode
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

/** Helpers for tests that upload scans: users with API tokens, payload builders and scan uploads. */
abstract class ScanTestSupport : IntegrationTest() {

    @Autowired
    protected lateinit var jsonMapper: JsonMapper

    @Autowired
    protected lateinit var jdbc: JdbcClient

    protected data class TestUser(val id: Long, val email: String, val session: MockHttpSession, val token: String)

    /** A node of a test payload; [version] null omits the property. */
    protected data class Node(
        val id: String,
        val name: String,
        val version: String? = "1.0.0",
        val direct: Boolean? = null,
        val dependsOn: List<String> = emptyList(),
        val kind: String = "package",
        val ecosystem: String = "npm",
    )

    /** Registers and verifies a user, logs in and creates an API token. */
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

    protected fun postScan(token: String?, body: String): ResultActionsDsl =
        mockMvc.post("/api/v1/scans") {
            if (token != null) header("Authorization", "Bearer $token")
            contentType = MediaType.APPLICATION_JSON
            content = body
        }

    protected fun ingest(user: TestUser, body: String) {
        postScan(user.token, body).andExpect { status { isAccepted() } }
    }

    /** `schema/examples/valid-basic.json` with the author email replaced. */
    protected fun validBasicPayload(email: String): String {
        val tree = jsonMapper.readTree(Files.readString(Path.of("../schema/examples/valid-basic.json"))) as ObjectNode
        (tree["author"] as ObjectNode).put("email", email)
        return jsonMapper.writeValueAsString(tree)
    }

    protected fun payload(
        email: String,
        nodes: List<Node>,
        remoteUrl: String = "git@github.com:acme/shop.git",
        branch: String = "main",
        commit: String = "c0ffee",
    ): String {
        val technologies = nodes.map { node ->
            buildMap {
                put("id", node.id)
                put("kind", node.kind)
                put("ecosystem", node.ecosystem)
                put("name", node.name)
                if (node.version != null) put("version", node.version)
                if (node.direct != null) put("direct", node.direct)
                if (node.dependsOn.isNotEmpty()) put("dependsOn", node.dependsOn)
            }
        }
        return jsonMapper.writeValueAsString(
            mapOf(
                "schemaVersion" to 1,
                "scanner" to mapOf("version" to "hook-v1"),
                "author" to mapOf("email" to email),
                "repository" to mapOf("remoteUrl" to remoteUrl, "branch" to branch, "commit" to commit),
                "technologies" to technologies,
            ),
        )
    }

    /** A package name that no other test uses, so global technology rows are not shared between tests. */
    protected fun uniqueName(prefix: String = "pkg"): String = "$prefix-${UUID.randomUUID()}"

    protected fun technologyId(name: String, version: String = "1.0.0"): Long =
        jdbc.sql("SELECT id FROM technology WHERE name = :name AND version = :version")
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
