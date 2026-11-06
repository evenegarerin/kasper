package de.progeek.kasper.ingest

import de.progeek.kasper.IntegrationTest
import de.progeek.kasper.web.ApiException
import org.junit.jupiter.api.DynamicContainer.dynamicContainer
import org.junit.jupiter.api.DynamicNode
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readBytes
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * Contract test between the pre-push hook script and the ingest endpoint: every golden payload the hook's own
 * tests expect (`hook/test/cases/<case>/expected.json` at the repo root) must be accepted by the same validator
 * as `POST /api/v1/scans` ([ScanPayloadParser], schema `scan-v1.json`) and map onto [ScanPayload].
 */
class HookGoldenPayloadsTest : IntegrationTest() {

    @Autowired
    private lateinit var parser: ScanPayloadParser

    @Autowired
    private lateinit var jsonMapper: JsonMapper

    @TestFactory
    fun `hook golden payloads are valid scan-v1 payloads`(): List<DynamicNode> {
        val goldens = findGoldens()
        if (goldens.isEmpty()) {
            fail("No hook golden payloads found: expected ${CASES_DIR.toAbsolutePath().normalize()}/<case>/expected.json")
        }
        return goldens.map { file ->
            val case = file.parent.name
            dynamicContainer(case, listOf(
                dynamicTest("is accepted by ScanPayloadParser (scan-v1 schema and semantic checks)") {
                    val payload = try {
                        parser.parse(file.readBytes())
                    } catch (e: ApiException) {
                        fail("$file rejected: ${e.code}: ${e.message}")
                    }
                    assertEquals(ScanPayloadParser.SUPPORTED_SCHEMA_VERSION, payload.schemaVersion)
                },
                dynamicTest("maps onto the ScanPayload model") {
                    // Separate from parse(), which hides Jackson's details; this reports the offending property.
                    jsonMapper.readValue(file.readBytes(), ScanPayload::class.java)
                },
            ))
        }
    }

    private fun findGoldens(): List<Path> {
        if (!CASES_DIR.isDirectory()) return emptyList()
        return CASES_DIR.listDirectoryEntries()
            .filter { it.isDirectory() }
            .map { it.resolve("expected.json") }
            .filter { it.isRegularFile() && Files.isReadable(it) }
            .sortedBy { it.parent.name }
    }

    private companion object {
        /** Relative to `backend/`, the Gradle test working directory. */
        val CASES_DIR: Path = Path.of("..", "hook", "test", "cases")
    }
}
