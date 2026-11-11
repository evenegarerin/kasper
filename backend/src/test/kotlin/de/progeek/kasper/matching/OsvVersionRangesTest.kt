package de.progeek.kasper.matching

import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OsvVersionRangesTest {

    private val mapper = JsonMapper.builder().build()
    private val actions = "GitHub Actions"

    private fun version(value: String): RangeVersion = assertNotNull(RangeVersion.parse(value), value)

    private fun vuln(name: String, affected: String, extra: String = ""): JsonNode = mapper.readTree(
        """{"id":"GHSA-test-test-test",$extra"affected":[{"package":{"ecosystem":"GitHub Actions","name":"$name"},$affected}]}""",
    )

    private fun range(vararg events: String, type: String = "ECOSYSTEM") =
        """"ranges":[{"type":"$type","events":[${events.joinToString(",")}]}]"""

    @Test
    fun `versions compare numerically with missing parts padded with zero`() {
        assertEquals(0, version("41").compareTo(version("41.0.0")))
        assertEquals(version("41"), version("41.0"))
        assertTrue(version("41.0.1") > version("41"))
        assertTrue(version("45.0.8") < version("46.0.1"))
        assertTrue(version("2.10.0") > version("2.9.9"))
        assertTrue(version("10") > version("9.99.99"))
        assertEquals(version("v4.1.2"), version("4.1.2"))
        assertEquals(version("V4.1.2"), version("4.1.2"))
        assertEquals(version("1.0.0+build.5"), version("1.0.0"))
        assertTrue(version("99999999999999999999.0") > version("9999999999999999999.0"))
    }

    @Test
    fun `pre-releases follow semver ordering`() {
        val ordered = listOf("1.0.0-alpha", "1.0.0-alpha.1", "1.0.0-alpha.beta", "1.0.0-beta", "1.0.0-beta.2", "1.0.0-beta.11", "1.0.0-rc.1", "1.0.0")
        ordered.zipWithNext().forEach { (lower, higher) -> assertTrue(version(lower) < version(higher), "$lower < $higher") }
        assertTrue(version("1.0-rc.1") < version("1.0.0"))
        assertTrue(version("1.0.0-rc.1") > version("0.9.9"))
    }

    @Test
    fun `refs that are not versions do not parse`() {
        listOf("", "main", "release/v1", "v", "1.", "1..2", "abc123def", "1.0.0-", "latest", "v1.x").forEach { assertNull(RangeVersion.parse(it), it) }
    }

    @Test
    fun `tj-actions changed-files 45 point 0 point 8 is inside 0 to 46 point 0 point 1, the fix is not`() {
        val advisory = vuln("tj-actions/changed-files", range("""{"introduced":"0"}""", """{"fixed":"46.0.1"}"""))
        assertTrue(OsvVersionRanges.affects(advisory, actions, "tj-actions/changed-files", "45.0.8"))
        assertTrue(OsvVersionRanges.affects(advisory, actions, "tj-actions/changed-files", "1.0.0"))
        assertFalse(OsvVersionRanges.affects(advisory, actions, "tj-actions/changed-files", "46.0.1"))
        assertFalse(OsvVersionRanges.affects(advisory, actions, "tj-actions/changed-files", "47.0.0"))
        assertFalse(OsvVersionRanges.affects(advisory, actions, "tj-actions/branch-names", "45.0.8"))
    }

    @Test
    fun `a fix given as a bare major is padded`() {
        val advisory = vuln("tj-actions/changed-files", range("""{"introduced":"0"}""", """{"fixed":"41"}"""))
        assertTrue(OsvVersionRanges.affects(advisory, actions, "tj-actions/changed-files", "40.2.9"))
        assertFalse(OsvVersionRanges.affects(advisory, actions, "tj-actions/changed-files", "41.0.0"))
        assertFalse(OsvVersionRanges.affects(advisory, actions, "tj-actions/changed-files", "41.0.1"))
    }

    @Test
    fun `last_affected includes its own version`() {
        val advisory = vuln("njzjz/wenxian", range("""{"introduced":"0"}""", """{"last_affected":"0.3.1"}"""))
        assertTrue(OsvVersionRanges.affects(advisory, actions, "njzjz/wenxian", "0.3.1"))
        assertTrue(OsvVersionRanges.affects(advisory, actions, "njzjz/wenxian", "0.3.0"))
        assertFalse(OsvVersionRanges.affects(advisory, actions, "njzjz/wenxian", "0.3.2"))
    }

    @Test
    fun `a range starting above zero excludes earlier versions`() {
        val advisory = vuln("actions/download-artifact", range("""{"introduced":"4.0.0"}""", """{"fixed":"4.1.3"}"""))
        assertFalse(OsvVersionRanges.affects(advisory, actions, "actions/download-artifact", "3.9.9"))
        assertTrue(OsvVersionRanges.affects(advisory, actions, "actions/download-artifact", "4.0.0"))
        assertTrue(OsvVersionRanges.affects(advisory, actions, "actions/download-artifact", "4.1.2"))
        assertFalse(OsvVersionRanges.affects(advisory, actions, "actions/download-artifact", "4.1.3"))
    }

    @Test
    fun `an open-ended range affects every later version`() {
        val advisory = vuln("github/codeql-action", range("""{"introduced":"2.26.11"}"""))
        assertTrue(OsvVersionRanges.affects(advisory, actions, "github/codeql-action", "3.27.0"))
        assertFalse(OsvVersionRanges.affects(advisory, actions, "github/codeql-action", "2.26.10"))
    }

    @Test
    fun `several events and ranges in one entry are all evaluated`() {
        val advisory = vuln(
            "rlespinasse/github-slug-action",
            """"ranges":[
                {"type":"ECOSYSTEM","events":[{"introduced":"0"},{"fixed":"1.1.1"},{"introduced":"2.0.0"},{"fixed":"2.1.1"}]},
                {"type":"SEMVER","events":[{"introduced":"4.0.0"},{"fixed":"4.4.1"}]}
            ]""",
        )
        listOf("1.1.0", "2.0.0", "2.1.0", "4.0.0", "4.4.0").forEach { assertTrue(OsvVersionRanges.affects(advisory, actions, "rlespinasse/github-slug-action", it), it) }
        listOf("1.1.1", "1.9.9", "2.1.1", "3.0.0", "4.4.1").forEach { assertFalse(OsvVersionRanges.affects(advisory, actions, "rlespinasse/github-slug-action", it), it) }
    }

    @Test
    fun `events are evaluated in version order regardless of their order in the record`() {
        val advisory = vuln("acme/action", range("""{"fixed":"2.0.0"}""", """{"introduced":"1.0.0"}"""))
        assertTrue(OsvVersionRanges.affects(advisory, actions, "acme/action", "1.5.0"))
        assertFalse(OsvVersionRanges.affects(advisory, actions, "acme/action", "0.9.0"))
    }

    @Test
    fun `explicit version lists match with or without a leading v`() {
        val advisory = vuln(
            "tmatens/compose-lint",
            """"ranges":[{"type":"GIT","repo":"https://github.com/tmatens/compose-lint","events":[{"introduced":"60c091c7cc8f86c6b0c5954031097364fea0a201"},{"fixed":"2d42617e4c6416f797bbfc6a057950131fa02df3"}]}],
               "versions":["v0.31.0","v0.30.0","0.29.0"]""",
        )
        assertTrue(OsvVersionRanges.affects(advisory, actions, "tmatens/compose-lint", "0.31.0"))
        assertTrue(OsvVersionRanges.affects(advisory, actions, "tmatens/compose-lint", "v0.30.0"))
        assertTrue(OsvVersionRanges.affects(advisory, actions, "tmatens/compose-lint", "0.29.0"))
        assertFalse(OsvVersionRanges.affects(advisory, actions, "tmatens/compose-lint", "0.32.0"))
    }

    @Test
    fun `a moving major tag listed as a version matches only that exact version`() {
        val advisory = vuln("reviewdog/action-setup", """"versions":["1"]""")
        assertTrue(OsvVersionRanges.affects(advisory, actions, "reviewdog/action-setup", "1"))
        assertFalse(OsvVersionRanges.affects(advisory, actions, "reviewdog/action-setup", "1.3.0"))
    }

    @Test
    fun `affected entries are matched by folded, aliased and owner-and-repository names`() {
        val ranged = range("""{"introduced":"0"}""", """{"fixed":"3"}""")
        assertTrue(OsvVersionRanges.affects(vuln("Azure/setup-kubectl", ranged), actions, "azure/setup-kubectl", "2.0.0"))
        assertTrue(OsvVersionRanges.affects(vuln("super-linter/super-linter/slim", ranged), actions, "super-linter/super-linter", "2.0.0"))
        assertTrue(OsvVersionRanges.affects(vuln("https://github.com/pytorch/pytorch/.github/actions/filter-test-configs", ranged), actions, "pytorch/pytorch", "2.0.0"))
        assertFalse(OsvVersionRanges.affects(vuln("super-linter/super-linter", ranged), actions, "super-linter/super-linter-extra", "2.0.0"))
        val npm = mapper.readTree("""{"id":"x","affected":[{"package":{"ecosystem":"npm","name":"acme/action"},${ranged}}]}""")
        assertFalse(OsvVersionRanges.affects(npm, actions, "acme/action", "2.0.0"))
    }

    @Test
    fun `unparseable versions, unparseable events, GIT-only ranges and withdrawn advisories link nothing`() {
        val ranged = range("""{"introduced":"0"}""", """{"fixed":"46.0.1"}""")
        assertFalse(OsvVersionRanges.affects(vuln("acme/action", ranged), actions, "acme/action", "main"))
        assertFalse(OsvVersionRanges.affects(vuln("acme/action", range("""{"introduced":"0"}""", """{"fixed":"next"}""")), actions, "acme/action", "1.0.0"))
        assertFalse(OsvVersionRanges.affects(vuln("acme/action", range("""{"introduced":"0"}""", """{"fixed":"abc"}""", type = "GIT")), actions, "acme/action", "1.0.0"))
        assertFalse(OsvVersionRanges.affects(vuln("acme/action", ranged, extra = """"withdrawn":"2026-01-01T00:00:00Z","""), actions, "acme/action", "1.0.0"))
        assertFalse(OsvVersionRanges.affects(vuln("acme/action", """"ranges":[]"""), actions, "acme/action", "1.0.0"))
    }

    @Test
    fun `only GitHub Actions are evaluated locally`() {
        assertTrue(OsvVersionRanges.evaluatesLocally("GitHub Actions"))
        listOf("npm", "Maven", "PyPI", "Go", "crates.io", "Packagist", "RubyGems", "NuGet", "SwiftURL", "Pub", "github actions")
            .forEach { assertFalse(OsvVersionRanges.evaluatesLocally(it), it) }
    }
}
