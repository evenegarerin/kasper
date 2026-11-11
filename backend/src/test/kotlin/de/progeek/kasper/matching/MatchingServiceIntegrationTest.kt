package de.progeek.kasper.matching

import de.progeek.kasper.notification.NewAdvisoryMatch
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.OffsetDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MatchingServiceIntegrationTest : TechnologyGraphTest() {

    @Autowired
    lateinit var matching: MatchingService

    private data class AdvisoryRow(
        val source: String,
        val ecosystem: String,
        val packageName: String,
        val summary: String,
        val severity: String?,
        val url: String?,
        val modifiedAt: OffsetDateTime,
        val rawId: String,
    )

    private fun advisory(id: String): AdvisoryRow =
        jdbc.sql("SELECT source, ecosystem, package, summary, severity, url, modified_at, raw->>'id' AS raw_id FROM advisory WHERE id = :id")
            .param("id", id)
            .query { rs, _ ->
                AdvisoryRow(
                    rs.getString("source"), rs.getString("ecosystem"), rs.getString("package"), rs.getString("summary"),
                    rs.getString("severity"), rs.getString("url"), rs.getObject("modified_at", OffsetDateTime::class.java),
                    rs.getString("raw_id"),
                )
            }
            .single()

    @Test
    fun `matches technologies, follows pagination and upserts advisories`() {
        val name = unique("left-pad")
        val vulnerable = npm(name, "1.0.0")
        val safe = npm(name, "2.0.0")
        val noVersion = npm(name, "")
        val runtime = technology("runtime", "runtime", "nodejs", "20.${System.nanoTime() % 100000}.0")
        val ghsa = "GHSA-${unique("a")}"
        val pysec = "OSV-${unique("b")}"

        // Page 1 returns one vuln and a token; page 2 (requested with that token) returns the second.
        stub.on("POST", "/osv/v1/querybatch") { request ->
            val queries = jsonMapper.readTree(request.body).path("queries")
            val results = queries.joinToString(",") { query ->
                val version = query.path("version").asString()
                val token = query.path("page_token").asString("")
                when {
                    version != "1.0.0" -> "{}"
                    token.isEmpty() -> """{"vulns":[{"id":"$ghsa","modified":"2026-01-01T00:00:00Z"}],"next_page_token":"page-2"}"""
                    token == "page-2" -> """{"vulns":[{"id":"$pysec","modified":"2026-02-01T00:00:00Z"}]}"""
                    else -> error("unexpected token $token")
                }
            }
            stub.json("""{"results":[$results]}""")
        }
        serveVulns(
            mapOf(
                ghsa to vulnJson(ghsa, name, severity = "moderate", extraAffected = listOf("other-$name")),
                pysec to vulnJson(pysec, name, modified = "2026-02-01T00:00:00Z", severity = null),
            ),
        )

        val matches = matching.matchTechnologies(listOf(vulnerable, safe, noVersion, runtime))

        assertEquals(setOf(NewAdvisoryMatch(vulnerable, ghsa), NewAdvisoryMatch(vulnerable, pysec)), matches.toSet())
        assertEquals(listOf(ghsa, pysec).sorted(), advisoryLinks(vulnerable))
        assertEquals(emptyList(), advisoryLinks(safe))

        val batches = requestsTo("POST", "/osv/v1/querybatch").filter { name in it.body }
        assertEquals(2, batches.size)
        val firstQueries = jsonMapper.readTree(batches[0].body).path("queries")
        assertEquals(2, firstQueries.size(), "only technologies with an OSV ecosystem and a version are queried")
        assertEquals("npm", firstQueries[0].path("package").path("ecosystem").asString())
        val secondQueries = jsonMapper.readTree(batches[1].body).path("queries")
        assertEquals(1, secondQueries.size())
        assertEquals("page-2", secondQueries[0].path("page_token").asString())

        val stored = advisory(ghsa)
        assertEquals("GHSA", stored.source)
        assertEquals("npm", stored.ecosystem)
        assertEquals(name, stored.packageName)
        assertEquals("Summary of $ghsa", stored.summary)
        assertEquals("MODERATE", stored.severity)
        assertEquals("https://example.test/advisory/$ghsa", stored.url)
        assertEquals(ghsa, stored.rawId)
        assertEquals("OSV", advisory(pysec).source)
        assertEquals(null, advisory(pysec).severity)

        assertNotNull(lastCheckedAt(vulnerable))
        assertNotNull(lastCheckedAt(safe))
    }

    @Test
    fun `details are fetched only for unknown or modified advisories`() {
        val name = unique("lib")
        val first = npm(name, "1.0.0")
        val ghsa = "GHSA-${unique("c")}"
        var modified = "2026-03-01T00:00:00Z"
        serveQueryBatch { pkg, _ -> if (pkg == name) listOf(ghsa to modified) else emptyList() }
        stub.on("GET", "/osv/v1/vulns/$ghsa") { stub.json(vulnJson(ghsa, name, modified = modified, summary = "v-$modified")) }

        assertEquals(1, matching.matchTechnologies(listOf(first)).size)
        assertEquals(1, requestsTo("GET", "/osv/v1/vulns/$ghsa").size)

        // Known and unchanged: no detail fetch, no new pair.
        val second = npm(name, "1.0.1")
        assertEquals(listOf(NewAdvisoryMatch(second, ghsa)), matching.matchTechnologies(listOf(first, second)))
        assertEquals(1, requestsTo("GET", "/osv/v1/vulns/$ghsa").size)

        // Modified upstream: fetched again and updated.
        modified = "2026-04-01T00:00:00Z"
        assertEquals(emptyList(), matching.matchTechnologies(listOf(first)))
        assertEquals(2, requestsTo("GET", "/osv/v1/vulns/$ghsa").size)
        assertEquals("v-2026-04-01T00:00:00Z", advisory(ghsa).summary)
    }

    @Test
    fun `splits more than 1000 queries into several batches`() {
        val name = unique("bulk")
        val ids = jdbc.sql(
            """
            INSERT INTO technology (kind, ecosystem, name, version)
            SELECT 'package', 'npm', :name, '1.0.' || g FROM generate_series(1, 1001) g
            RETURNING id
            """,
        ).param("name", name).query(Long::class.javaObjectType).list().filterNotNull()

        matching.matchTechnologies(ids)

        val sizes = requestsTo("POST", "/osv/v1/querybatch").filter { name in it.body }.map { jsonMapper.readTree(it.body).path("queries").size() }
        assertEquals(listOf(1000, 1), sizes)
        assertTrue(ids.all { lastCheckedAt(it) != null })
    }

    @Test
    fun `PHP, Ruby, dotnet and Rust packages are matched with OSV ecosystem names and normalised package names`() {
        val suffix = unique("x").removePrefix("x-")
        val composerName = "Acme/Http-$suffix"
        val gemName = "acme_gem-$suffix"
        val nugetCanonical = "Acme.Json.$suffix"
        val crateName = "acme_crate-$suffix"
        val composer = technology("package", "Packagist", composerName, "2.1.0")
        val gem = technology("package", "RubyGems", gemName, "1.0.0")
        val gemOtherCase = technology("package", "RubyGems", gemName.uppercase(), "1.0.0")
        val nuget = technology("package", "NuGet", nugetCanonical.lowercase(), "12.0.1")
        val crate = technology("package", "crates.io", crateName, "0.3.0")
        val advisories = mapOf(
            "Packagist" to "GHSA-${unique("php")}",
            "RubyGems" to "GHSA-${unique("gem")}",
            "NuGet" to "GHSA-${unique("nuget")}",
            "crates.io" to "RUSTSEC-${unique("rust")}",
        )
        val osvNames = mapOf(
            "Packagist" to composerName.lowercase(),
            "RubyGems" to gemName,
            "NuGet" to nugetCanonical,
            "crates.io" to crateName,
        )
        stub.on("POST", "/osv/v1/querybatch") { request ->
            val queries = jsonMapper.readTree(request.body).path("queries")
            val results = queries.joinToString(",") { query ->
                val ecosystem = query.path("package").path("ecosystem").asString()
                val name = query.path("package").path("name").asString()
                val osvName = osvNames[ecosystem]
                val matches = osvName != null && name.equals(osvName, ignoreCase = ecosystem == "NuGet")
                if (matches) """{"vulns":[{"id":"${advisories.getValue(ecosystem)}","modified":"2026-05-01T00:00:00Z"}]}""" else "{}"
            }
            stub.json("""{"results":[$results]}""")
        }
        serveVulns(advisories.entries.associate { (ecosystem, id) -> id to vulnJson(id, osvNames.getValue(ecosystem), ecosystem = ecosystem) })

        val matches = matching.matchTechnologies(listOf(composer, gem, gemOtherCase, nuget, crate))

        assertEquals(
            setOf(
                NewAdvisoryMatch(composer, advisories.getValue("Packagist")),
                NewAdvisoryMatch(gem, advisories.getValue("RubyGems")),
                NewAdvisoryMatch(nuget, advisories.getValue("NuGet")),
                NewAdvisoryMatch(crate, advisories.getValue("crates.io")),
            ),
            matches.toSet(),
        )
        assertEquals(emptyList(), advisoryLinks(gemOtherCase))
        assertNotNull(lastCheckedAt(gemOtherCase))

        val sent = requestsTo("POST", "/osv/v1/querybatch").filter { suffix in it.body }
            .flatMap { jsonMapper.readTree(it.body).path("queries").values() }
            .map { it.path("package").path("ecosystem").asString() to it.path("package").path("name").asString() }
        assertEquals(
            setOf(
                "Packagist" to composerName.lowercase(),
                "RubyGems" to gemName,
                "RubyGems" to gemName.uppercase(),
                "NuGet" to nugetCanonical.lowercase(),
                "crates.io" to crateName,
            ),
            sent.toSet(),
        )

        val nugetAdvisory = advisory(advisories.getValue("NuGet"))
        assertEquals("NuGet", nugetAdvisory.ecosystem)
        assertEquals(nugetCanonical, nugetAdvisory.packageName)
        assertEquals("Packagist", advisory(advisories.getValue("Packagist")).ecosystem)
        assertEquals(composerName.lowercase(), advisory(advisories.getValue("Packagist")).packageName)
        assertEquals("RUSTSEC", advisory(advisories.getValue("crates.io")).source)
    }

    @Test
    fun `Magento product metapackage is queried as magento community-edition`() {
        val version = unique("2.4.6-p")
        val magento = technology("package", "Packagist", "magento/product-community-edition", version)
        val advisoryId = "GHSA-${unique("magento")}"
        serveQueryBatch { name, queried ->
            if (name == "magento/community-edition" && queried == version) listOf(advisoryId to "2026-05-01T00:00:00Z") else emptyList()
        }
        serveVulns(mapOf(advisoryId to vulnJson(advisoryId, "magento/community-edition", ecosystem = "Packagist")))

        val matches = matching.matchTechnologies(listOf(magento))

        assertEquals(listOf(NewAdvisoryMatch(magento, advisoryId)), matches)
        val sent = requestsTo("POST", "/osv/v1/querybatch").filter { version in it.body }
            .flatMap { jsonMapper.readTree(it.body).path("queries").values() }
            .map { it.path("package").path("name").asString() }
        assertEquals(listOf("magento/community-edition"), sent)
        assertEquals("magento/community-edition", advisory(advisoryId).packageName)
    }

    @Test
    fun `Swift and Dart packages are matched under SwiftURL and Pub with the names OSV files them under`() {
        val suffix = unique("s").removePrefix("s-")
        val swiftName = "github.com/acme-$suffix/swift-lib"
        val sparkleVersion = "1.20.$suffix"
        val pubName = "acme_dart_$suffix"
        val swift = technology("package", "SwiftURL", swiftName, "2.0.0")
        val swiftOtherCase = technology("package", "SwiftURL", "github.com/Acme-$suffix/Swift-Lib", "2.0.0")
        val sparkle = technology("package", "SwiftURL", "github.com/sparkle-project/sparkle", sparkleVersion)
        val pub = technology("package", "Pub", "Acme_Dart_$suffix", "4.0.0")
        val advisories = mapOf(
            swiftName to "GHSA-${unique("swift")}",
            "github.com/sparkle-project/Sparkle" to "GHSA-${unique("sparkle")}",
            pubName to "GHSA-${unique("pub")}",
        )
        val ecosystems = mapOf(swiftName to "SwiftURL", "github.com/sparkle-project/Sparkle" to "SwiftURL", pubName to "Pub")
        stub.on("POST", "/osv/v1/querybatch") { request ->
            val queries = jsonMapper.readTree(request.body).path("queries")
            val results = queries.joinToString(",") { query ->
                val ecosystem = query.path("package").path("ecosystem").asString()
                val name = query.path("package").path("name").asString()
                val id = advisories[name]?.takeIf { ecosystems[name] == ecosystem }
                if (id != null) """{"vulns":[{"id":"$id","modified":"2026-05-01T00:00:00Z"}]}""" else "{}"
            }
            stub.json("""{"results":[$results]}""")
        }
        serveVulns(advisories.entries.associate { (name, id) -> id to vulnJson(id, name, ecosystem = ecosystems.getValue(name)) })

        val matches = matching.matchTechnologies(listOf(swift, swiftOtherCase, sparkle, pub))

        assertEquals(
            setOf(
                NewAdvisoryMatch(swift, advisories.getValue(swiftName)),
                NewAdvisoryMatch(sparkle, advisories.getValue("github.com/sparkle-project/Sparkle")),
                NewAdvisoryMatch(pub, advisories.getValue(pubName)),
            ),
            matches.toSet(),
        )
        assertEquals(emptyList(), advisoryLinks(swiftOtherCase))
        assertNotNull(lastCheckedAt(swiftOtherCase))

        val sent = requestsTo("POST", "/osv/v1/querybatch").filter { suffix in it.body }
            .flatMap { jsonMapper.readTree(it.body).path("queries").values() }
            .map { it.path("package").path("ecosystem").asString() to it.path("package").path("name").asString() }
        assertEquals(
            setOf(
                "SwiftURL" to swiftName,
                "SwiftURL" to "github.com/Acme-$suffix/Swift-Lib",
                "SwiftURL" to "github.com/sparkle-project/Sparkle",
                "Pub" to pubName,
            ),
            sent.toSet(),
        )
        assertEquals("SwiftURL", advisory(advisories.getValue(swiftName)).ecosystem)
        assertEquals(swiftName, advisory(advisories.getValue(swiftName)).packageName)
        assertEquals("github.com/sparkle-project/Sparkle", advisory(advisories.getValue("github.com/sparkle-project/Sparkle")).packageName)
        assertEquals("Pub", advisory(advisories.getValue(pubName)).ecosystem)
        assertEquals(pubName, advisory(advisories.getValue(pubName)).packageName)
    }

    @Test
    fun `GitHub Actions are queried by name without a version and linked by local range evaluation`() {
        val suffix = unique("a").removePrefix("a-")
        val actionName = "acme-$suffix/changed-files"
        val lintName = "acme-$suffix/lint"
        val kubectlVersion = "2.0.${numericSuffix()}"
        val npmName = "acme-npm-$suffix"
        val affected = technology("package", "GitHub Actions", actionName, "45.0.8")
        val fixed = technology("package", "GitHub Actions", actionName, "46.0.1")
        val listed = technology("package", "GitHub Actions", lintName, "0.31.0")
        val unlisted = technology("package", "GitHub Actions", lintName, "0.32.0")
        val kubectl = technology("package", "GitHub Actions", "azure/setup-kubectl", kubectlVersion)
        val movingTag = technology("package", "GitHub Actions", actionName, "")
        val npmPackage = npm(npmName, "1.0.0")
        val actionId = "GHSA-${unique("action")}"
        val lintId = "GHSA-${unique("lint")}"
        val kubectlId = "GHSA-${unique("kubectl")}"
        val npmId = "GHSA-${unique("npm")}"
        serveQueryBatch { pkg, version ->
            when {
                pkg == actionName && version.isEmpty() -> listOf(actionId to "2026-05-01T00:00:00Z")
                pkg == lintName && version.isEmpty() -> listOf(lintId to "2026-05-01T00:00:00Z")
                pkg == "Azure/setup-kubectl" && version.isEmpty() -> listOf(kubectlId to "2026-05-01T00:00:00Z")
                pkg == npmName && version == "1.0.0" -> listOf(npmId to "2026-05-01T00:00:00Z")
                else -> emptyList()
            }
        }
        serveVulns(
            mapOf(
                actionId to actionVulnJson(actionId, actionName, listOf("introduced" to "0", "fixed" to "46.0.1")),
                lintId to actionVulnJson(lintId, "$lintName/slim", versions = listOf("v0.31.0", "v0.30.0")),
                kubectlId to actionVulnJson(kubectlId, "Azure/setup-kubectl", listOf("introduced" to "0", "fixed" to "3")),
                npmId to vulnJson(npmId, npmName),
            ),
        )

        val matches = matching.matchTechnologies(listOf(affected, fixed, listed, unlisted, kubectl, movingTag, npmPackage))

        assertEquals(
            setOf(
                NewAdvisoryMatch(affected, actionId),
                NewAdvisoryMatch(listed, lintId),
                NewAdvisoryMatch(kubectl, kubectlId),
                NewAdvisoryMatch(npmPackage, npmId),
            ),
            matches.toSet(),
        )
        assertEquals(emptyList(), advisoryLinks(fixed))
        assertNotNull(lastCheckedAt(fixed))
        assertEquals(emptyList(), advisoryLinks(unlisted))
        assertNotNull(lastCheckedAt(unlisted))
        assertEquals(emptyList(), advisoryLinks(movingTag))
        assertEquals(null, lastCheckedAt(movingTag))

        val sent = requestsTo("POST", "/osv/v1/querybatch").filter { suffix in it.body }
            .flatMap { jsonMapper.readTree(it.body).path("queries").values() }
            .map { Triple(it.path("package").path("ecosystem").asString(), it.path("package").path("name").asString(), it.path("version").takeIf { v -> !v.isMissingNode }?.asString()) }
        assertEquals(
            listOf(
                Triple("GitHub Actions", actionName, null),
                Triple("GitHub Actions", actionName, null),
                Triple("GitHub Actions", lintName, null),
                Triple("GitHub Actions", lintName, null),
                Triple("GitHub Actions", "Azure/setup-kubectl", null),
                Triple("npm", npmName, "1.0.0"),
            ),
            sent,
        )
        assertEquals(1, requestsTo("GET", "/osv/v1/vulns/$actionId").size)
        assertEquals("GitHub Actions", advisory(actionId).ecosystem)
        assertEquals(actionName, advisory(actionId).packageName)
        assertEquals("Azure/setup-kubectl", advisory(kubectlId).packageName)
    }

    @Test
    fun `changed and withdrawn GitHub Actions advisories unlink, other ecosystems keep their links`() {
        val suffix = unique("u").removePrefix("u-")
        val actionName = "acme-$suffix/deploy"
        val npmName = "acme-npm-$suffix"
        val action = technology("package", "GitHub Actions", actionName, "1.5.0")
        val otherAction = technology("package", "GitHub Actions", actionName, "0.9.0")
        val npmPackage = npm(npmName, "1.0.0")
        val narrowedId = "GHSA-${unique("narrowed")}"
        val withdrawnId = "GHSA-${unique("withdrawn")}"
        val vanishedId = "GHSA-${unique("vanished")}"
        val npmId = "GHSA-${unique("npmkept")}"
        val wide = listOf("introduced" to "0", "fixed" to "2.0.0")
        serveQueryBatch { pkg, _ ->
            when (pkg) {
                actionName -> listOf(narrowedId to "2026-05-01T00:00:00Z", withdrawnId to "2026-05-01T00:00:00Z", vanishedId to "2026-05-01T00:00:00Z")
                npmName -> listOf(npmId to "2026-05-01T00:00:00Z")
                else -> emptyList()
            }
        }
        serveVulns(
            mapOf(
                narrowedId to actionVulnJson(narrowedId, actionName, wide, modified = "2026-05-01T00:00:00Z"),
                withdrawnId to actionVulnJson(withdrawnId, actionName, wide, modified = "2026-05-01T00:00:00Z"),
                vanishedId to actionVulnJson(vanishedId, actionName, wide, modified = "2026-05-01T00:00:00Z"),
                npmId to vulnJson(npmId, npmName),
            ),
        )
        matching.matchTechnologies(listOf(action, otherAction, npmPackage))
        assertEquals(setOf(narrowedId, withdrawnId, vanishedId), advisoryLinks(action).toSet())
        assertEquals(setOf(narrowedId, withdrawnId, vanishedId), advisoryLinks(otherAction).toSet())
        assertEquals(listOf(npmId), advisoryLinks(npmPackage))

        serveQueryBatch { pkg, _ ->
            when (pkg) {
                actionName -> listOf(narrowedId to "2026-06-01T00:00:00Z", withdrawnId to "2026-06-01T00:00:00Z")
                else -> emptyList()
            }
        }
        serveVulns(
            mapOf(
                narrowedId to actionVulnJson(narrowedId, actionName, listOf("introduced" to "0", "fixed" to "1.0.0"), modified = "2026-06-01T00:00:00Z"),
                withdrawnId to actionVulnJson(withdrawnId, actionName, wide, modified = "2026-06-01T00:00:00Z", withdrawn = "2026-06-01T00:00:00Z"),
            ),
        )
        val matches = matching.matchTechnologies(listOf(action, otherAction, npmPackage))

        assertEquals(emptyList(), matches)
        assertEquals(emptyList(), advisoryLinks(action))
        assertEquals(listOf(narrowedId), advisoryLinks(otherAction))
        assertEquals(listOf(npmId), advisoryLinks(npmPackage))
    }

    @Test
    fun `GitHub Actions advisories without details neither link nor remove existing links`() {
        val suffix = unique("f").removePrefix("f-")
        val actionName = "acme-$suffix/flaky"
        val action = technology("package", "GitHub Actions", actionName, "1.0.0")
        val linkedId = "GHSA-${unique("linked")}"
        serveQueryBatch { pkg, _ -> if (pkg == actionName) listOf(linkedId to "2026-05-01T00:00:00Z") else emptyList() }
        serveVulns(mapOf(linkedId to actionVulnJson(linkedId, actionName, listOf("introduced" to "0"), modified = "2026-05-01T00:00:00Z")))
        matching.matchTechnologies(listOf(action))
        assertEquals(listOf(linkedId), advisoryLinks(action))

        val unknownId = "GHSA-${unique("unknown")}"
        serveQueryBatch { pkg, _ -> if (pkg == actionName) listOf(linkedId to "2026-05-01T00:00:00Z", unknownId to "2026-05-01T00:00:00Z") else emptyList() }
        matching.matchTechnologies(listOf(action))

        assertEquals(listOf(linkedId), advisoryLinks(action))
    }

    @Test
    fun `versionless GitHub Actions are not queried`() {
        val name = "acme-${unique("tag").removePrefix("tag-")}/setup"
        val movingTag = technology("package", "GitHub Actions", name, "")

        val matches = matching.matchTechnologies(listOf(movingTag))

        assertEquals(emptyList(), matches)
        assertTrue(requestsTo("POST", "/osv/v1/querybatch").none { name in it.body })
        assertEquals(null, lastCheckedAt(movingTag))
    }
}
