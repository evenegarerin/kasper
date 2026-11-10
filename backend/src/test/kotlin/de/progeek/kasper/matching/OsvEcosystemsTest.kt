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
        assertTrue(OsvEcosystems.hasCaseInsensitiveNames("NuGet"))
        assertFalse(OsvEcosystems.hasCaseInsensitiveNames("nuget"))
    }
}
