package de.progeek.kasper.ingest

import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Test
import tools.jackson.databind.node.ArrayNode
import tools.jackson.databind.node.ObjectNode
import kotlin.test.assertEquals

class ScanPayloadLimitsIntegrationTest : ScanTestSupport() {

    private val fourByteCharacter = String(Character.toChars(0x1F600))

    private fun fourByteString(length: Int): String = fourByteCharacter.repeat(length)

    private fun expectTooLarge(user: TestUser, body: String, field: String) {
        postScan(user.token, body).andExpect {
            status { isContentTooLarge() }
            jsonPath("$.error") { value("payload_too_large") }
            jsonPath("$.message") { value(containsString(field)) }
        }
    }

    private fun edit(body: String, change: (ObjectNode) -> Unit): String {
        val tree = jsonMapper.readTree(body) as ObjectNode
        change(tree)
        return jsonMapper.writeValueAsString(tree)
    }

    private fun ObjectNode.firstComponent(): ObjectNode = (this["components"] as ArrayNode)[0] as ObjectNode

    private fun ObjectNode.metadataObject(): ObjectNode = this["metadata"] as ObjectNode

    @Test
    fun `more components than allowed are rejected with 413`() {
        val user = newUser()
        val nodes = (0..50_000).map { Node(id = "n$it", name = "p$it", version = null, generatePurl = false) }

        expectTooLarge(user, payload(user.email, nodes), "components has more than 50000")
    }

    @Test
    fun `a name longer than allowed is rejected with 413 instead of breaking the unique index`() {
        val user = newUser()
        val body = payload(user.email, listOf(Node(id = "a", name = "n".repeat(3000), generatePurl = false)))

        expectTooLarge(user, body, "components[0] name")
    }

    @Test
    fun `an oversized group and name, version or ecosystem is rejected with 413`() {
        val user = newUser()
        val longGroup = payload(user.email, listOf(Node(id = "a", name = "@" + "g".repeat(300) + "/" + "n".repeat(100))))
        expectTooLarge(user, longGroup, "components[0] name")
        expectTooLarge(user, payload(user.email, listOf(Node(id = "a", name = uniqueName(), version = "1".repeat(129), generatePurl = false))), "components[0].version")
        expectTooLarge(user, payload(user.email, listOf(Node(id = "a", name = uniqueName(), purl = "pkg:" + "e".repeat(33) + "/x@1"))), "components[0] ecosystem")
    }

    @Test
    fun `oversized refs, purls and locations are rejected with 413`() {
        val user = newUser()
        expectTooLarge(user, payload(user.email, listOf(Node(id = "r".repeat(2049), name = uniqueName()))), "components[0].bom-ref")
        expectTooLarge(user, payload(user.email, listOf(Node(id = "a", name = uniqueName(), purl = "pkg:npm/" + "p".repeat(2041)))), "components[0].purl")
        expectTooLarge(user, payload(user.email, listOf(Node(id = "a", name = uniqueName(), location = "l".repeat(4097)))), "location")
        expectTooLarge(user, payload(user.email, listOf(Node(id = "a", name = uniqueName(), dependsOn = listOf("d".repeat(2049))))), "dependencies[1].dependsOn")
    }

    @Test
    fun `oversized repository, branch, commit and root name are rejected with 413`() {
        val user = newUser()
        val nodes = listOf(Node(id = "a", name = uniqueName()))

        expectTooLarge(user, payload(user.email, nodes, remoteUrl = "https://github.com/" + "a".repeat(600)), "repository")
        expectTooLarge(user, payload(user.email, nodes, branch = "b".repeat(513)), "branch")
        expectTooLarge(user, payload(user.email, nodes, commit = "c".repeat(65)), "commit")
        expectTooLarge(user, payload(user.email, nodes, branch = null), params = mapOf("branch" to "b".repeat(513)), field = "branch")
        val longRootName = edit(payload(user.email, nodes)) { tree ->
            (tree.metadataObject()["component"] as ObjectNode).put("name", "n".repeat(513))
        }
        expectTooLarge(user, longRootName, "metadata.component.name")
    }

    private fun expectTooLarge(user: TestUser, body: String, params: Map<String, String>, field: String) {
        postScan(user.token, body, params).andExpect {
            status { isContentTooLarge() }
            jsonPath("$.message") { value(containsString(field)) }
        }
    }

    @Test
    fun `oversized tool name or version and author email are rejected with 413`() {
        val user = newUser()
        val base = payload(user.email, listOf(Node(id = "a", name = uniqueName())))
        val longTool = edit(base) { tree ->
            val tool = (tree.metadataObject()["tools"]["components"] as ArrayNode)[0] as ObjectNode
            tool.put("version", "v".repeat(65))
        }
        expectTooLarge(user, longTool, "metadata.tools version")

        val longName = edit(base) { tree ->
            val tool = (tree.metadataObject()["tools"]["components"] as ArrayNode)[0] as ObjectNode
            tool.put("name", "t".repeat(65))
        }
        expectTooLarge(user, longName, "metadata.tools name")

        expectTooLarge(user, payload("a".repeat(250) + "@example.com", listOf(Node(id = "a", name = uniqueName()))), "email")
    }

    @Test
    fun `too many dependsOn entries or dependency entries are rejected with 413`() {
        val user = newUser()
        val wideEntry = payload(user.email, listOf(Node(id = "a", name = uniqueName(), dependsOn = (0..10_000).map { "d$it" })))
        expectTooLarge(user, wideEntry, "dependencies[1].dependsOn has more than 10000")

        val manyEntries = edit(payload(user.email, listOf(Node(id = "a", name = uniqueName())))) { tree ->
            val dependencies = tree["dependencies"] as ArrayNode
            repeat(50_001) { index -> dependencies.addObject().put("ref", "x$index") }
        }
        expectTooLarge(user, manyEntries, "dependencies has more than 50001")
    }

    @Test
    fun `values at every length limit in four-byte characters are stored without hitting index size limits`() {
        val user = newUser()
        val name = fourByteString(400)
        val version = fourByteString(128)
        val remoteUrl = "https://github.com/" + fourByteString(512 - "https://github.com/".length)
        val branch = fourByteString(512)
        val location = fourByteString(4096)
        val body = payload(
            user.email,
            listOf(Node(id = fourByteString(2048), name = name, version = version, ecosystem = "PyPI", generatePurl = false, location = location)),
            remoteUrl = remoteUrl,
            branch = branch,
        )

        postScan(user.token, body).andExpect { status { isAccepted() } }

        val stored = jdbc.sql("SELECT count(*) FROM component WHERE type = 'library' AND ecosystem = 'unknown' AND full_name = :name AND version = :version")
            .param("name", name).param("version", version)
            .query(Int::class.javaObjectType)
            .single()
        assertEquals(1, stored)
        branchId(repositoryId(user.id, RemoteUrlNormalizer.normalize(remoteUrl)), branch)
    }

    @Test
    fun `a NUL character in a stored string is rejected with 400`() {
        val user = newUser()

        postScan(user.token, payload(user.email, listOf(Node(id = "a", name = "bad\u0000name")))).andExpect {
            status { isBadRequest() }
            jsonPath("$.error") { value("invalid_payload") }
            jsonPath("$.message") { value(containsString("NUL")) }
        }
        postScan(user.token, payload(user.email, listOf(Node(id = "a", name = uniqueName())), branch = "main\u0000")).andExpect {
            status { isBadRequest() }
            jsonPath("$.message") { value(containsString("NUL")) }
        }
    }
}
