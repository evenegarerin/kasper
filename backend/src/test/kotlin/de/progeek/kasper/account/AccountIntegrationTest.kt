package de.progeek.kasper.account

import de.progeek.kasper.ingest.CycloneDxSchemas
import de.progeek.kasper.matching.TechnologyGraphTest
import de.progeek.kasper.notification.HookUpdatePayload
import de.progeek.kasper.notification.NotificationKind
import de.progeek.kasper.notification.NotificationMode
import de.progeek.kasper.notification.NotificationOutbox
import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import tools.jackson.databind.JsonNode
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AccountIntegrationTest : TechnologyGraphTest() {

    @Autowired
    lateinit var outbox: NotificationOutbox

    private fun currentUserId(session: MockHttpSession): Long =
        jsonMapper.readTree(mockMvc.get("/api/me") { this.session = session }.andReturn().response.contentAsString)["id"].asLong()

    private fun deleteAccount(session: MockHttpSession, body: String) =
        mockMvc.delete("/api/me") {
            this.session = session
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = body
        }

    private fun createApiToken(session: MockHttpSession, name: String): String {
        val response = mockMvc.post("/api/tokens") {
            this.session = session
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"name":"$name"}"""
        }.andExpect { status { isCreated() } }.andReturn().response.contentAsString
        return jsonMapper.readTree(response)["token"].asString()
    }

    private fun countOwnedRows(userId: Long): Map<String, Int> {
        val queries = mapOf(
            "users" to "SELECT count(*) FROM users WHERE id = :u",
            "user_email" to "SELECT count(*) FROM user_email WHERE user_id = :u",
            "email_verification_token" to
                "SELECT count(*) FROM email_verification_token t JOIN user_email e ON e.id = t.user_email_id WHERE e.user_id = :u",
            "password_reset_token" to "SELECT count(*) FROM password_reset_token WHERE user_id = :u",
            "api_token" to "SELECT count(*) FROM api_token WHERE user_id = :u",
            "repository" to "SELECT count(*) FROM repository WHERE user_id = :u",
            "notification" to "SELECT count(*) FROM notification WHERE user_id = :u",
            "notification_setting" to "SELECT count(*) FROM notification_setting WHERE user_id = :u",
            "hook_update_notice" to "SELECT count(*) FROM hook_update_notice WHERE user_id = :u",
        )
        return queries.mapValues { (_, sql) -> jdbc.sql(sql).param("u", userId).query(Int::class.javaObjectType).single() }
    }

    private fun countBranchRows(branchId: Long): Map<String, Int> =
        listOf("branch" to "id", "branch_component" to "branch_id", "branch_dependency" to "branch_id", "scan" to "branch_id")
            .associate { (table, column) ->
                table to jdbc.sql("SELECT count(*) FROM $table WHERE $column = :b").param("b", branchId)
                    .query(Int::class.javaObjectType).single()
            }

    @Test
    fun `every foreign key to users cascades on delete`() {
        val rules = jdbc.sql(
            """
            SELECT tc.table_name, rc.delete_rule
            FROM information_schema.referential_constraints rc
            JOIN information_schema.table_constraints tc ON tc.constraint_name = rc.constraint_name
            JOIN information_schema.constraint_column_usage ccu ON ccu.constraint_name = rc.unique_constraint_name
            WHERE ccu.table_name = 'users'
            """,
        ).query { rs, _ -> rs.getString("table_name") to rs.getString("delete_rule") }.list()

        assertTrue(rules.isNotEmpty())
        assertTrue(rules.all { it.second == "CASCADE" }, rules.toString())
    }

    @Test
    fun `deleting the account with the correct password removes every owned row and ends the session`() {
        val email = uniqueEmail()
        val session = registerVerifiedAndLogin(email)
        val userId = currentUserId(session)
        createApiToken(session, "laptop")
        mockMvc.post("/api/me/emails") {
            this.session = session
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"${uniqueEmail()}"}"""
        }.andExpect { status { isCreated() } }
        mockMvc.post("/api/auth/password-reset/request") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email"}"""
        }
        val repositoryId = createRepository(userId)
        val branchId = createBranch(repositoryId)
        val parent = npm(unique("delete-parent"), "1.0.0")
        val child = npm(unique("delete-child"), "2.0.0")
        use(branchId, parent, child)
        jdbc.sql("INSERT INTO branch_dependency (branch_id, parent_component_id, child_component_id) VALUES (:b, :p, :c)")
            .param("b", branchId).param("p", parent).param("c", child).update()
        createScan(branchId)
        setMode(userId, null, NotificationMode.ON)
        setMode(userId, repositoryId, NotificationMode.OFF)
        outbox.enqueue(userId, NotificationKind.HOOK_UPDATE, HookUpdatePayload(2))
        jdbc.sql("INSERT INTO hook_update_notice (user_id, hook_version, created_at) VALUES (:u, 2, now())").param("u", userId).update()
        assertTrue(countOwnedRows(userId).values.all { it > 0 }, countOwnedRows(userId).toString())
        assertTrue(countBranchRows(branchId).values.all { it > 0 }, countBranchRows(branchId).toString())

        val result = deleteAccount(session, """{"password":"$PASSWORD"}""")
            .andExpect { status { isNoContent() } }
            .andReturn()

        assertEquals(countOwnedRows(userId).mapValues { 0 }, countOwnedRows(userId))
        assertEquals(countBranchRows(branchId).mapValues { 0 }, countBranchRows(branchId))
        assertEquals(
            2,
            jdbc.sql("SELECT count(*) FROM component WHERE id IN (:ids)").param("ids", listOf(parent, child))
                .query(Int::class.javaObjectType).single(),
            "global technology rows are shared and stay",
        )
        assertTrue(session.isInvalid, "the session is invalidated")
        val cleared = assertNotNull(result.response.getCookie("JSESSIONID"), "the session cookie is cleared")
        assertEquals(0, cleared.maxAge)
        mockMvc.get("/api/me") { this.session = session }.andExpect { status { isUnauthorized() } }
        mockMvc.post("/api/auth/login") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$email","password":"$PASSWORD"}"""
        }.andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `a wrong password is rejected with 403 and keeps the account`() {
        val session = registerVerifiedAndLogin()
        val userId = currentUserId(session)

        deleteAccount(session, """{"password":"not the password"}""").andExpect {
            status { isForbidden() }
            jsonPath("$.error") { value("invalid_password") }
            jsonPath("$.message") { isNotEmpty() }
        }

        assertEquals(1, countOwnedRows(userId).getValue("users"))
        assertFalse(session.isInvalid)
        mockMvc.get("/api/me") { this.session = session }.andExpect { status { isOk() } }
    }

    @Test
    fun `a missing or blank password fails validation`() {
        val session = registerVerifiedAndLogin()
        val userId = currentUserId(session)

        listOf("{}", """{"password":""}""", """{"password":"   "}""", """{"password":null}""").forEach { body ->
            deleteAccount(session, body).andExpect {
                status { isBadRequest() }
                jsonPath("$.error") { value("validation_failed") }
            }
        }
        assertEquals(1, countOwnedRows(userId).getValue("users"))
    }

    @Test
    fun `deleting requires a session and a CSRF token`() {
        mockMvc.delete("/api/me") {
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"password":"$PASSWORD"}"""
        }.andExpect { status { isUnauthorized() } }

        val session = registerVerifiedAndLogin()
        mockMvc.delete("/api/me") {
            this.session = session
            contentType = MediaType.APPLICATION_JSON
            content = """{"password":"$PASSWORD"}"""
        }.andExpect { status { isForbidden() } }
        assertEquals(1, countOwnedRows(currentUserId(session)).getValue("users"))
    }

    @Test
    fun `the export contains the user's own data and nothing secret or foreign`() {
        val email = uniqueEmail()
        val session = registerVerifiedAndLogin(email)
        val userId = currentUserId(session)
        val secondEmail = uniqueEmail()
        mockMvc.post("/api/me/emails") {
            this.session = session
            withCsrf()
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"$secondEmail"}"""
        }.andExpect { status { isCreated() } }
        val rawToken = createApiToken(session, "ci-runner")
        val repositoryUrl = "github.com/acme/${unique("export")}"
        val repositoryId = createRepository(userId, repositoryUrl)
        val branchId = createBranch(repositoryId, "main")
        jdbc.sql("UPDATE branch SET last_commit = 'cafebabe', last_scan_at = now() WHERE id = :b").param("b", branchId).update()
        val parentShortName = unique("export-parent")
        val parentName = "@acme/$parentShortName"
        val parent = npm(parentName, "1.2.3")
        val child = npm(unique("export-child"), "4.5.6")
        use(branchId, parent, child)
        jdbc.sql("UPDATE branch_component SET location = 'package.json' WHERE branch_id = :b AND component_id = :c")
            .param("b", branchId).param("c", child).update()
        jdbc.sql("INSERT INTO branch_dependency (branch_id, parent_component_id, child_component_id) VALUES (:b, :p, :c)")
            .param("b", branchId).param("p", parent).param("c", child).update()
        val scannedAt = Instant.parse("2026-10-01T12:00:00Z")
        createScan(branchId, "hook-v1", scannedAt)
        setMode(userId, null, NotificationMode.ON)
        setMode(userId, repositoryId, NotificationMode.OFF)

        val other = createUser()
        val otherRepoUrl = "github.com/other/${unique("secret-repo")}"
        val otherBranch = createBranch(createRepository(other.id, otherRepoUrl))
        val otherTechnology = npm(unique("foreign-package"), "9.9.9")
        use(otherBranch, otherTechnology)
        createScan(otherBranch, "hook-v1-foreign")

        val response = mockMvc.get("/api/me/export") { this.session = session }.andExpect {
            status { isOk() }
            content { contentTypeCompatibleWith(MediaType.APPLICATION_JSON) }
            header { string("Content-Disposition", "attachment; filename=\"kasper-export.json\"") }
        }.andReturn().response
        val body = response.contentAsString
        val export = jsonMapper.readTree(body)

        assertEquals(userId, export["account"]["id"].asLong())
        assertEquals("en", export["account"]["mailLanguage"].asString())
        assertTrue(export["account"]["createdAt"].isString)

        val emails = export["emails"].values().associate { n: JsonNode -> n["email"].asString() to n }
        assertEquals(setOf(email, secondEmail), emails.keys)
        assertTrue(emails.getValue(email)["verified"].asBoolean())
        assertTrue(emails.getValue(email)["primary"].asBoolean())
        assertFalse(emails.getValue(secondEmail)["verified"].asBoolean())

        val token = export["apiTokens"].values().single()
        assertEquals("ci-runner", token["name"].asString())
        assertEquals(setOf("id", "name", "createdAt", "lastUsedAt"), token.propertyNames().toSet())

        assertEquals("ON", export["notificationSettings"]["defaultMode"].asString())
        assertEquals(repositoryId, export["notificationSettings"]["repos"][0]["repositoryId"].asLong())
        assertEquals("OFF", export["notificationSettings"]["repos"][0]["mode"].asString())

        val repo = export["repos"].values().single()
        assertEquals(repositoryId, repo["id"].asLong())
        val branch = repo["branches"].values().single()
        assertEquals("main", branch["name"].asString())
        assertEquals("cafebabe", branch["lastCommit"].asString())
        assertTrue(branch["lastScanAt"].isString)
        assertEquals(setOf("id", "name", "lastCommit", "lastScanAt", "bom"), branch.propertyNames().toSet())
        val bom = branch["bom"]
        assertEquals(emptyList(), CycloneDxSchemas.validate(bom, "1.6").map { it.toString() })
        assertEquals("CycloneDX", bom["bomFormat"].asString())
        assertEquals("1.6", bom["specVersion"].asString())
        val root = bom["metadata"]["component"]
        assertEquals("kasper:repository", root["bom-ref"].asString())
        assertEquals("application", root["type"].asString())
        assertEquals(repositoryUrl.substringAfterLast('/'), root["name"].asString())
        assertEquals(listOf("vcs" to repositoryUrl), root["externalReferences"].values().map { n: JsonNode -> n["type"].asString() to n["url"].asString() })
        assertEquals(
            listOf("kasper:git:branch" to "main", "kasper:git:commit" to "cafebabe"),
            bom["metadata"]["properties"].values().map { n: JsonNode -> n["name"].asString() to n["value"].asString() },
        )
        assertTrue(bom["metadata"]["authors"] == null)

        val components = bom["components"].values().associateBy { n: JsonNode -> n["bom-ref"].asString() }
        val parentRef = "kasper:component:$parent"
        val childRef = "kasper:component:$child"
        assertEquals(setOf(parentRef, childRef), components.keys)
        val parentNode = components.getValue(parentRef)
        assertEquals("library", parentNode["type"].asString())
        assertEquals("@acme", parentNode["group"].asString())
        assertEquals(parentShortName, parentNode["name"].asString())
        assertEquals("1.2.3", parentNode["version"].asString())
        assertTrue(parentNode["purl"] == null)
        assertTrue(parentNode["evidence"] == null)
        assertEquals("package.json", components.getValue(childRef)["evidence"]["occurrences"][0]["location"].asString())

        val dependencies = bom["dependencies"].values().associate { n: JsonNode ->
            n["ref"].asString() to n.path("dependsOn").values().map { d: JsonNode -> d.asString() }
        }
        assertEquals(mapOf("kasper:repository" to listOf(parentRef, childRef), parentRef to listOf(childRef)), dependencies)

        val scan = export["scans"].values().single()
        assertEquals("abcdef0123456789", scan["commit"].asString())
        assertEquals("hook-v1", scan["scannerVersion"].asString())
        assertEquals(scannedAt, Instant.parse(scan["receivedAt"].asString()).atOffset(ZoneOffset.UTC).toInstant())

        listOf("password", "hash", "token_hash", "unsubscribe", rawToken, other.email, otherRepoUrl, "hook-v1-foreign", "foreign-package")
            .forEach { forbidden -> assertFalse(body.contains(forbidden, ignoreCase = true), "export must not contain $forbidden") }
    }

    @Test
    fun `the export requires a session`() {
        mockMvc.get("/api/me/export").andExpect {
            status { isUnauthorized() }
            content { string(containsString("unauthorized")) }
        }
    }
}
