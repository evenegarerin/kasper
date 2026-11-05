package de.progeek.kasper.matching

import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OsvAdvisoriesTest {

    private val mapper = JsonMapper.builder().build()
    private val now = Instant.parse("2026-11-05T12:00:00Z")

    @Test
    fun `maps fields from the matching affected entry`() {
        val raw = """
            {"id":"GHSA-aaaa-bbbb-cccc","modified":"2026-09-10T03:47:55.238868Z","summary":"Prototype pollution",
             "database_specific":{"severity":"critical"},
             "references":[{"type":"WEB","url":"https://w"},{"type":"ADVISORY","url":"https://a1"},{"type":"ADVISORY","url":"https://a2"}],
             "affected":[{"package":{"ecosystem":"RubyGems","name":"lodash-rails"}},
                         {"package":{"ecosystem":"npm","name":"lodash-es"}},
                         {"package":{"ecosystem":"npm","name":"lodash"}}]}
        """
        val record = OsvAdvisories.toRecord(mapper.readTree(raw), raw, "npm", "lodash", now)
        assertEquals("GHSA", record.source)
        assertEquals("npm", record.ecosystem)
        assertEquals("lodash", record.packageName)
        assertEquals("Prototype pollution", record.summary)
        assertEquals("CRITICAL", record.severity)
        assertEquals("https://a1", record.url)
        assertEquals(Instant.parse("2026-09-10T03:47:55.238868Z"), record.modifiedAt)
    }

    @Test
    fun `falls back to details, ecosystem entry and null severity`() {
        val details = "x".repeat(400)
        val raw = """{"id":"PYSEC-2024-1","details":"$details","affected":[{"package":{"ecosystem":"PyPI","name":"Django"}}]}"""
        val record = OsvAdvisories.toRecord(mapper.readTree(raw), raw, "PyPI", "django", now)
        assertEquals("PYSEC", record.source)
        assertEquals("Django", record.packageName)
        assertEquals(300, record.summary.length)
        assertNull(record.severity)
        assertNull(record.url)
        assertEquals(now, record.modifiedAt)
    }

    @Test
    fun `affected package names are filtered by ecosystem`() {
        val raw = """{"id":"CVE-1","affected":[{"package":{"ecosystem":"npm","name":"a"}},{"package":{"ecosystem":"PyPI","name":"b"}},{"package":{"ecosystem":"npm","name":"c"}}]}"""
        assertEquals(setOf("a", "c"), OsvAdvisories.affectedPackageNames(mapper.readTree(raw), "npm"))
        assertEquals("CVE", OsvAdvisories.sourceOf("CVE-2024-1"))
    }
}
