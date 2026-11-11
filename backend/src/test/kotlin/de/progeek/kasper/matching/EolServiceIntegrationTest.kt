package de.progeek.kasper.matching

import de.progeek.kasper.notification.NotificationKind
import de.progeek.kasper.notification.NotificationMode
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.random.Random
import kotlin.test.assertEquals

class EolServiceIntegrationTest : TechnologyGraphTest() {

    @Autowired
    lateinit var eolService: EolService

    private data class EolRow(val product: String, val cycle: String, val eolDate: LocalDate?, val isEol: Boolean)

    private fun eolRow(technologyId: Long): EolRow? =
        jdbc.sql("SELECT product, cycle, eol_date, is_eol FROM technology_eol WHERE technology_id = :t")
            .param("t", technologyId)
            .query { rs, _ -> EolRow(rs.getString("product"), rs.getString("cycle"), rs.getObject("eol_date", LocalDate::class.java), rs.getBoolean("is_eol")) }
            .optional().orElse(null)

    private fun serveNode(cycle16Eol: String) {
        stub.on("GET", "/eol/nodejs.json") {
            stub.json("""[{"cycle":"18","eol":"2025-04-30"},{"cycle":"16","eol":$cycle16Eol,"lts":true}]""")
        }
    }

    @Test
    fun `daily refresh queues a warning on the transition to end-of-life`() {
        val today = LocalDate.now(ZoneOffset.UTC)
        val patch = Random.nextInt(1_000_000, 9_999_999)
        val runtime = technology("runtime", "runtime", "nodejs", "16.$patch.0")
        val image = technology("container-image", "docker", "library/node", "16.$patch-alpine")
        val unknownImage = technology("container-image", "docker", "ghcr.io/acme/${unique("app")}", "1.0")
        val latestImage = technology("container-image", "docker", "node", "latest")

        val alice = createUser()
        val aliceRepo = createRepository(alice.id)
        use(createBranch(aliceRepo), runtime, unknownImage)
        val bob = createUser()
        val bobRepo = createRepository(bob.id)
        use(createBranch(bobRepo, "release"), image, latestImage)
        setMode(bob.id, null, NotificationMode.ON)
        val carol = createUser()
        val carolRepo = createRepository(carol.id)
        use(createBranch(carolRepo), runtime)
        setMode(carol.id, null, NotificationMode.ON)
        setMode(carol.id, carolRepo, NotificationMode.OFF)

        serveNode("\"${today.plusDays(30)}\"")
        eolService.refreshAll()
        assertEquals(EolRow("nodejs", "16", today.plusDays(30), false), eolRow(runtime))
        assertEquals(EolRow("nodejs", "16", today.plusDays(30), false), eolRow(image))
        assertEquals(null, eolRow(unknownImage))
        assertEquals(null, eolRow(latestImage))
        assertEquals(emptyList(), notificationsOf(alice.id))


        serveNode("\"${today.minusDays(1)}\"")
        eolService.refreshAll()
        assertEquals(true, eolRow(runtime)?.isEol)
        val alert = notificationsOf(alice.id).single()
        assertEquals(NotificationKind.ALERT, alert.kind)
        val item = alert.payload.path("items").single()
        assertEquals("eol", item.path("type").asString())
        assertEquals(runtime, item.path("technology").path("id").asLong())
        assertEquals("nodejs", item.path("eol").path("product").asString())
        assertEquals("16", item.path("eol").path("cycle").asString())
        assertEquals(today.minusDays(1).toString(), item.path("eol").path("eolDate").asString())

        val bobAlert = notificationsOf(bob.id).single()
        assertEquals(NotificationKind.ALERT, bobAlert.kind)
        assertEquals(image, bobAlert.payload.path("items").single().path("technology").path("id").asLong())
        assertEquals("release", bobAlert.payload.path("items").single().path("branchName").asString())
        assertEquals(emptyList(), notificationsOf(carol.id))

        eolService.refreshAll()
        assertEquals(1, notificationsOf(alice.id).size)
        assertEquals(1, notificationsOf(bob.id).size)
    }

    @Test
    fun `ingest-time check stores state for boolean eol without alerting`() {
        val runtime = technology("runtime", "runtime", "python", "2.7.${Random.nextInt(1_000_000, 9_999_999)}")
        val user = createUser()
        use(createBranch(createRepository(user.id)), runtime)
        stub.on("GET", "/eol/python.json") { stub.json("""[{"cycle":"3.12","eol":"2028-10-31"},{"cycle":"2.7","eol":true}]""") }

        assertEquals(listOf(runtime), eolService.checkTechnologies(listOf(runtime)))

        assertEquals(EolRow("python", "2.7", null, true), eolRow(runtime))
        assertEquals(emptyList(), notificationsOf(user.id))
    }

    @Test
    fun `refresh does not warn about technologies already end-of-life at their first check`() {
        val runtime = technology("runtime", "runtime", "python", "2.7.${Random.nextInt(1_000_000, 9_999_999)}")
        val user = createUser()
        use(createBranch(createRepository(user.id)), runtime)
        stub.on("GET", "/eol/python.json") { stub.json("""[{"cycle":"3.12","eol":"2028-10-31"},{"cycle":"2.7","eol":"2020-01-01"}]""") }

        eolService.refreshAll()

        assertEquals(true, eolRow(runtime)?.isEol)
        assertEquals(emptyList(), notificationsOf(user.id))
    }

    private fun insertEolRow(technologyId: Long, product: String, cycle: String) {
        jdbc.sql(
            """
            INSERT INTO technology_eol (technology_id, product, cycle, eol_date, is_eol, checked_at)
            VALUES (:t, :product, :cycle, NULL, false, now())
            """,
        )
            .param("t", technologyId).param("product", product).param("cycle", cycle)
            .update()
    }

    @Test
    fun `runtimes, images and framework packages get end-of-life rows`() {
        val today = LocalDate.now(ZoneOffset.UTC)
        val patch = Random.nextInt(1_000_000, 9_999_999)
        val nodeImage = technology("container-image", "docker", "node", "20.$patch-alpine")
        val kotlin = technology("runtime", "runtime", "kotlin", "2.0.$patch")
        val springBoot = technology("package", "Maven", "org.springframework.boot:spring-boot-starter-parent", "3.2.$patch")
        val versionlessSpringBoot = technology("package", "Maven", "org.springframework.boot:spring-boot-dependencies", "")
        val unmappedPackage = technology("package", "Maven", "org.springframework.boot:spring-boot-starter-web", "3.2.$patch")
        val user = createUser()
        use(createBranch(createRepository(user.id)), nodeImage, kotlin, springBoot, versionlessSpringBoot, unmappedPackage)
        stub.on("GET", "/eol/nodejs.json") { stub.json("""[{"cycle":"22","eol":"2027-04-30"},{"cycle":"20","eol":"${today.plusDays(100)}"}]""") }
        stub.on("GET", "/eol/kotlin.json") { stub.json("""[{"cycle":"2.1","eol":false},{"cycle":"2.0","eol":"${today.minusDays(10)}"}]""") }
        stub.on("GET", "/eol/spring-boot.json") { stub.json("""[{"cycle":"3.3","eol":"2025-06-30"},{"cycle":"3.2","eol":"${today.minusDays(5)}"}]""") }

        val transitions = eolService.checkTechnologies(listOf(nodeImage, kotlin, springBoot, versionlessSpringBoot, unmappedPackage))

        assertEquals(setOf(kotlin, springBoot), transitions.toSet())
        assertEquals(EolRow("nodejs", "20", today.plusDays(100), false), eolRow(nodeImage))
        assertEquals(EolRow("kotlin", "2.0", today.minusDays(10), true), eolRow(kotlin))
        assertEquals(EolRow("spring-boot", "3.2", today.minusDays(5), true), eolRow(springBoot))
        assertEquals(null, eolRow(versionlessSpringBoot))
        assertEquals(null, eolRow(unmappedPackage))
        assertEquals(emptyList(), notificationsOf(user.id))
    }

    @Test
    fun `PHP, Ruby and dotnet framework packages get end-of-life rows`() {
        val today = LocalDate.now(ZoneOffset.UTC)
        val patch = Random.nextInt(1_000_000, 9_999_999)
        val laravel = technology("package", "Packagist", "laravel/framework", "10.48.$patch")
        val rails = technology("package", "RubyGems", "rails", "7.1.$patch")
        val umbraco = technology("package", "NuGet", "Umbraco.Cms", "13.5.$patch")
        val efCore = technology("package", "NuGet", "Microsoft.EntityFrameworkCore", "8.0.$patch")
        val user = createUser()
        use(createBranch(createRepository(user.id)), laravel, rails, umbraco, efCore)
        stub.on("GET", "/eol/laravel.json") { stub.json("""[{"cycle":"11","eol":"2026-03-12"},{"cycle":"10","eol":"${today.minusDays(3)}"}]""") }
        stub.on("GET", "/eol/rails.json") { stub.json("""[{"cycle":"7.2","eol":"2026-08-09"},{"cycle":"7.1","eol":"${today.plusDays(20)}"}]""") }
        stub.on("GET", "/eol/umbraco.json") { stub.json("""[{"cycle":"17","eol":false},{"cycle":"13","eol":"${today.minusDays(1)}"}]""") }

        val transitions = eolService.checkTechnologies(listOf(laravel, rails, umbraco, efCore))

        assertEquals(setOf(laravel, umbraco), transitions.toSet())
        assertEquals(EolRow("laravel", "10", today.minusDays(3), true), eolRow(laravel))
        assertEquals(EolRow("rails", "7.1", today.plusDays(20), false), eolRow(rails))
        assertEquals(EolRow("umbraco", "13", today.minusDays(1), true), eolRow(umbraco))
        assertEquals(null, eolRow(efCore))
    }

    @Test
    fun `dotnet framework runtimes get end-of-life rows by their release cycle`() {
        val today = LocalDate.now(ZoneOffset.UTC)
        val net48 = technology("runtime", "runtime", "dotnetfx", "4.8")
        val net472 = technology("runtime", "runtime", "dotnetfx", "4.7.2")
        val net462 = technology("runtime", "runtime", "dotnetfx", "4.6.2")
        val net35 = technology("runtime", "runtime", "dotnetfx", "3.5")
        val swift = technology("runtime", "runtime", "swift", "5.10")
        stub.on("GET", "/eol/dotnetfx.json") {
            stub.json(
                """[{"cycle":"4.8.1","eol":false},{"cycle":"4.8","eol":false},{"cycle":"4.7.2","eol":false},""" +
                    """{"cycle":"4.6.2","eol":"${today.plusDays(60)}"},{"cycle":"4.6.1","eol":"2022-04-26"},""" +
                    """{"cycle":"3.5-sp1","eol":"${today.plusDays(900)}"}]""",
            )
        }

        eolService.checkTechnologies(listOf(net48, net472, net462, net35, swift))

        assertEquals(EolRow("dotnetfx", "4.8", null, false), eolRow(net48))
        assertEquals(EolRow("dotnetfx", "4.7.2", null, false), eolRow(net472))
        assertEquals(EolRow("dotnetfx", "4.6.2", today.plusDays(60), false), eolRow(net462))
        assertEquals(EolRow("dotnetfx", "3.5-sp1", today.plusDays(900), false), eolRow(net35))
        assertEquals(null, eolRow(swift))
        assertEquals(emptyList(), requestsTo("GET", "/eol/swift.json"))
    }

    @Test
    fun `refresh deletes rows of technologies that no longer match and keeps them when the API fails`() {
        val today = LocalDate.now(ZoneOffset.UTC)
        val patch = Random.nextInt(1_000_000, 9_999_999)
        val privateImage = technology("container-image", "docker", "ghcr.io/acme/node", "18.$patch")
        val droppedCycle = technology("runtime", "runtime", "ruby", "2.4.$patch")
        val failingProduct = technology("runtime", "runtime", "elixir", "1.16.$patch")
        val user = createUser()
        use(createBranch(createRepository(user.id)), privateImage, droppedCycle, failingProduct)
        insertEolRow(privateImage, "nodejs", "18")
        stub.on("GET", "/eol/ruby.json") { stub.json("""[{"cycle":"3.3","eol":"2027-03-31"},{"cycle":"2.4","eol":"${today.minusDays(1)}"}]""") }
        stub.on("GET", "/eol/elixir.json") { stub.json("""[{"cycle":"1.16","eol":"${today.minusDays(1)}"}]""") }

        eolService.refreshAll()

        assertEquals(null, eolRow(privateImage))
        assertEquals(EolRow("ruby", "2.4", today.minusDays(1), true), eolRow(droppedCycle))
        assertEquals(EolRow("elixir", "1.16", today.minusDays(1), true), eolRow(failingProduct))
        assertEquals(0, notificationsOf(user.id).size)

        stub.on("GET", "/eol/ruby.json") { stub.json("""[{"cycle":"3.3","eol":"2027-03-31"}]""") }
        stub.on("GET", "/eol/elixir.json") { stub.json("""{"error":"unavailable"}""", status = 503) }

        eolService.refreshAll()

        assertEquals(null, eolRow(droppedCycle))
        assertEquals(EolRow("elixir", "1.16", today.minusDays(1), true), eolRow(failingProduct))
        assertEquals(0, notificationsOf(user.id).size)
    }
}
