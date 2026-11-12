package de.progeek.kasper.matching

import de.progeek.kasper.notification.NotificationKind
import de.progeek.kasper.notification.NotificationMode
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import org.springframework.beans.factory.annotation.Autowired
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OsvJobsIntegrationTest : TechnologyGraphTest() {

    @Autowired
    lateinit var jobs: OsvJobs

    @Autowired
    lateinit var repository: MatchingRepository

    private fun cursor(name: String): String? =
        jdbc.sql("SELECT value FROM job_cursor WHERE name = :n").param("n", name).query(String::class.java).optional().orElse(null)

    private fun serveFeed(ecosystem: String, vararg lines: String) {
        stub.on("GET", "/osv-feed/$ecosystem/modified_id.csv") {
            ExternalApiStub.Response(200, lines.joinToString("\n", postfix = "\n"), "text/csv")
        }
    }

    @Test
    fun `feed job initializes the cursor, then alerts only affected users for new ids`() {
        jdbc.sql("DELETE FROM job_cursor WHERE name = 'osv:crates.io'").update()
        val crate = unique("crate")
        val otherCrate = unique("crate")
        val affectedVersion = technology("package", "crates.io", crate, "1.0.0")
        val fixedVersion = technology("package", "crates.io", crate, "2.0.0")
        val unrelated = technology("package", "crates.io", otherCrate, "1.0.0")

        val alice = createUser()
        val aliceRepo = createRepository(alice.id, "github.com/alice/${unique("svc")}")
        val aliceBranch = createBranch(aliceRepo, "develop")
        use(aliceBranch, affectedVersion)
        val bob = createUser()
        use(createBranch(createRepository(bob.id)), fixedVersion)
        val carol = createUser()
        use(createBranch(createRepository(carol.id)), unrelated)
        val dave = createUser()
        val daveRepo = createRepository(dave.id)
        use(createBranch(daveRepo), affectedVersion)
        setMode(dave.id, daveRepo, NotificationMode.OFF)

        val oldId = "RUSTSEC-${unique("old")}"
        val newId = "RUSTSEC-${unique("new")}"

        serveFeed("crates.io", "2026-11-01T10:00:00Z,$oldId", "2026-10-01T10:00:00Z,RUSTSEC-older")
        jobs.processFeeds()
        assertEquals("2026-11-01T10:00:00Z", cursor("osv:crates.io"))
        assertEquals(emptyList(), requestsTo("GET", "/osv/v1/vulns/$oldId"))
        assertEquals(emptyList(), notificationsOf(alice.id))

        markChecked(affectedVersion, fixedVersion, unrelated)
        serveFeed(
            "crates.io",
            "2026-11-02T10:00:00.500Z,$newId",
            "2026-11-01T10:00:00Z,$oldId",
            "2026-10-01T10:00:00Z,RUSTSEC-older",
        )
        serveVulns(mapOf(newId to vulnJson(newId, crate, ecosystem = "crates.io", severity = "CRITICAL")))
        serveQueryBatch { pkg, version -> if (pkg == crate && version == "1.0.0") listOf(newId to "2026-11-02T10:00:00.500Z") else emptyList() }
        jobs.processFeeds()

        assertEquals("2026-11-02T10:00:00.500Z", cursor("osv:crates.io"))
        assertEquals(emptyList(), requestsTo("GET", "/osv/v1/vulns/$oldId"))
        assertEquals(listOf(newId), advisoryLinks(affectedVersion))

        val alerts = notificationsOf(alice.id)
        assertEquals(listOf(NotificationKind.ALERT), alerts.map { it.kind })
        val item = alerts.single().payload.path("items").single()
        assertEquals("vulnerability", item.path("type").asString())
        assertEquals(aliceRepo, item.path("repositoryId").asLong())
        assertEquals(aliceBranch, item.path("branchId").asLong())
        assertTrue(item.path("repoName").asString().startsWith("alice/svc-"))
        assertEquals("develop", item.path("branchName").asString())
        assertEquals(crate, item.path("component").path("fullName").asString())
        assertEquals("1.0.0", item.path("component").path("version").asString())
        assertEquals("crates.io", item.path("component").path("ecosystem").asString())
        assertEquals(newId, item.path("advisory").path("id").asString())
        assertEquals("CRITICAL", item.path("advisory").path("severity").asString())
        assertEquals("https://example.test/advisory/$newId", item.path("advisory").path("url").asString())
        assertEquals(emptyList(), notificationsOf(bob.id))
        assertEquals(emptyList(), notificationsOf(carol.id))
        assertEquals(emptyList(), notificationsOf(dave.id))

        val failingId = "RUSTSEC-${unique("fail")}"
        serveFeed("crates.io", "2026-11-03T10:00:00Z,$failingId", "2026-11-02T10:00:00.500Z,$newId")
        stub.on("GET", "/osv/v1/vulns/$failingId") { ExternalApiStub.Response(500, "{}") }
        jobs.processFeeds()
        assertEquals("2026-11-02T10:00:00.500Z", cursor("osv:crates.io"))
    }

    @Test
    fun `PHP, Ruby and dotnet feeds keep their own cursors and match NuGet names case-insensitively`() {
        val ecosystems = listOf("Packagist", "RubyGems", "NuGet")
        ecosystems.forEach { jdbc.sql("DELETE FROM job_cursor WHERE name = :n").param("n", "osv:$it").update() }
        val suffix = unique("f").removePrefix("f-")
        val nugetCanonical = "Acme.Feed.$suffix"
        val composerName = "acme/feed-$suffix"
        val gemName = "feed-$suffix"
        val nuget = technology("package", "NuGet", nugetCanonical.lowercase(), "1.0.0")
        val composer = technology("package", "Packagist", composerName, "1.0.0")
        val gem = technology("package", "RubyGems", gemName, "1.0.0")
        val gemOtherCase = technology("package", "RubyGems", gemName.uppercase(), "1.0.0")

        ecosystems.forEach { serveFeed(it, "2026-11-01T10:00:00Z,GHSA-init-$it") }
        jobs.processFeeds()
        ecosystems.forEach { assertEquals("2026-11-01T10:00:00Z", cursor("osv:$it"), it) }
        assertEquals(emptyList(), stub.requests.filter { it.path.startsWith("/osv/v1/vulns/GHSA-init") })

        val ids = ecosystems.associateWith { "GHSA-${unique(it.lowercase())}" }
        val osvNames = mapOf("Packagist" to composerName, "RubyGems" to gemName, "NuGet" to nugetCanonical)
        ecosystems.forEach { serveFeed(it, "2026-11-02T10:00:00Z,${ids.getValue(it)}", "2026-11-01T10:00:00Z,GHSA-init-$it") }
        serveVulns(ecosystems.associate { ids.getValue(it) to vulnJson(ids.getValue(it), osvNames.getValue(it), ecosystem = it) })
        serveQueryBatch { pkg, _ ->
            when {
                pkg.equals(nugetCanonical, ignoreCase = true) -> listOf(ids.getValue("NuGet") to "2026-11-02T10:00:00Z")
                pkg == composerName -> listOf(ids.getValue("Packagist") to "2026-11-02T10:00:00Z")
                pkg == gemName -> listOf(ids.getValue("RubyGems") to "2026-11-02T10:00:00Z")
                else -> emptyList()
            }
        }
        jobs.processFeeds()

        ecosystems.forEach { assertEquals("2026-11-02T10:00:00Z", cursor("osv:$it"), it) }
        assertEquals(listOf(ids.getValue("NuGet")), advisoryLinks(nuget))
        assertEquals(listOf(ids.getValue("Packagist")), advisoryLinks(composer))
        assertEquals(listOf(ids.getValue("RubyGems")), advisoryLinks(gem))
        assertEquals(emptyList(), advisoryLinks(gemOtherCase))
        assertEquals(null, lastCheckedAt(gemOtherCase))
    }

    @Test
    fun `Swift and Dart feeds keep their own cursors and re-match stored names case-insensitively`() {
        val ecosystems = listOf("SwiftURL", "Pub")
        ecosystems.forEach { jdbc.sql("DELETE FROM job_cursor WHERE name = :n").param("n", "osv:$it").update() }
        val suffix = unique("w").removePrefix("w-")
        val swiftName = "github.com/acme-$suffix/swift-feed"
        val sparkleVersion = "2.6.$suffix"
        val pubName = "feed_$suffix"
        val swift = technology("package", "SwiftURL", swiftName, "1.0.0")
        val sparkle = technology("package", "SwiftURL", "github.com/sparkle-project/sparkle", sparkleVersion)
        val pub = technology("package", "Pub", pubName, "1.0.0")
        val unrelated = technology("package", "SwiftURL", "github.com/acme-$suffix/swift-feed-extras", "1.0.0")

        ecosystems.forEach { serveFeed(it, "2026-11-01T10:00:00Z,GHSA-init-$it") }
        jobs.processFeeds()
        ecosystems.forEach { assertEquals("2026-11-01T10:00:00Z", cursor("osv:$it"), it) }

        val swiftId = "GHSA-${unique("swiftfeed")}"
        val sparkleId = "GHSA-${unique("sparklefeed")}"
        val pubId = "GHSA-${unique("pubfeed")}"
        serveFeed("SwiftURL", "2026-11-02T11:00:00Z,$sparkleId", "2026-11-02T10:00:00Z,$swiftId", "2026-11-01T10:00:00Z,GHSA-init-SwiftURL")
        serveFeed("Pub", "2026-11-02T12:00:00Z,$pubId", "2026-11-01T10:00:00Z,GHSA-init-Pub")
        serveVulns(
            mapOf(
                swiftId to vulnJson(swiftId, swiftName, ecosystem = "SwiftURL"),
                sparkleId to vulnJson(sparkleId, "github.com/sparkle-project/Sparkle", ecosystem = "SwiftURL"),
                pubId to vulnJson(pubId, pubName, ecosystem = "Pub"),
            ),
        )
        serveQueryBatch { pkg, version ->
            when {
                pkg == swiftName -> listOf(swiftId to "2026-11-02T10:00:00Z")
                pkg == "github.com/sparkle-project/Sparkle" && version == sparkleVersion -> listOf(sparkleId to "2026-11-02T11:00:00Z")
                pkg == pubName -> listOf(pubId to "2026-11-02T12:00:00Z")
                else -> emptyList()
            }
        }
        jobs.processFeeds()

        assertEquals("2026-11-02T11:00:00Z", cursor("osv:SwiftURL"))
        assertEquals("2026-11-02T12:00:00Z", cursor("osv:Pub"))
        assertEquals(listOf(swiftId), advisoryLinks(swift))
        assertEquals(listOf(sparkleId), advisoryLinks(sparkle))
        assertEquals(listOf(pubId), advisoryLinks(pub))
        assertEquals(emptyList(), advisoryLinks(unrelated))
        assertEquals(null, lastCheckedAt(unrelated))
        assertTrue(requestsTo("GET", "/osv-feed/SwiftURL/modified_id.csv").isNotEmpty())
        assertTrue(requestsTo("GET", "/osv-feed/Pub/modified_id.csv").isNotEmpty())
    }

    @Test
    fun `Swift and Dart feed lookups find stored names regardless of case`() {
        val suffix = unique("l").removePrefix("l-")
        val swift = technology("package", "SwiftURL", "github.com/acme-$suffix/Swift-Lookup", "1.0.0")
        val pub = technology("package", "Pub", "lookup_$suffix", "1.0.0")
        val versionless = technology("package", "Pub", "lookup_$suffix", "")

        assertEquals(listOf(swift), repository.findMatchableIds("SwiftURL", listOf("github.com/acme-$suffix/swift-lookup")))
        assertEquals(listOf(swift), repository.findMatchableIds("SwiftURL", listOf("github.com/Acme-$suffix/Swift-Lookup")))
        assertEquals(listOf(pub), repository.findMatchableIds("Pub", listOf("Lookup_$suffix")))
        assertEquals(emptyList(), repository.findMatchableIds("Pub", listOf("lookup-$suffix")))
        assertEquals(emptyList(), repository.findMatchableIds("SwiftURL", listOf("lookup_$suffix")))
        assertTrue(versionless !in repository.findMatchableIds("Pub", listOf("lookup_$suffix")))
    }

    @Test
    fun `GitHub Actions feed is read from the URL-encoded path and re-matches by local range evaluation`() {
        val ecosystem = "GitHub Actions"
        val cursorName = "osv:GitHub Actions"
        jdbc.sql("DELETE FROM job_cursor WHERE name = :n").param("n", cursorName).update()
        val suffix = unique("g").removePrefix("g-")
        val actionName = "acme-$suffix/changed-files"
        val linterName = "acme-$suffix/linter"
        val kubectlVersion = "2.${numericSuffix()}"
        val action = technology("package", ecosystem, actionName, "45.0.8")
        val fixedAction = technology("package", ecosystem, actionName, "46.0.1")
        val linter = technology("package", ecosystem, linterName, "7.0.0")
        val kubectl = technology("package", ecosystem, "azure/setup-kubectl", kubectlVersion)
        val movingTag = technology("package", ecosystem, actionName, "")
        val unrelated = technology("package", ecosystem, "acme-$suffix/changed-files-extra", "45.0.8")
        assertTrue(ecosystem in repository.findOsvEcosystemsInUse())

        val feedPath = "/osv-feed/GitHub%20Actions/modified_id.csv"
        fun serveActionsFeed(vararg lines: String) = stub.on("GET", feedPath) {
            ExternalApiStub.Response(200, lines.joinToString("\n", postfix = "\n"), "text/csv")
        }
        serveActionsFeed("2026-11-01T10:00:00Z,GHSA-init-actions")
        jobs.processFeed(ecosystem)
        assertEquals("2026-11-01T10:00:00Z", cursor(cursorName))
        assertTrue(requestsTo("GET", feedPath).isNotEmpty())

        val actionId = "GHSA-${unique("actionfeed")}"
        val linterId = "GHSA-${unique("linterfeed")}"
        val kubectlId = "GHSA-${unique("kubectlfeed")}"
        serveActionsFeed(
            "2026-11-02T12:00:00Z,$kubectlId",
            "2026-11-02T11:00:00Z,$linterId",
            "2026-11-02T10:00:00Z,$actionId",
            "2026-11-01T10:00:00Z,GHSA-init-actions",
        )
        serveVulns(
            mapOf(
                actionId to actionVulnJson(actionId, actionName, listOf("introduced" to "0", "fixed" to "46.0.1"), modified = "2026-11-02T10:00:00Z"),
                linterId to actionVulnJson(linterId, "$linterName/slim", listOf("introduced" to "6.0.0", "fixed" to "8.3.1"), modified = "2026-11-02T11:00:00Z"),
                kubectlId to actionVulnJson(kubectlId, "Azure/setup-kubectl", listOf("introduced" to "0", "fixed" to "3"), modified = "2026-11-02T12:00:00Z"),
            ),
        )
        serveQueryBatch { pkg, version ->
            when {
                version.isNotEmpty() -> emptyList()
                pkg == actionName -> listOf(actionId to "2026-11-02T10:00:00Z")
                pkg == linterName -> listOf(linterId to "2026-11-02T11:00:00Z")
                pkg == "Azure/setup-kubectl" -> listOf(kubectlId to "2026-11-02T12:00:00Z")
                else -> emptyList()
            }
        }
        jobs.processFeed(ecosystem)

        assertEquals("2026-11-02T12:00:00Z", cursor(cursorName))
        assertEquals(listOf(actionId), advisoryLinks(action))
        assertEquals(emptyList(), advisoryLinks(fixedAction))
        assertEquals(listOf(linterId), advisoryLinks(linter))
        assertEquals(listOf(kubectlId), advisoryLinks(kubectl))
        assertEquals(emptyList(), advisoryLinks(movingTag))
        assertEquals(null, lastCheckedAt(movingTag))
        assertEquals(emptyList(), advisoryLinks(unrelated))
        assertEquals(null, lastCheckedAt(unrelated))
        assertEquals(emptyList(), requestsTo("GET", "/osv-feed/GitHub Actions/modified_id.csv"))
        assertEquals(emptyList(), requestsTo("GET", "/osv-feed/GitHub+Actions/modified_id.csv"))

        serveActionsFeed("2026-11-03T10:00:00Z,$actionId", "2026-11-02T12:00:00Z,$kubectlId")
        serveVulns(mapOf(actionId to actionVulnJson(actionId, actionName, listOf("introduced" to "0", "fixed" to "45.0.0"), modified = "2026-11-03T10:00:00Z")))
        serveQueryBatch { pkg, version -> if (pkg == actionName && version.isEmpty()) listOf(actionId to "2026-11-03T10:00:00Z") else emptyList() }
        jobs.processFeed(ecosystem)

        assertEquals("2026-11-03T10:00:00Z", cursor(cursorName))
        assertEquals(emptyList(), advisoryLinks(action))
        assertEquals(listOf(kubectlId), advisoryLinks(kubectl))
        assertEquals(listOf(linterId), advisoryLinks(linter))
    }

    @Test
    fun `GitHub Actions feed lookups ignore case and skip versionless actions`() {
        val suffix = unique("k").removePrefix("k-")
        val action = technology("package", "GitHub Actions", "acme-$suffix/setup-tool", "1.2.3")
        val movingTag = technology("package", "GitHub Actions", "acme-$suffix/setup-tool", "")

        assertEquals(listOf(action), repository.findMatchableIds("GitHub Actions", listOf("Acme-$suffix/Setup-Tool")))
        assertEquals(listOf(action), repository.findMatchableIds("GitHub Actions", listOf("acme-$suffix/setup-tool/sub/path")))
        assertEquals(listOf(action), repository.findMatchableIds("GitHub Actions", listOf("https://github.com/acme-$suffix/setup-tool/.github/workflows/ci.yml")))
        assertEquals(emptyList(), repository.findMatchableIds("GitHub Actions", listOf("acme-$suffix/setup")))
        assertEquals(emptyList(), repository.findMatchableIds("Packagist", listOf("acme-$suffix/setup-tool")))
        assertTrue(movingTag !in repository.findMatchableIds("GitHub Actions", listOf("acme-$suffix/setup-tool")))
    }

    @Test
    fun `recheck job re-evaluates stale GitHub Actions, unlinks narrowed advisories and skips versionless ones`() {
        val suffix = unique("v").removePrefix("v-")
        val name = "acme-$suffix/stale-action"
        val inside = technology("package", "GitHub Actions", name, "2.0.0")
        val outside = technology("package", "GitHub Actions", name, "3.0.0")
        val movingTag = technology("package", "GitHub Actions", name, "")
        val longAgo = Instant.parse("2000-01-01T00:00:00Z").atOffset(ZoneOffset.UTC)
        fun makeStale() = jdbc.sql("UPDATE component SET last_checked_at = :at WHERE id IN (:ids)")
            .param("at", longAgo).param("ids", listOf(inside, outside, movingTag)).update()
        makeStale()
        val staleIds = repository.findStaleMatchableIds(Instant.now().minus(OsvJobs.RECHECK_AFTER), Int.MAX_VALUE)
        assertTrue(inside in staleIds)
        assertTrue(outside in staleIds)
        assertTrue(movingTag !in staleIds)

        val ghsa = "GHSA-${unique("staleaction")}"
        serveQueryBatch { pkg, version -> if (pkg == name && version.isEmpty()) listOf(ghsa to "2026-05-01T00:00:00Z") else emptyList() }
        serveVulns(mapOf(ghsa to actionVulnJson(ghsa, name, listOf("introduced" to "1.0.0", "fixed" to "4"), modified = "2026-05-01T00:00:00Z")))
        jobs.recheckStaleComponents(OsvJobs.RECHECK_LIMIT)

        assertEquals(listOf(ghsa), advisoryLinks(inside))
        assertEquals(listOf(ghsa), advisoryLinks(outside))
        assertEquals(emptyList(), advisoryLinks(movingTag))
        assertEquals(longAgo.toInstant(), lastCheckedAt(movingTag)!!.toInstant())

        makeStale()
        serveQueryBatch { pkg, version -> if (pkg == name && version.isEmpty()) listOf(ghsa to "2026-06-01T00:00:00Z") else emptyList() }
        serveVulns(mapOf(ghsa to actionVulnJson(ghsa, name, listOf("introduced" to "1.0.0", "fixed" to "2.1.0"), modified = "2026-06-01T00:00:00Z")))
        jobs.recheckStaleComponents(OsvJobs.RECHECK_LIMIT)

        assertEquals(listOf(ghsa), advisoryLinks(inside))
        assertEquals(emptyList(), advisoryLinks(outside))
    }

    @Test
    fun `recheck job links technologies never checked since upload without a warning`() {
        val name = unique("unchecked")
        val unchecked = npm(name, "1.0.0")
        val user = createUser()
        use(createBranch(createRepository(user.id)), unchecked)
        val ghsa = "GHSA-${unique("u")}"
        serveQueryBatch { pkg, _ -> if (pkg == name) listOf(ghsa to "2026-05-01T00:00:00Z") else emptyList() }
        serveVulns(mapOf(ghsa to vulnJson(ghsa, name)))

        val matches = jobs.recheckStaleComponents(OsvJobs.RECHECK_LIMIT)

        assertTrue(matches.none { it.componentId == unchecked })
        assertEquals(listOf(ghsa), advisoryLinks(unchecked))
        assertEquals(emptyList(), notificationsOf(user.id))
    }

    @Test
    fun `recheck job re-matches technologies not checked for a week`() {
        val name = unique("stale")
        val stale = npm(name, "1.0.0")
        val fresh = npm(name, "1.0.1")
        val now = Instant.now()
        listOf(stale to now.minus(30, ChronoUnit.DAYS), fresh to now.minus(1, ChronoUnit.DAYS)).forEach { (id, checkedAt) ->
            jdbc.sql("UPDATE component SET last_checked_at = :at WHERE id = :id")
                .param("at", checkedAt.atOffset(ZoneOffset.UTC)).param("id", id).update()
        }
        val user = createUser()
        use(createBranch(createRepository(user.id)), stale, fresh)
        val ghsa = "GHSA-${unique("r")}"
        serveQueryBatch { pkg, _ -> if (pkg == name) listOf(ghsa to "2026-05-01T00:00:00Z") else emptyList() }
        serveVulns(mapOf(ghsa to vulnJson(ghsa, name)))

        val matches = jobs.recheckStaleComponents(OsvJobs.RECHECK_LIMIT)

        assertTrue(matches.any { it.componentId == stale && it.advisoryId == ghsa })
        assertTrue(matches.none { it.componentId == fresh })
        assertEquals(listOf(ghsa), advisoryLinks(stale))
        assertEquals(emptyList(), advisoryLinks(fresh))
        assertTrue(lastCheckedAt(stale)!!.toInstant().isAfter(now.minusSeconds(60)))
        val alert = notificationsOf(user.id).single()
        assertEquals(NotificationKind.ALERT, alert.kind)
        assertEquals(listOf(stale), alert.payload.path("items").values().map { node: JsonNode -> node.path("component").path("id").asLong() })
    }

    @Test
    fun `PyPI feed advisories re-match stored names by PEP 503 normalisation`() {
        jdbc.sql("DELETE FROM job_cursor WHERE name = 'osv:PyPI'").update()
        val suffix = unique("p").removePrefix("p-")
        val django = technology("package", "PyPI", "Django-$suffix", "3.2.0")
        val zope = technology("package", "PyPI", "zope-interface-$suffix", "5.0.0")
        val unrelated = technology("package", "PyPI", "zopeinterface-$suffix", "5.0.0")
        serveFeed("PyPI", "2026-11-01T10:00:00Z,GHSA-init-pypi")
        jobs.processFeed("PyPI")

        val djangoId = "GHSA-${unique("django")}"
        val zopeId = "PYSEC-${unique("zope")}"
        serveFeed("PyPI", "2026-11-02T11:00:00Z,$zopeId", "2026-11-02T10:00:00Z,$djangoId", "2026-11-01T10:00:00Z,GHSA-init-pypi")
        serveVulns(
            mapOf(
                djangoId to vulnJson(djangoId, "django-$suffix", ecosystem = "PyPI"),
                zopeId to vulnJson(zopeId, "zope.interface-$suffix", ecosystem = "PyPI"),
            ),
        )
        serveQueryBatch { pkg, _ ->
            when (OsvEcosystems.normalizePypiName(pkg)) {
                "django-$suffix" -> listOf(djangoId to "2026-11-02T10:00:00Z")
                "zope-interface-$suffix" -> listOf(zopeId to "2026-11-02T11:00:00Z")
                else -> emptyList()
            }
        }
        jobs.processFeed("PyPI")

        assertEquals(listOf(djangoId), advisoryLinks(django))
        assertEquals(listOf(zopeId), advisoryLinks(zope))
        assertEquals(emptyList(), advisoryLinks(unrelated))
        assertEquals(null, lastCheckedAt(unrelated))
        val queried = requestsTo("POST", "/osv/v1/querybatch")
            .flatMap { jsonMapper.readTree(it.body).path("queries").values() }
            .map { it.path("package").path("name").asString() }
        assertEquals(setOf("Django-$suffix", "zope-interface-$suffix"), queried.toSet())
    }

    @Test
    fun `Packagist feed advisories for magento community-edition re-match the stored product metapackage`() {
        jdbc.sql("DELETE FROM job_cursor WHERE name = 'osv:Packagist'").update()
        val version = unique("2.4.7-p")
        val magento = technology("package", "Packagist", "magento/product-community-edition", version)
        serveFeed("Packagist", "2026-11-01T10:00:00Z,GHSA-init-magento")
        jobs.processFeed("Packagist")

        val advisoryId = "GHSA-${unique("magento")}"
        serveFeed("Packagist", "2026-11-02T10:00:00Z,$advisoryId", "2026-11-01T10:00:00Z,GHSA-init-magento")
        serveVulns(mapOf(advisoryId to vulnJson(advisoryId, "magento/community-edition", ecosystem = "Packagist")))
        serveQueryBatch { pkg, queried ->
            if (pkg == "magento/community-edition" && queried == version) listOf(advisoryId to "2026-11-02T10:00:00Z") else emptyList()
        }
        jobs.processFeed("Packagist")

        assertEquals(listOf(advisoryId), advisoryLinks(magento))
    }

    @Test
    fun `case-insensitive and PEP 503 feed lookups use the folded-name indexes`() {
        val lowerIndex = setOf("component_ecosystem_lower_full_name_idx")
        val expected = mapOf(
            "NuGet" to (lowerIndex to "(lower(full_name) = ANY"),
            "Packagist" to (lowerIndex to "(lower(full_name) = ANY"),
            "SwiftURL" to (lowerIndex to "(lower(full_name) = ANY"),
            "Pub" to (lowerIndex to "(lower(full_name) = ANY"),
            "GitHub Actions" to (lowerIndex to "(lower(full_name) = ANY"),
            "PyPI" to (setOf("component_ecosystem_pep503_full_name_idx") to "(regexp_replace(lower(full_name)"),
            "npm" to (setOf("component_ecosystem_full_name_idx", "component_ecosystem_full_name_version_key") to "(full_name = ANY"),
        )
        expected.forEach { (ecosystem, indexesAndCondition) ->
            val (indexes, condition) = indexesAndCondition
            val plan = transactionTemplate.execute { status ->
                status.setRollbackOnly()
                jdbc.sql(
                    """
                    INSERT INTO component (type, name, version, ecosystem, full_name)
                    SELECT 'library', 'plan-seed-' || g, '1.0.0', :ecosystem, 'plan-seed-' || g FROM generate_series(1, 2000) g
                    ON CONFLICT DO NOTHING
                    """,
                ).param("ecosystem", ecosystem).update()
                jdbc.sql("ANALYZE component").update()
                jdbc.sql("SET LOCAL enable_seqscan = off").update()
                jdbc.sql("EXPLAIN " + repository.matchableIdsSql(ecosystem))
                    .param("ecosystem", ecosystem)
                    .param("names", listOf("a-b", "c-d"))
                    .query(String::class.java)
                    .list().filterNotNull()
            }.orEmpty()
            val described = plan.joinToString("\n")
            assertTrue(plan.any { line -> indexes.any { it in line } }, "$ecosystem plan does not use one of $indexes:\n$described")
            assertTrue(plan.any { "Index Cond" in it && condition in it }, "$ecosystem plan does not search $indexes by name:\n$described")
        }
    }
}
