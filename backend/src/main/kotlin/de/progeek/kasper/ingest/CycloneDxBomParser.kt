package de.progeek.kasper.ingest

import com.networknt.schema.Error
import de.progeek.kasper.ingest.IngestErrors.invalidPayload
import org.cyclonedx.exception.ParseException
import org.cyclonedx.model.Bom
import org.cyclonedx.parsers.JsonParser
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

@Component
class CycloneDxBomParser(private val jsonMapper: JsonMapper) {

    private val bomParser = JsonParser()

    fun parse(body: ByteArray, hints: RepositoryHints = RepositoryHints()): ParsedBom {
        val document: JsonNode = try {
            jsonMapper.readTree(body)
        } catch (_: JacksonException) {
            throw invalidPayload("Request body is not valid JSON")
        }
        if (!document.isObject) throw invalidPayload("Request body must be a JSON object")

        if (document.textAt(BOM_FORMAT) != CYCLONEDX) throw invalidPayload("$BOM_FORMAT must be \"$CYCLONEDX\"")
        val specVersion = document.textAt(SPEC_VERSION)
        if (specVersion !in CycloneDxSchemas.SUPPORTED_SPEC_VERSIONS) {
            throw invalidPayload(
                "Unsupported $SPEC_VERSION; supported are ${CycloneDxSchemas.SUPPORTED_SPEC_VERSIONS.joinToString(", ")}",
            )
        }
        checkNotNull(specVersion)

        val errors = CycloneDxSchemas.validate(document, specVersion)
        if (errors.isNotEmpty()) throw invalidPayload("Not a valid CycloneDX $specVersion BOM: " + describe(errors))

        val bom: Bom = try {
            bomParser.parse(body)
        } catch (e: ParseException) {
            throw invalidPayload("Not a valid CycloneDX $specVersion BOM: ${(e.cause?.message ?: e.message).orEmpty().take(MAX_ECHO)}")
        }
        return CycloneDxScanMapper.map(bom, specVersion, hints)
    }

    private fun JsonNode.textAt(field: String): String? = get(field)?.takeIf { it.isString }?.stringValue()

    private fun describe(errors: List<Error>): String {
        val shown = errors.take(MAX_REPORTED_ERRORS).joinToString("; ") { it.toString().take(MAX_ECHO) }
        val more = if (errors.size > MAX_REPORTED_ERRORS) " (and ${errors.size - MAX_REPORTED_ERRORS} more)" else ""
        return shown + more
    }

    private companion object {
        const val BOM_FORMAT = "bomFormat"
        const val SPEC_VERSION = "specVersion"
        const val CYCLONEDX = "CycloneDX"
        const val MAX_REPORTED_ERRORS = 5
        const val MAX_ECHO = 300
    }
}
