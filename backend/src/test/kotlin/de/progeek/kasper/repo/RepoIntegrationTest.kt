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
        jdbc.sql("INSERT INTO component_advisory (component_id, advisory_id) VALUES (:t, :a)")
            .param("t", technologyId)
            .param("a", id)
            .update()
    }

    private fun seedEol(technologyId: Long, isEol: Boolean, eolDate: LocalDate?) {
        jdbc.sql(
            """
            INSERT INTO component_eol (component_id, product, cycle, eol_date, is_eol, checked_at)
            VALUES (:t, 'nodejs', '16', :eolDate, :isEol, now())
            """,
        )
            .param("t", technologyId)
            .param("eolDate", eolDate)
            .param("isEol", isEol)
            .update()
    }

    @Test
    fun `list, detail and components with findings`() {
        val user = newUser()
        val (old, fine, transitive) = List(3) { uniqueName() }
        val vulnScope = "@" + uniqueName("scope")
        val vulnShortName = uniqueName("core")
        val vuln = "$vulnScope/$vulnShortName"
        val vulnPurl = "pkg:npm/%40${vulnScope.drop(1)}/$vulnShortName@1.0.0"
        val runtime = uniqueName("runtime")
        ingest(
            user,
            payload(
                user.email,
                listOf(
                    Node("1", vuln, direct = true, dependsOn = listOf("3", "2"), purl = vulnPurl),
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
            jsonPath("$[0].findings.vulnerable") { value(2) }
            jsonPath("$[0].findings.eol") { value(1) }
        }

        mockMvc.get("/api/repos/$repositoryId") { session = user.session }.andExpect {
            status { isOk() }
            jsonPath("$.id") { value(repositoryId) }
            jsonPath("$.displayName") { value("acme/shop") }
            jsonPath("$.defaultBranch") { value("main") }
            jsonPath("$.branches", hasSize<Any>(2))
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

        val fineId = technologyId(fine)
        mockMvc.get("/api/repos/$repositoryId/branches/$mainId/components") { session = user.session }.andExpect {
            status { isOk() }
            jsonPath("$.components", hasSize<Any>(4))
            jsonPath("$.dependencies", hasSize<Any>(1))
            jsonPath("$.dependencies[0].ref") { value(vulnId) }
            jsonPath("$.dependencies[0].dependsOn") { value(contains(*listOf(fineId, transitiveId).sorted().map { equalTo(it.toInt()) }.toTypedArray())) }

            jsonPath("$.components[?(@.id == $vulnId)].type") { value(contains("library")) }
            jsonPath("$.components[?(@.id == $vulnId)].group") { value(contains(vulnScope)) }
            jsonPath("$.components[?(@.id == $vulnId)].name") { value(contains(vulnShortName)) }
            jsonPath("$.components[?(@.id == $vulnId)].fullName") { value(contains(vuln)) }
            jsonPath("$.components[?(@.id == $vulnId)].direct") { value(true) }
            jsonPath("$.components[?(@.id == $vulnId)].version") { value("1.0.0") }
            jsonPath("$.components[?(@.id == $vulnId)].purl") { value(contains(vulnPurl)) }
            jsonPath("$.components[?(@.id == $vulnId)].ecosystem") { value("npm") }
            jsonPath("$.components[?(@.id == $vulnId)].location") { value(containsInAnyOrder(nullValue())) }
            jsonPath("$.components[?(@.id == $vulnId)].advisories[*].url") {
                value(containsInAnyOrder(matchesPattern("https://osv\\.dev/vulnerability/GHSA-.*"), equalTo("https://example.com/adv")))
            }
            jsonPath("$.components[?(@.id == $vulnId)].advisories[*].severity") { value(containsInAnyOrder("HIGH", null)) }
            jsonPath("$.components[?(@.id == $vulnId)].eol") { value(containsInAnyOrder(nullValue())) }

            jsonPath("$.components[?(@.id == $transitiveId)].group") { value(containsInAnyOrder(nullValue())) }
            jsonPath("$.components[?(@.id == $transitiveId)].name") { value(contains(transitive)) }
            jsonPath("$.components[?(@.id == $transitiveId)].fullName") { value(contains(transitive)) }
            jsonPath("$.components[?(@.id == $transitiveId)].version") { value(containsInAnyOrder(nullValue())) }
            jsonPath("$.components[?(@.id == $transitiveId)].direct") { value(false) }
            jsonPath("$.components[?(@.id == $transitiveId)].purl") { value(contains("pkg:npm/$transitive")) }

            jsonPath("$.components[?(@.id == $runtimeId)].type") { value(contains("platform")) }
            jsonPath("$.components[?(@.id == $runtimeId)].ecosystem") { value(contains("runtime")) }
            jsonPath("$.components[?(@.id == $runtimeId)].eol.isEol") { value(true) }
            jsonPath("$.components[?(@.id == $runtimeId)].eol.eolDate") { value("2023-09-11") }
            jsonPath("$.components[?(@.id == $runtimeId)].eol.product") { value("nodejs") }
            jsonPath("$.components[?(@.id == $runtimeId)].eol.cycle") { value("16") }
            jsonPath("$.components[?(@.id == $runtimeId)].advisories", hasSize<Any>(1))
        }
        mockMvc.get("/api/repos/$repositoryId/branches/$mainId/technologies") { session = user.session }
            .andExpect { status { isNotFound() } }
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
            "/api/repos/$repositoryId/branches/$branchId/components",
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
        ingest(other, payload(other.email, listOf(Node("1", uniqueName()))))
        val otherRepositoryId = repositoryId(other.id)
        mockMvc.get("/api/repos/$otherRepositoryId/branches/$branchId/components") { session = other.session }
            .andExpect { status { isNotFound() } }
        mockMvc.get("/api/repos/999999999999") { session = other.session }.andExpect { status { isNotFound() } }
        mockMvc.get("/api/repos/not-a-number") { session = other.session }.andExpect { status { isNotFound() } }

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
        mockMvc.get("/api/repos/$repositoryId/branches/$featureId/components") { session = user.session }
            .andExpect { status { isNotFound() } }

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
