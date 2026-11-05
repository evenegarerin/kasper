package de.progeek.kasper.repo

import de.progeek.kasper.ingest.ScanTestSupport
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.containsInAnyOrder
import org.hamcrest.Matchers.equalTo
import org.hamcrest.Matchers.hasSize
import org.hamcrest.Matchers.matchesPattern
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import java.time.LocalDate

class RepoIntegrationTest : ScanTestSupport() {

    private fun seedAdvisory(technologyId: Long, id: String, url: String? = null, severity: String? = null) {
        jdbc.sql(
            """
            INSERT INTO advisory (id, source, ecosystem, package, summary, severity, url, modified_at, raw)
            VALUES (:id, 'osv', 'npm', 'pkg', :summary, :severity, :url, now(), '{}'::jsonb)
            ON CONFLICT (id) DO NOTHING
            """,
        )
            .param("id", id)
            .param("summary", "Summary of $id")
            .param("severity", severity)
            .param("url", url)
            .update()
        jdbc.sql("INSERT INTO technology_advisory (technology_id, advisory_id) VALUES (:t, :a)")
            .param("t", technologyId)
            .param("a", id)
            .update()
    }

    private fun seedEol(technologyId: Long, isEol: Boolean, eolDate: LocalDate?) {
        jdbc.sql(
            """
            INSERT INTO technology_eol (technology_id, product, cycle, eol_date, is_eol, checked_at)
            VALUES (:t, 'nodejs', '16', :eolDate, :isEol, now())
            """,
        )
            .param("t", technologyId)
            .param("eolDate", eolDate)
            .param("isEol", isEol)
            .update()
    }

    @Test
    fun `list, detail and technologies with findings`() {
        val user = newUser()
        val (vuln, old, fine, transitive) = List(4) { uniqueName() }
        val runtime = uniqueName("runtime")
        ingest(
            user,
            payload(
                user.email,
                listOf(
                    Node("1", vuln, direct = true, dependsOn = listOf("2")),
                    Node("2", transitive, version = null),
                    Node("3", fine, direct = true),
                    Node("4", runtime, kind = "runtime", ecosystem = "runtime", version = "16"),
                ),
                commit = "main-commit",
            ),
        )
        ingest(user, payload(user.email, listOf(Node("1", old)), branch = "feature/x", commit = "feature-commit"))

        val vulnId = technologyId(vuln)
        val transitiveId = technologyId(transitive, version = "")
        val runtimeId = technologyId(runtime, version = "16")
        seedAdvisory(vulnId, "GHSA-${uniqueName()}", severity = "HIGH")
        seedAdvisory(vulnId, "OSV-${uniqueName()}", url = "https://example.com/adv")
        seedAdvisory(transitiveId, "GHSA-${uniqueName()}")
        seedEol(runtimeId, isEol = true, eolDate = LocalDate.of(2023, 9, 11))
        seedEol(technologyId(fine), isEol = false, eolDate = null)
        seedEol(technologyId(old), isEol = true, eolDate = null)

        val repositoryId = repositoryId(user.id)
        val mainId = branchId(repositoryId, "main")
        val featureId = branchId(repositoryId, "feature/x")

        mockMvc.get("/api/repos") { session = user.session }.andExpect {
            status { isOk() }
            jsonPath("$", hasSize<Any>(1))
            jsonPath("$[0].id") { value(repositoryId) }
            jsonPath("$[0].remoteUrl") { value("git@github.com:acme/shop.git") }
            jsonPath("$[0].displayName") { value("acme/shop") }
            jsonPath("$[0].defaultBranch") { value("main") }
            jsonPath("$[0].branchCount") { value(2) }
            jsonPath("$[0].lastScanAt") { value(matchesPattern("\\d{4}-\\d{2}-\\d{2}T.*Z")) }
            // Findings of the default branch (main), not of feature/x.
            jsonPath("$[0].findings.vulnerable") { value(2) }
            jsonPath("$[0].findings.eol") { value(1) }
        }

        mockMvc.get("/api/repos/$repositoryId") { session = user.session }.andExpect {
            status { isOk() }
            jsonPath("$.id") { value(repositoryId) }
            jsonPath("$.displayName") { value("acme/shop") }
            jsonPath("$.defaultBranch") { value("main") }
            jsonPath("$.branches", hasSize<Any>(2))
            // Most recently scanned first.
            jsonPath("$.branches[0].id") { value(featureId) }
            jsonPath("$.branches[0].name") { value("feature/x") }
            jsonPath("$.branches[0].lastCommit") { value("feature-commit") }
            jsonPath("$.branches[0].findings.vulnerable") { value(0) }
            jsonPath("$.branches[0].findings.eol") { value(1) }
            jsonPath("$.branches[1].id") { value(mainId) }
            jsonPath("$.branches[1].lastCommit") { value("main-commit") }
            jsonPath("$.branches[1].lastScanAt") { isString() }
            jsonPath("$.branches[1].findings.vulnerable") { value(2) }
            jsonPath("$.branches[1].findings.eol") { value(1) }
        }

        mockMvc.get("/api/repos/$repositoryId/branches/$mainId/technologies") { session = user.session }.andExpect {
            status { isOk() }
            jsonPath("$.nodes", hasSize<Any>(4))
            jsonPath("$.edges", hasSize<Any>(1))
            jsonPath("$.edges[0].parent") { value(vulnId) }
            jsonPath("$.edges[0].child") { value(transitiveId) }

            jsonPath("$.nodes[?(@.id == $vulnId)].direct") { value(true) }
            jsonPath("$.nodes[?(@.id == $vulnId)].version") { value("1.0.0") }
            jsonPath("$.nodes[?(@.id == $vulnId)].kind") { value("package") }
            jsonPath("$.nodes[?(@.id == $vulnId)].ecosystem") { value("npm") }
            jsonPath("$.nodes[?(@.id == $vulnId)].advisories[*].url") {
                value(containsInAnyOrder(matchesPattern("https://osv\\.dev/vulnerability/GHSA-.*"), equalTo("https://example.com/adv")))
            }
            jsonPath("$.nodes[?(@.id == $vulnId)].advisories[*].severity") { value(containsInAnyOrder("HIGH", null)) }
            jsonPath("$.nodes[?(@.id == $vulnId)].eol") { value(containsInAnyOrder(nullValue())) }

            jsonPath("$.nodes[?(@.id == $transitiveId)].version") { value(containsInAnyOrder(nullValue())) }
            jsonPath("$.nodes[?(@.id == $transitiveId)].direct") { value(false) }
            jsonPath("$.nodes[?(@.id == $transitiveId)].purl") { value(containsInAnyOrder(nullValue())) }

            jsonPath("$.nodes[?(@.id == $runtimeId)].eol.isEol") { value(true) }
            jsonPath("$.nodes[?(@.id == $runtimeId)].eol.eolDate") { value("2023-09-11") }
            jsonPath("$.nodes[?(@.id == $runtimeId)].eol.product") { value("nodejs") }
            jsonPath("$.nodes[?(@.id == $runtimeId)].eol.cycle") { value("16") }
            jsonPath("$.nodes[?(@.id == $runtimeId)].advisories", hasSize<Any>(1)) // one (empty) array matched
        }
    }

    @Test
    fun `default branch falls back to master, then to the most recently scanned branch`() {
        val user = newUser()
        val nodes = listOf(Node("1", uniqueName()))
        ingest(user, payload(user.email, nodes, remoteUrl = "https://git.example.com/a/one.git", branch = "dev"))
        ingest(user, payload(user.email, nodes, remoteUrl = "https://git.example.com/a/one.git", branch = "master"))
        ingest(user, payload(user.email, nodes, remoteUrl = "https://git.example.com/a/one.git", branch = "later"))
        ingest(user, payload(user.email, nodes, remoteUrl = "https://git.example.com/a/two.git", branch = "older"))
        ingest(user, payload(user.email, nodes, remoteUrl = "https://git.example.com/a/two.git", branch = "newer"))

        // Sorted by lastScanAt desc: two (scanned last), then one.
        mockMvc.get("/api/repos") { session = user.session }.andExpect {
            jsonPath("$", hasSize<Any>(2))
            jsonPath("$[0].displayName") { value("a/two") }
            jsonPath("$[0].defaultBranch") { value("newer") }
            jsonPath("$[1].displayName") { value("a/one") }
            jsonPath("$[1].defaultBranch") { value("master") }
            jsonPath("$[1].branchCount") { value(3) }
        }
        val one = repositoryId(user.id, "git.example.com/a/one")
        mockMvc.get("/api/repos/$one") { session = user.session }.andExpect {
            jsonPath("$.defaultBranch") { value("master") }
            jsonPath("$.branches[*].name") { value(contains("later", "master", "dev")) }
        }
    }

    @Test
    fun `another user's repositories and branches are not found`() {
        val owner = newUser()
        val other = newUser()
        ingest(owner, payload(owner.email, listOf(Node("1", uniqueName()))))
        val repositoryId = repositoryId(owner.id)
        val branchId = branchId(repositoryId, "main")

        mockMvc.get("/api/repos") { session = other.session }.andExpect { jsonPath("$", hasSize<Any>(0)) }
        listOf(
            "/api/repos/$repositoryId",
            "/api/repos/$repositoryId/branches/$branchId/technologies",
        ).forEach { path ->
            mockMvc.get(path) { session = other.session }.andExpect {
                status { isNotFound() }
                jsonPath("$.error") { value("not_found") }
            }
        }
        listOf("/api/repos/$repositoryId/branches/$branchId", "/api/repos/$repositoryId").forEach { path ->
            mockMvc.delete(path) {
                session = other.session
                withCsrf()
            }.andExpect {
                status { isNotFound() }
                jsonPath("$.error") { value("not_found") }
            }
        }
        // A branch id combined with a repository id it doesn't belong to.
        ingest(other, payload(other.email, listOf(Node("1", uniqueName()))))
        val otherRepositoryId = repositoryId(other.id)
        mockMvc.get("/api/repos/$otherRepositoryId/branches/$branchId/technologies") { session = other.session }
            .andExpect { status { isNotFound() } }
        mockMvc.get("/api/repos/999999999999") { session = other.session }.andExpect { status { isNotFound() } }
        mockMvc.get("/api/repos/not-a-number") { session = other.session }.andExpect { status { isNotFound() } }

        // Nothing was deleted.
        mockMvc.get("/api/repos/$repositoryId") { session = owner.session }.andExpect {
            status { isOk() }
            jsonPath("$.branches", hasSize<Any>(1))
        }
    }

    @Test
    fun `deleting branches keeps the repository, deleting the repository removes everything`() {
        val user = newUser()
        val nodes = listOf(Node("1", uniqueName()))
        ingest(user, payload(user.email, nodes, branch = "main"))
        ingest(user, payload(user.email, nodes, branch = "feature"))
        val repositoryId = repositoryId(user.id)
        val mainId = branchId(repositoryId, "main")
        val featureId = branchId(repositoryId, "feature")

        mockMvc.delete("/api/repos/$repositoryId/branches/$featureId") {
            session = user.session
            withCsrf()
        }.andExpect { status { isNoContent() } }
        mockMvc.get("/api/repos/$repositoryId") { session = user.session }.andExpect {
            jsonPath("$.branches[*].name") { value(contains("main")) }
        }
        mockMvc.get("/api/repos/$repositoryId/branches/$featureId/technologies") { session = user.session }
            .andExpect { status { isNotFound() } }

        // Removing the last branch keeps the repository.
        mockMvc.delete("/api/repos/$repositoryId/branches/$mainId") {
            session = user.session
            withCsrf()
        }.andExpect { status { isNoContent() } }
        mockMvc.get("/api/repos") { session = user.session }.andExpect {
            jsonPath("$", hasSize<Any>(1))
            jsonPath("$[0].branchCount") { value(0) }
            jsonPath("$[0].defaultBranch") { value(nullValue()) }
            jsonPath("$[0].lastScanAt") { value(nullValue()) }
            jsonPath("$[0].findings.vulnerable") { value(0) }
        }
        mockMvc.get("/api/repos/$repositoryId") { session = user.session }.andExpect {
            status { isOk() }
            jsonPath("$.defaultBranch") { value(nullValue()) }
            jsonPath("$.branches", hasSize<Any>(0))
        }

        ingest(user, payload(user.email, nodes, branch = "main"))
        mockMvc.delete("/api/repos/$repositoryId") {
            session = user.session
            withCsrf()
        }.andExpect { status { isNoContent() } }
        mockMvc.get("/api/repos/$repositoryId") { session = user.session }.andExpect { status { isNotFound() } }
        mockMvc.get("/api/repos") { session = user.session }.andExpect { jsonPath("$", hasSize<Any>(0)) }
        val leftovers = jdbc.sql("SELECT count(*) FROM branch WHERE repository_id = :id").param("id", repositoryId)
            .query(Int::class.javaObjectType).single()
        kotlin.test.assertEquals(0, leftovers)
    }

    @Test
    fun `the repo API requires a session`() {
        mockMvc.get("/api/repos").andExpect {
            status { isUnauthorized() }
            jsonPath("$.error") { value("unauthorized") }
        }
    }
}
