package de.progeek.kasper.matching

import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EolMatchingTest {

    private val node = listOf("22", "20", "18", "16").map { EolCycle(it, null, eolFlag = false, eolDate = null) }
    private val python = listOf("3.13", "3.12", "3", "2.7").map { EolCycle(it, null, eolFlag = false, eolDate = null) }
    private val debian = listOf(
        EolCycle("13", "Trixie", eolFlag = false, eolDate = null),
        EolCycle("12", "Bookworm", eolFlag = false, eolDate = null),
    )
    private val ubuntu = listOf(EolCycle("22.04", "Jammy Jellyfish", eolFlag = false, eolDate = null))

    @Test
    fun `numeric tag uses its leading number`() {
        assertEquals("18", EolCycles.select("18-alpine", node)?.cycle)
        assertEquals("20", EolCycles.select("20.11.1-bookworm-slim", node)?.cycle)
        assertEquals("18", EolCycles.select("v18.19.0", node)?.cycle)
    }

    @Test
    fun `longest dotted prefix wins`() {
        assertEquals("3.12", EolCycles.select("3.12.1", python)?.cycle)
        assertEquals("3.12", EolCycles.select("3.12", python)?.cycle)
        assertEquals("3", EolCycles.select("3.11.2", python)?.cycle)
        // "3.1" must not match "3.12" (prefix only at a dot boundary)
        assertNull(EolCycles.select("31", python))
    }

    @Test
    fun `codename tag matches cycle by codename`() {
        assertEquals("12", EolCycles.select("bookworm", debian)?.cycle)
        assertEquals("12", EolCycles.select("bookworm-slim", debian)?.cycle)
        assertEquals("22.04", EolCycles.select("jammy-20240111", ubuntu)?.cycle)
        assertNull(EolCycles.select("bullseye", debian))
    }

    @Test
    fun `latest, empty and unknown tags are skipped`() {
        assertNull(EolCycles.select("latest", node))
        assertNull(EolCycles.select("", node))
        assertNull(EolCycles.select("lts-alpine", node))
        assertNull(EolCycles.select("14", node))
    }

    @Test
    fun `product mapping`() {
        assertEquals("nodejs", EolProducts.productFor("runtime", "nodejs"))
        assertEquals("eclipse-temurin", EolProducts.productFor("runtime", "java"))
        assertEquals("nodejs", EolProducts.productFor("container-image", "node"))
        assertEquals("go", EolProducts.productFor("container-image", "library/golang"))
        assertEquals("postgresql", EolProducts.productFor("container-image", "docker.io/library/postgres"))
        assertEquals("eclipse-temurin", EolProducts.productFor("container-image", "openjdk"))
        assertNull(EolProducts.productFor("container-image", "ghcr.io/acme/app"))
        assertNull(EolProducts.productFor("package", "node"))
    }

    @Test
    fun `parses eol as date or boolean`() {
        val json = JsonMapper.builder().build().readTree(
            """[{"cycle":"20","eol":"2026-04-30"},{"cycle":"16","eol":true},{"cycle":"22","eol":false},{"cycle":3.12,"eol":"2028-10-31","codename":"x"}]""",
        )
        val cycles = EolClient.parseCycles(json)
        val today = LocalDate.parse("2026-11-05")
        assertEquals(listOf("20", "16", "22", "3.12"), cycles.map { it.cycle })
        assertTrue(cycles[0].isEol(today))
        assertTrue(cycles[1].isEol(today))
        assertFalse(cycles[2].isEol(today))
        assertFalse(cycles[3].isEol(today))
        assertTrue(EolCycle("x", null, eolFlag = false, eolDate = today).isEol(today))
    }
}
