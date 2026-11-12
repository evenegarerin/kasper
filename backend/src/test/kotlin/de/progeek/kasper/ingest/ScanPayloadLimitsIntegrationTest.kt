package de.progeek.kasper.ingest

import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Test
import tools.jackson.databind.node.ObjectNode
import kotlin.test.assertEquals

class ScanPayloadLimitsIntegrationTest : ScanTestSupport() {

    private val fourByteCharacter = String(Character.toChars(0x1F600))

    private fun fourByteString(length: Int): String = fourByteCharacter.repeat(length)

    private fun withRepository(body: String, field: String, value: String): String {
        val tree = jsonMapper.readTree(body) as ObjectNode
        (tree["repository"] as ObjectNode).put(field, value)
        return jsonMapper.writeValueAsString(tree)
    }

    private fun expectTooLarge(user: TestUser, body: String, limit: String) {
        postScan(user.token, body).andExpect {
            status { isContentTooLarge() }
            jsonPath("$.error") { value("payload_too_large") }
            jsonPath("$.message") { value(containsString(limit)) }
        }
    }

    @Test
    fun `more technologies than the schema allows are rejected with 413`() {
        val user = newUser()
        val nodes = (0..50_000).map { Node(id = "n$it", name = "p$it") }

        expectTooLarge(user, payload(user.email, nodes), "/technologies")
    }

    @Test
    fun `a name longer than the schema allows is rejected with 413 instead of breaking the unique index`() {
        val user = newUser()
        val body = payload(user.email, listOf(Node(id = "a", name = "n".repeat(3000))))

        expectTooLarge(user, body, "/technologies/0/name")
    }

    @Test
    fun `an oversized version, kind or ecosystem is rejected with 413`() {
        val user = newUser()
        expectTooLarge(user, payload(user.email, listOf(Node(id = "a", name = uniqueName(), version = "1".repeat(129)))), "/technologies/0/version")
        expectTooLarge(user, payload(user.email, listOf(Node(id = "a", name = uniqueName(), kind = "k".repeat(33)))), "/technologies/0/kind")
        expectTooLarge(user, payload(user.email, listOf(Node(id = "a", name = uniqueName(), ecosystem = "e".repeat(33)))), "/technologies/0/ecosystem")
    }

    @Test
    fun `an oversized remote URL or branch is rejected with 413`() {
        val user = newUser()
        val base = payload(user.email, listOf(Node(id = "a", name = uniqueName())))

        expectTooLarge(user, withRepository(base, "remoteUrl", "https://github.com/" + "a".repeat(600)), "/repository/remoteUrl")
        expectTooLarge(user, withRepository(base, "branch", "b".repeat(513)), "/repository/branch")
    }

    @Test
    fun `too many dependsOn entries are rejected with 413`() {
        val user = newUser()
        val body = payload(user.email, listOf(Node(id = "a", name = uniqueName(), dependsOn = (0..10_000).map { "d$it" })))

        expectTooLarge(user, body, "/technologies/0/dependsOn")
    }

    @Test
    fun `values at every length limit in four-byte characters are stored without hitting index size limits`() {
        val user = newUser()
        val name = fourByteString(400)
        val version = fourByteString(128)
        val kind = fourByteString(32)
        val ecosystem = fourByteString(32)
        val remoteUrl = "https://github.com/" + fourByteString(512 - "https://github.com/".length)
        val branch = fourByteString(512)
        val body = payload(
            user.email,
            listOf(Node(id = "a", name = name, version = version, kind = kind, ecosystem = ecosystem)),
            remoteUrl = remoteUrl,
            branch = branch,
        )

        postScan(user.token, body).andExpect { status { isAccepted() } }

        val stored = jdbc.sql("SELECT count(*) FROM technology WHERE kind = :kind AND ecosystem = :ecosystem AND name = :name AND version = :version")
            .param("kind", kind).param("ecosystem", ecosystem).param("name", name).param("version", version)
            .query(Int::class.javaObjectType)
            .single()
        assertEquals(1, stored)
        branchId(repositoryId(user.id, RemoteUrlNormalizer.normalize(remoteUrl)), branch)
    }

    @Test
    fun `a NUL character in a stored string is rejected with 400`() {
        val user = newUser()
        val body = payload(user.email, listOf(Node(id = "a", name = "bad\u0000name")))

        postScan(user.token, body).andExpect {
            status { isBadRequest() }
            jsonPath("$.error") { value("invalid_payload") }
        }
    }
}
