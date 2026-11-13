package de.progeek.kasper.ingest

import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.context.event.ApplicationEvents
import org.springframework.test.context.event.RecordApplicationEvents
import org.springframework.test.web.servlet.post
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RecordApplicationEvents
class ScanIngestIntegrationTest : ScanTestSupport() {

    @Autowired
    lateinit var events: ApplicationEvents

    private fun ingestedEvents(): List<ScanIngestedEvent> = events.stream(ScanIngestedEvent::class.java).toList()

    private fun branchTechnologies(branchId: Long): Map<Long, Boolean> =
        jdbc.sql("SELECT component_id, direct FROM branch_component WHERE branch_id = :branchId")
            .param("branchId", branchId)
            .query { rs, _ -> rs.getLong("component_id") to rs.getBoolean("direct") }
            .list()
            .toMap()

    private fun branchEdges(branchId: Long): Set<Pair<Long, Long>> =
        jdbc.sql("SELECT parent_component_id, child_component_id FROM branch_dependency WHERE branch_id = :branchId")
            .param("branchId", branchId)
            .query { rs, _ -> rs.getLong("parent_component_id") to rs.getLong("child_component_id") }
            .set()

    private fun countTechnologies(vararg names: String): Int =
        jdbc.sql("SELECT count(*) FROM component WHERE full_name IN (:names)")
            .param("names", names.toList())
            .query(Int::class.javaObjectType)
            .single()

    @Test
    fun `a hook BOM is stored as the branch's component graph`() {
        val user = newUser()

        postScan(user.token, validBasicPayload(user.email)).andExpect {
            status { isAccepted() }
            content { string("") }
        }

        val repositoryId = repositoryId(user.id, "github.com/acme/shop")
        val remoteUrl = jdbc.sql("SELECT remote_url FROM repository WHERE id = :id").param("id", repositoryId)
            .query(String::class.java).single()
        assertEquals("git@github.com:acme/shop.git", remoteUrl)
        val branchId = branchId(repositoryId, "main")
        val (lastCommit, lastScanAtSet) = jdbc.sql("SELECT last_commit, last_scan_at FROM branch WHERE id = :id")
            .param("id", branchId)
            .query { rs, _ -> rs.getString("last_commit") to (rs.getObject("last_scan_at") != null) }
            .single()
        assertEquals("3f2c1a9e8b7d6c5f4e3a2b1c0d9e8f7a6b5c4d3e", lastCommit)
        assertTrue(lastScanAtSet)

        val technologies = branchTechnologies(branchId)
        assertEquals(12, technologies.size)
        val express = technologyId("express", "4.18.2")
        val qs = technologyId("qs", "6.11.0")
        assertEquals(true, technologies[express])
        assertEquals(false, technologies[qs])
        assertEquals(false, technologies[technologyId("node", "18-alpine")])
        assertEquals(setOf(express to qs), branchEdges(branchId))

        val scan = jdbc.sql("SELECT id, commit, spec_version, scanner_version FROM scan WHERE branch_id = :branchId")
            .param("branchId", branchId)
            .query { rs, _ -> listOf(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4)) }
            .single()
        assertEquals(listOf("3f2c1a9e8b7d6c5f4e3a2b1c0d9e8f7a6b5c4d3e", "1.6", "hook-v1"), scan.drop(1))

        val event = ingestedEvents().single()
        assertEquals(scan[0], event.scanId)
        assertEquals(branchId, event.branchId)
        assertEquals(user.id, event.userId)
        assertTrue(technologies.keys.containsAll(event.newComponentIds))
    }

    @Test
    fun `re-ingesting a branch replaces its technologies and edges without duplicating technology rows`() {
        val user = newUser()
        val (a, b, c, d) = List(4) { uniqueName() }

        ingest(
            user,
            payload(
                user.email,
                listOf(Node("1", a, direct = true, dependsOn = listOf("2")), Node("2", b), Node("3", c)),
            ),
        )
        val first = ingestedEvents().single()
        assertEquals(listOf(a, b, c).map { technologyId(it) }.sorted(), first.newComponentIds)

        ingest(
            user,
            payload(
                user.email,
                listOf(Node("x", b), Node("y", c, dependsOn = listOf("z")), Node("z", d)),
                commit = "second",
            ),
        )
        val second = ingestedEvents().last()
        assertEquals(listOf(technologyId(d)), second.newComponentIds)
        assertEquals(first.branchId, second.branchId)
        assertTrue(second.scanId > first.scanId)

        val branchId = second.branchId
        assertEquals(setOf(b, c, d).map { technologyId(it) }.toSet(), branchTechnologies(branchId).keys)
        assertEquals(setOf(technologyId(c) to technologyId(d)), branchEdges(branchId))
        assertEquals(4, countTechnologies(a, b, c, d))

        ingest(user, payload(user.email, listOf(Node("x", b), Node("y", c, dependsOn = listOf("z")), Node("z", d))))
        assertEquals(emptyList(), ingestedEvents().last().newComponentIds)
        assertEquals(4, countTechnologies(a, b, c, d))
        val scans = jdbc.sql("SELECT count(*) FROM scan WHERE branch_id = :branchId").param("branchId", branchId)
            .query(Int::class.javaObjectType).single()
        assertEquals(3, scans)
    }

    @Test
    fun `PHP, Ruby, dotnet and Rust packages are stored with their OSV ecosystem names and purls`() {
        val user = newUser()
        val suffix = uniqueName("p").removePrefix("p-")
        val nodes = listOf(
            Pair(Node("cargo", "acme_crate_$suffix", version = "0.4.1", ecosystem = "crates.io"), "pkg:cargo/acme_crate_$suffix@0.4.1"),
            Pair(Node("composer", "acme/http-$suffix", version = "2.0.3", ecosystem = "Packagist"), "pkg:composer/acme/http-$suffix@2.0.3"),
            Pair(Node("gem", "acme-gem-$suffix", version = "7.1.3", ecosystem = "RubyGems"), "pkg:gem/acme-gem-$suffix@7.1.3"),
            Pair(Node("nuget", "Acme.Json.$suffix", version = "13.0.1", ecosystem = "NuGet"), "pkg:nuget/Acme.Json.$suffix@13.0.1"),
        )

        ingest(user, payload(user.email, nodes.map { (node, purl) -> node.copy(purl = purl) }))

        val stored = jdbc.sql("SELECT ecosystem, full_name, version, purl, type, group_name, name FROM component WHERE full_name LIKE :pattern")
            .param("pattern", "%$suffix")
            .query { rs, _ ->
                listOf(
                    rs.getString("ecosystem"), rs.getString("full_name"), rs.getString("version"), rs.getString("purl"),
                    rs.getString("type"), rs.getString("group_name"), rs.getString("name"),
                )
            }
            .list()
        val splitNames = mapOf("composer" to ("acme" to "http-$suffix"))
        assertEquals(
            nodes.map { (node, purl) ->
                val (group, name) = splitNames[node.id] ?: (null to node.name)
                listOf(node.ecosystem, node.name, node.version, purl, "library", group, name)
            }.toSet(),
            stored.toSet(),
        )
        assertEquals(4, ingestedEvents().single().newComponentIds.size)
    }

    @Test
    fun `a second user ingesting the same packages reuses the global technology rows`() {
        val alice = newUser()
        val bob = newUser()
        val (a, b) = List(2) { uniqueName() }
        val nodes = listOf(Node("1", a, dependsOn = listOf("2")), Node("2", b, version = null))

        ingest(alice, payload(alice.email, nodes))
        ingest(bob, payload(bob.email, nodes, remoteUrl = "https://github.com/bob/other.git"))

        val (aliceEvent, bobEvent) = ingestedEvents()
        assertEquals(listOf(technologyId(a), technologyId(b, version = "")).sorted(), aliceEvent.newComponentIds)
        assertEquals(emptyList(), bobEvent.newComponentIds)
        assertEquals(bob.id, bobEvent.userId)
        assertEquals(branchTechnologies(aliceEvent.branchId).keys, branchTechnologies(bobEvent.branchId).keys)
        assertEquals(2, countTechnologies(a, b))
        repositoryId(bob.id, "github.com/bob/other")
    }

    @Test
    fun `nodes mapping to the same technology are merged and self edges are skipped`() {
        val user = newUser()
        val (a, b) = List(2) { uniqueName() }

        ingest(
            user,
            payload(
                user.email,
                listOf(
                    Node("lock1", a, direct = false, dependsOn = listOf("lock2", "b1")),
                    Node("lock2", a, direct = true, dependsOn = listOf("b2")),
                    Node("b1", b),
                    Node("b2", b),
                ),
            ),
        )

        val event = ingestedEvents().single()
        val idA = technologyId(a)
        val idB = technologyId(b)
        assertEquals(mapOf(idA to true, idB to false), branchTechnologies(event.branchId))
        assertEquals(setOf(idA to idB), branchEdges(event.branchId))
        assertEquals(listOf(idA, idB).sorted(), event.newComponentIds)
    }

    @Test
    fun `a payload with thousands of nodes is ingested`() {
        val user = newUser()
        val prefix = uniqueName("bulk")
        val nodes = List(5_000) { i ->
            Node("n$i", "$prefix-$i", dependsOn = if (i > 0) listOf("n${i - 1}") else emptyList())
        }

        ingest(user, payload(user.email, nodes))

        val event = ingestedEvents().single()
        assertEquals(5_000, event.newComponentIds.size)
        assertEquals(5_000, branchTechnologies(event.branchId).size)
        assertEquals(4_999, branchEdges(event.branchId).size)
    }

    @Test
    fun `remote url credentials are not stored`() {
        val user = newUser()
        ingest(
            user,
            payload(
                user.email,
                listOf(Node("1", uniqueName())),
                remoteUrl = "https://x-access-token:ghp_secret@GitHub.com/acme/private.git",
            ),
        )
        val repositoryId = repositoryId(user.id, "github.com/acme/private")
        val remoteUrl = jdbc.sql("SELECT remote_url FROM repository WHERE id = :id").param("id", repositoryId)
            .query(String::class.java).single()
        assertEquals("https://GitHub.com/acme/private.git", remoteUrl)
    }

    @Test
    fun `missing, malformed or unknown tokens are rejected with 401`() {
        val user = newUser()
        val body = validBasicPayload(user.email)

        postScan(null, body).andExpect {
            status { isUnauthorized() }
            jsonPath("$.error") { value("invalid_token") }
        }
        mockMvc.post("/api/v1/scans") {
            header("Authorization", "Basic ${user.token}")
            contentType = MediaType.APPLICATION_JSON
            content = body
        }.andExpect {
            status { isUnauthorized() }
            jsonPath("$.error") { value("invalid_token") }
        }
        postScan("not-a-kasper-token", body).andExpect { status { isUnauthorized() } }
        postScan("kspr_unknown", body).andExpect {
            status { isUnauthorized() }
            jsonPath("$.error") { value("invalid_token") }
        }
        assertTrue(ingestedEvents().isEmpty())
    }

    @Test
    fun `an author email that is not verified on the account is rejected with 403`() {
        val user = newUser()
        val other = newUser()

        postScan(user.token, validBasicPayload(other.email)).andExpect {
            status { isForbidden() }
            jsonPath("$.error") { value("email_not_verified") }
        }
        postScan(user.token, validBasicPayload("nobody@example.com")).andExpect { status { isForbidden() } }
        assertTrue(ingestedEvents().isEmpty())
    }

    @Test
    fun `invalid payloads are rejected with 400`() {
        val user = newUser()

        val wrongType = validBasicPayload(user.email).replace("\"type\":\"library\"", "\"type\":\"librarian\"")
        postScan(user.token, wrongType).andExpect {
            status { isBadRequest() }
            jsonPath("$.error") { value("invalid_payload") }
            jsonPath("$.message") { value(containsString("components")) }
        }
        postScan(user.token, payload(user.email, listOf(Node("1", "a"), Node("1", "b")))).andExpect {
            status { isBadRequest() }
            jsonPath("$.message") { value(containsString("Duplicate bom-ref")) }
        }
        listOf("1.3", "1.8").forEach { specVersion ->
            postScan(user.token, validBasicPayload(user.email).replace("\"specVersion\":\"1.6\"", "\"specVersion\":\"$specVersion\""))
                .andExpect {
                    status { isBadRequest() }
                    jsonPath("$.error") { value("invalid_payload") }
                    jsonPath("$.message") { value(containsString("specVersion")) }
                }
        }
        postScan(user.token, validBasicPayload(user.email).replace("\"bomFormat\":\"CycloneDX\"", "\"bomFormat\":\"SPDX\""))
            .andExpect {
                status { isBadRequest() }
                jsonPath("$.message") { value(containsString("bomFormat")) }
            }
        postScan(user.token, payload(user.email, listOf(Node("1", uniqueName())), remoteUrl = "https://")).andExpect {
            status { isBadRequest() }
            jsonPath("$.error") { value("invalid_payload") }
        }
        postScan(user.token, """{"bomFormat":""").andExpect {
            status { isBadRequest() }
            jsonPath("$.error") { value("invalid_payload") }
        }
        assertTrue(ingestedEvents().isEmpty())
    }

    @Test
    fun `payloads over the size limit are rejected with 413`() {
        val user = newUser()
        val padding = "x".repeat(5 * 1024 * 1024)
        val body = validBasicPayload(user.email).replaceFirst("{", """{"padding":"$padding",""")

        postScan(user.token, body).andExpect {
            status { isContentTooLarge() }
            jsonPath("$.error") { value("payload_too_large") }
        }
    }

    @Test
    fun `more than the per-minute limit of scans per token is rejected with 429`() {
        val user = newUser()
        repeat(30) {
            postScan(user.token, "{}").andExpect { status { isBadRequest() } }
        }
        postScan(user.token, validBasicPayload(user.email)).andExpect {
            status { isTooManyRequests() }
            jsonPath("$.error") { value("rate_limited") }
            header { exists("Retry-After") }
        }
        val other = newUser()
        postScan(other.token, validBasicPayload(other.email)).andExpect { status { isAccepted() } }
    }
}
