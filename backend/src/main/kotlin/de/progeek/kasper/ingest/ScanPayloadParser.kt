package de.progeek.kasper.ingest

import com.networknt.schema.Error
import com.networknt.schema.Schema
import de.progeek.kasper.common.ScanSchema
import de.progeek.kasper.web.ApiException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

@Component
class ScanPayloadParser(private val jsonMapper: JsonMapper) {

    private val schema: Schema = ScanSchema.payload

    fun parse(body: ByteArray): ScanPayload {
        val tree: JsonNode = try {
            jsonMapper.readTree(body)
        } catch (_: JacksonException) {
            throw invalid("Request body is not valid JSON")
        }

        val errors = schema.validate(tree) { context -> ScanSchema.assertFormats(context) }
        val exceededLimits = errors.filter { it.keyword in LIMIT_KEYWORDS }
        if (exceededLimits.isNotEmpty()) throw tooLarge("Payload exceeds a size limit: " + describe(exceededLimits))
        if (errors.isNotEmpty()) throw invalid(describe(errors))

        val payload = try {
            jsonMapper.treeToValue(tree, ScanPayload::class.java)
        } catch (_: JacksonException) {
            throw invalid("Payload does not match the scan schema")
        }
        checkSemantics(payload)
        return payload
    }

    private fun describe(errors: List<Error>): String {
        val shown = errors.take(MAX_REPORTED_ERRORS).joinToString("; ") { it.toString() }
        val more = if (errors.size > MAX_REPORTED_ERRORS) " (and ${errors.size - MAX_REPORTED_ERRORS} more)" else ""
        return shown + more
    }

    private fun checkSemantics(payload: ScanPayload) {
        if (payload.schemaVersion != SUPPORTED_SCHEMA_VERSION) {
            throw invalid("Unsupported schemaVersion ${payload.schemaVersion}; expected $SUPPORTED_SCHEMA_VERSION")
        }
        val ids = HashSet<String>(payload.technologies.size * 2)
        payload.technologies.forEach { node ->
            if (!ids.add(node.id)) throw invalid("Duplicate technology id '${node.id.take(MAX_ECHO)}'")
        }
        payload.technologies.forEach { node ->
            node.dependsOn.orEmpty().forEach { ref ->
                if (ref !in ids) {
                    throw invalid("Technology '${node.id.take(MAX_ECHO)}' depends on unknown id '${ref.take(MAX_ECHO)}'")
                }
            }
        }
        if (containsNulCharacter(payload)) throw invalid("Strings must not contain the NUL character (U+0000)")
        if (RemoteUrlNormalizer.normalize(payload.repository.remoteUrl).isEmpty()) {
            throw invalid("repository.remoteUrl is empty")
        }
    }

    private fun containsNulCharacter(payload: ScanPayload): Boolean {
        val fixed = listOf(
            payload.scanner.version, payload.scanner.os, payload.scanner.arch, payload.author.email,
            payload.repository.remoteUrl, payload.repository.branch, payload.repository.commit,
        )
        if (fixed.any { it.hasNul() }) return true
        return payload.technologies.any { node ->
            node.id.hasNul() || node.kind.hasNul() || node.ecosystem.hasNul() || node.name.hasNul() ||
                node.version.hasNul() || node.purl.hasNul() || node.dependsOn.orEmpty().any { it.hasNul() }
        }
    }

    private fun String?.hasNul(): Boolean = this != null && indexOf(NUL) >= 0

    private fun invalid(message: String) = ApiException(HttpStatus.BAD_REQUEST, "invalid_payload", message)

    private fun tooLarge(message: String) = ApiException(HttpStatus.CONTENT_TOO_LARGE, "payload_too_large", message)

    companion object {
        const val SCHEMA_PATH = ScanSchema.PATH
        const val SUPPORTED_SCHEMA_VERSION = 1
        private const val MAX_REPORTED_ERRORS = 5
        private const val MAX_ECHO = 100
        private const val NUL = '\u0000'
        private val LIMIT_KEYWORDS = setOf("maxItems", "maxLength")
    }
}
