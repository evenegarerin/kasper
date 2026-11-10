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
}
