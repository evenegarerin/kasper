package de.progeek.kasper.matching

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OsvEcosystemsTest {

    @Test
    fun `PHP, Ruby, dotnet and Rust packages are matched against OSV`() {
        assertTrue(OsvEcosystems.ALL.containsAll(listOf("Packagist", "RubyGems", "NuGet", "crates.io")))
        assertFalse("packagist" in OsvEcosystems.ALL)
        assertFalse("nuget" in OsvEcosystems.ALL)
        assertFalse("composer" in OsvEcosystems.ALL)
    }

    @Test
    fun `Packagist names are queried in lowercase, other names as stored`() {
        assertEquals("laravel/framework", OsvEcosystems.queryName("Packagist", "Laravel/Framework"))
        assertEquals("Newtonsoft.Json", OsvEcosystems.queryName("NuGet", "Newtonsoft.Json"))
        assertEquals("ActionPack", OsvEcosystems.queryName("RubyGems", "ActionPack"))
        assertEquals("serde_json", OsvEcosystems.queryName("crates.io", "serde_json"))
    }

    @Test
    fun `NuGet and Packagist names compare case-insensitively, RubyGems and crates exactly`() {
        assertTrue(OsvEcosystems.sameName("NuGet", "Newtonsoft.Json", "newtonsoft.json"))
        assertTrue(OsvEcosystems.sameName("Packagist", "laravel/framework", "Laravel/Framework"))
        assertFalse(OsvEcosystems.sameName("RubyGems", "rails", "Rails"))
        assertFalse(OsvEcosystems.sameName("crates.io", "tokio", "Tokio"))
        assertFalse(OsvEcosystems.sameName("NuGet", "Newtonsoft.Json", null))
        assertEquals(OsvNameFolding.LOWERCASE, OsvEcosystems.nameFolding("NuGet"))
        assertEquals(OsvNameFolding.EXACT, OsvEcosystems.nameFolding("nuget"))
    }

    @Test
    fun `PyPI names compare by PEP 503 normalisation and are queried as stored`() {
        assertTrue(OsvEcosystems.sameName("PyPI", "django", "Django"))
        assertTrue(OsvEcosystems.sameName("PyPI", "zope.interface", "zope-interface"))
        assertTrue(OsvEcosystems.sameName("PyPI", "Zope__Interface", "zope.-interface"))
        assertFalse(OsvEcosystems.sameName("PyPI", "zopeinterface", "zope-interface"))
        assertEquals("zope-interface", OsvEcosystems.foldName("PyPI", "Zope._Interface"))
        assertEquals("Zope.Interface", OsvEcosystems.queryName("PyPI", "Zope.Interface"))
        assertEquals(OsvNameFolding.PEP_503, OsvEcosystems.nameFolding("PyPI"))
    }

    @Test
    fun `Magento product metapackage is queried under the name OSV files its advisories under`() {
        assertEquals("magento/community-edition", OsvEcosystems.queryName("Packagist", "magento/product-community-edition"))
        assertEquals("magento/community-edition", OsvEcosystems.queryName("Packagist", "Magento/Product-Community-Edition"))
        assertEquals("magento/product-enterprise-edition", OsvEcosystems.queryName("Packagist", "magento/product-enterprise-edition"))
        assertEquals(listOf("magento/product-community-edition"), OsvEcosystems.storedNamesQueriedAs("Packagist", "Magento/Community-Edition"))
        assertEquals(emptyList(), OsvEcosystems.storedNamesQueriedAs("npm", "magento/community-edition"))
        assertEquals(emptyList(), OsvEcosystems.storedNamesQueriedAs("Packagist", "laravel/framework"))
        assertTrue(OsvEcosystems.sameName("Packagist", "magento/community-edition", "magento/product-community-edition"))
    }

    @Test
    fun `Swift and Dart packages are matched against OSV under SwiftURL and Pub`() {
        assertTrue(OsvEcosystems.ALL.containsAll(listOf("SwiftURL", "Pub")))
        assertFalse("swifturl" in OsvEcosystems.ALL)
        assertFalse("Swift" in OsvEcosystems.ALL)
        assertFalse("pub" in OsvEcosystems.ALL)
        assertEquals(OsvNameFolding.LOWERCASE, OsvEcosystems.nameFolding("SwiftURL"))
        assertEquals(OsvNameFolding.LOWERCASE, OsvEcosystems.nameFolding("Pub"))
    }

    @Test
    fun `Pub names are queried in lowercase`() {
        assertEquals("shared_preferences", OsvEcosystems.queryName("Pub", "Shared_Preferences"))
        assertEquals("dio", OsvEcosystems.queryName("Pub", "dio"))
        assertTrue(OsvEcosystems.sameName("Pub", "dio", "Dio"))
        assertFalse(OsvEcosystems.sameName("Pub", "dio", "dio_http2_adapter"))
    }

    @Test
    fun `SwiftURL names are queried as stored unless OSV files them under another casing`() {
        assertEquals("github.com/apple/swift-nio", OsvEcosystems.queryName("SwiftURL", "github.com/apple/swift-nio"))
        assertEquals("github.com/vapor/vapor", OsvEcosystems.queryName("SwiftURL", "github.com/vapor/vapor"))
        assertEquals("github.com/sparkle-project/Sparkle", OsvEcosystems.queryName("SwiftURL", "github.com/sparkle-project/sparkle"))
        assertEquals("github.com/sparkle-project/Sparkle", OsvEcosystems.queryName("SwiftURL", "github.com/sparkle-project/Sparkle"))
        assertEquals("github.com/weichsel/ZIPFoundation", OsvEcosystems.queryName("SwiftURL", "github.com/weichsel/ZipFoundation"))
        assertEquals("github.com/migueldeicaza/SwiftTerm", OsvEcosystems.queryName("SwiftURL", "github.com/migueldeicaza/swiftterm"))
        assertEquals("github.com/marmelroy/Zip", OsvEcosystems.queryName("SwiftURL", "github.com/marmelroy/zip"))
        assertTrue(OsvEcosystems.sameName("SwiftURL", "github.com/sparkle-project/Sparkle", "github.com/sparkle-project/sparkle"))
        assertTrue(OsvEcosystems.sameName("SwiftURL", "github.com/Apple/Swift-NIO", "github.com/apple/swift-nio"))
        assertFalse(OsvEcosystems.sameName("SwiftURL", "github.com/apple/swift-nio", "github.com/apple/swift-nio-ssl"))
        assertEquals(emptyList(), OsvEcosystems.storedNamesQueriedAs("SwiftURL", "github.com/apple/swift-nio"))
        assertEquals(listOf("github.com/sparkle-project/sparkle"), OsvEcosystems.storedNamesQueriedAs("SwiftURL", "github.com/sparkle-project/Sparkle"))
    }

    @Test
    fun `GitHub Actions are matched under the OSV ecosystem name with a space`() {
        assertEquals("GitHub Actions", OsvEcosystems.GITHUB_ACTIONS)
        assertTrue("GitHub Actions" in OsvEcosystems.ALL)
        assertFalse("github-actions" in OsvEcosystems.ALL)
        assertFalse("githubactions" in OsvEcosystems.ALL)
        assertFalse("GitHubActions" in OsvEcosystems.ALL)
        assertEquals(OsvNameFolding.LOWERCASE, OsvEcosystems.nameFolding("GitHub Actions"))
    }

    @Test
    fun `GitHub Actions are queried in lowercase unless OSV files them under another casing`() {
        assertEquals("tj-actions/changed-files", OsvEcosystems.queryName("GitHub Actions", "tj-actions/changed-files"))
        assertEquals("actions/download-artifact", OsvEcosystems.queryName("GitHub Actions", "Actions/Download-Artifact"))
        assertEquals("reviewdog/action-setup", OsvEcosystems.queryName("GitHub Actions", "reviewdog/action-setup"))
        assertEquals("Azure/setup-kubectl", OsvEcosystems.queryName("GitHub Actions", "azure/setup-kubectl"))
        assertEquals("SonarSource/sonarqube-scan-action", OsvEcosystems.queryName("GitHub Actions", "sonarsource/sonarqube-scan-action"))
        assertEquals("SHAdd0WTAka/Zen-Ai-Pentest", OsvEcosystems.queryName("GitHub Actions", "shadd0wtaka/zen-ai-pentest"))
        assertTrue(OsvEcosystems.sameName("GitHub Actions", "Azure/setup-kubectl", "azure/setup-kubectl"))
        assertTrue(OsvEcosystems.sameName("GitHub Actions", "TJ-Actions/Changed-Files", "tj-actions/changed-files"))
        assertFalse(OsvEcosystems.sameName("GitHub Actions", "tj-actions/changed-files", "tj-actions/branch-names"))
        assertEquals(listOf("azure/setup-kubectl"), OsvEcosystems.storedNamesQueriedAs("GitHub Actions", "Azure/setup-kubectl"))
    }

    @Test
    fun `GitHub Actions advisories filed under a sub-path or URL look up the owner and repository`() {
        assertEquals(listOf("tj-actions/changed-files"), OsvEcosystems.storedNameCandidates("GitHub Actions", "tj-actions/changed-files"))
        assertEquals(
            listOf("super-linter/super-linter/slim", "super-linter/super-linter"),
            OsvEcosystems.storedNameCandidates("GitHub Actions", "super-linter/super-linter/slim"),
        )
        assertEquals(
            listOf("acme/workflows/.github/workflows/build.yml", "acme/workflows"),
            OsvEcosystems.storedNameCandidates("GitHub Actions", "acme/workflows/.github/workflows/build.yml"),
        )
        assertEquals(
            listOf("https://github.com/pytorch/pytorch/.github/actions/filter-test-configs", "pytorch/pytorch"),
            OsvEcosystems.storedNameCandidates("GitHub Actions", "https://github.com/pytorch/pytorch/.github/actions/filter-test-configs"),
        )
        assertEquals(listOf("Azure/setup-kubectl", "azure/setup-kubectl"), OsvEcosystems.storedNameCandidates("GitHub Actions", "Azure/setup-kubectl"))
        assertEquals(listOf("standalone"), OsvEcosystems.storedNameCandidates("GitHub Actions", "standalone"))
        assertEquals(listOf("acme/lib/sub"), OsvEcosystems.storedNameCandidates("Packagist", "acme/lib/sub"))
    }
}
