package de.progeek.kasper.dev

import de.progeek.kasper.IntegrationTest
import de.progeek.kasper.ingest.ScanIngestService
import de.progeek.kasper.ingest.ScanPayloadParser
import de.progeek.kasper.repo.RepoService
import de.progeek.kasper.token.ApiTokenService
import de.progeek.kasper.user.UserService
import org.hamcrest.Matchers.hasSize
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.core.env.Environment
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.mock.env.MockEnvironment
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.get
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Runs with the `dev` profile on top of `test` (its own Spring context), so [DemoDataSeeder] seeds at startup.
 * The values are obviously fake and set as test properties, which outrank OS environment variables.
 */
@ActiveProfiles(DemoDataSeeder.DEV_PROFILE)
@TestPropertySource(
    properties = [
        "DEMO_USER_EMAIL=$DEMO_EMAIL",
        "DEMO_USER_PASSWORD=$DEMO_PASSWORD",
        "DEMO_API_TOKEN=$DEMO_TOKEN",
    ],
)
class DemoDataSeederIntegrationTest : IntegrationTest() {

    @Autowired lateinit var seeder: DemoDataSeeder

    @Autowired lateinit var environment: Environment

    @Autowired lateinit var userService: UserService

    @Autowired lateinit var passwordEncoder: PasswordEncoder

    @Autowired lateinit var apiTokenService: ApiTokenService

    @Autowired lateinit var repoService: RepoService

    @Autowired lateinit var scanIngestService: ScanIngestService

    @Autowired lateinit var scanPayloadParser: ScanPayloadParser

    @Autowired lateinit var jdbc: JdbcClient

    @Test
    fun `seeds a verified user, the demo token and a demo repository with two branches`() {
        val user = assertNotNull(userService.findEmail(DEMO_EMAIL))
        assertTrue(user.isPrimary)
        assertTrue(user.verified)

        val session = login(DEMO_EMAIL, DEMO_PASSWORD)
        mockMvc.get("/api/repos") { this.session = session }.andExpect {
            status { isOk() }
            jsonPath("$", hasSize<Any>(1))
            jsonPath("$[0].displayName") { value("kasper-demo/shop") }
            jsonPath("$[0].remoteUrl") { value("https://github.com/kasper-demo/shop.git") }
            jsonPath("$[0].branchCount") { value(2) }
        }

        assertEquals(user.userId, apiTokenService.authenticate(DEMO_TOKEN))
        assertEquals(listOf(DemoDataSeeder.TOKEN_NAME), apiTokenService.list(user.userId).map { it.name })

        val repo = repoService.list(user.userId).single()
        val detail = repoService.detail(user.userId, repo.id)
        assertEquals(setOf("main", "feature/upgrade-deps"), detail.branches.map { it.name }.toSet())
        detail.branches.forEach { branch ->
            val graph = repoService.technologies(user.userId, repo.id, branch.id)
            assertTrue(graph.nodes.size >= 10, "branch ${branch.name} has nodes")
            assertTrue(graph.edges.isNotEmpty(), "branch ${branch.name} has edges")
        }
        val mainNodes = repoService.technologies(user.userId, repo.id, detail.branches.single { it.name == "main" }.id).nodes
        val featureNodes =
            repoService.technologies(user.userId, repo.id, detail.branches.single { it.name == "feature/upgrade-deps" }.id).nodes
        assertEquals("4.17.15", mainNodes.single { it.name == "lodash" }.version)
        assertEquals("4.17.21", featureNodes.single { it.name == "lodash" }.version)
    }

    @Test
    fun `running the seeder again creates no duplicates`() {
        val userId = assertNotNull(userService.findEmail(DEMO_EMAIL)).userId
        val before = counts(userId)

        assertEquals(DemoDataSeeder.Result(userCreated = false, tokenCreated = false, scansIngested = 0), seeder.seed())

        assertEquals(before, counts(userId))
        assertEquals(1, before.users)
        assertEquals(1, before.tokens)
        assertEquals(1, before.repositories)
        assertEquals(2, before.branches)
        // The existing password is left alone.
        login(DEMO_EMAIL, DEMO_PASSWORD)
    }

    @Test
    fun `skips when a variable is missing`() {
        val email = "missing-${System.nanoTime()}@example.com"
        val result = seederWith(DemoProperties(email = email, password = " ", apiToken = DEMO_TOKEN)).seed()

        assertNull(result)
        assertNull(userService.findEmail(email))
    }

    @Test
    fun `skips when the token has the wrong format`() {
        val email = "badtoken-${System.nanoTime()}@example.com"
        val result = seederWith(DemoProperties(email = email, password = DEMO_PASSWORD, apiToken = "kspr_too-short")).seed()

        assertNull(result)
        assertNull(userService.findEmail(email))
    }

    @Test
    fun `refuses to run when the prod profile is active too`() {
        val email = "prod-${System.nanoTime()}@example.com"
        val prodEnvironment = MockEnvironment().apply { setActiveProfiles("dev", "prod") }
        val result = seederWith(DemoProperties(email, DEMO_PASSWORD, DEMO_TOKEN), prodEnvironment).seed()

        assertNull(result)
        assertNull(userService.findEmail(email))
    }

    private fun seederWith(properties: DemoProperties, env: Environment = environment) = DemoDataSeeder(
        properties, env, userService, passwordEncoder, apiTokenService, repoService, scanIngestService, scanPayloadParser,
    )

    private data class Counts(val users: Int, val tokens: Int, val repositories: Int, val branches: Int, val scans: Int)

    private fun counts(userId: Long) = Counts(
        users = count("SELECT count(*) FROM user_email WHERE email = :email", "email" to DEMO_EMAIL),
        tokens = count("SELECT count(*) FROM api_token WHERE user_id = :id", "id" to userId),
        repositories = count("SELECT count(*) FROM repository WHERE user_id = :id", "id" to userId),
        branches = count(
            "SELECT count(*) FROM branch b JOIN repository r ON r.id = b.repository_id WHERE r.user_id = :id",
            "id" to userId,
        ),
        scans = count(
            """
            SELECT count(*) FROM scan s JOIN branch b ON b.id = s.branch_id
            JOIN repository r ON r.id = b.repository_id WHERE r.user_id = :id
            """,
            "id" to userId,
        ),
    )

    private fun count(sql: String, param: Pair<String, Any>): Int =
        jdbc.sql(sql).param(param.first, param.second).query(Int::class.javaObjectType).single()
}

private const val DEMO_EMAIL = "demo-seed@example.com"
private const val DEMO_PASSWORD = "fake test demo password"
private const val DEMO_TOKEN = "kspr_TEST-ONLY-fake-demo-token-00000000000000000"
