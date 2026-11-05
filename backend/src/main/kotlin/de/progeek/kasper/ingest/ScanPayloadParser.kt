package de.progeek.kasper.ingest

import com.networknt.schema.Schema
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SpecificationVersion
import de.progeek.kasper.web.ApiException
import org.springframework.core.io.ClassPathResource
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.util.Locale

/**
 * Parses and validates scanner payloads against `schema/scan-v1.json` plus the rules JSON Schema can't express
 * (unique node ids, resolvable `dependsOn`). Every failure is a 400 `invalid_payload`.
 */
@Component
class ScanPayloadParser(private val jsonMapper: JsonMapper) {

    private val schema: Schema = ClassPathResource(SCHEMA_PATH).inputStream.use { input ->
        SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(input)
    }

    fun parse(body: ByteArray): ScanPayload {
        val tree: JsonNode = try {
            jsonMapper.readTree(body)
        } catch (_: JacksonException) {
            // Never echo parser details: they may contain parts of the body.
            throw invalid("Request body is not valid JSON")
        }

        val errors = schema.validate(tree) { context ->
            context.executionConfig { it.formatAssertionsEnabled(true).locale(Locale.ENGLISH) }
        }
        if (errors.isNotEmpty()) {
            val shown = errors.take(MAX_REPORTED_ERRORS).joinToString("; ") { it.toString() }
            val more = if (errors.size > MAX_REPORTED_ERRORS) " (and ${errors.size - MAX_REPORTED_ERRORS} more)" else ""
            throw invalid(shown + more)
        }

        val payload = try {
            jsonMapper.treeToValue(tree, ScanPayload::class.java)
        } catch (_: JacksonException) {
            throw invalid("Payload does not match the scan schema")
        }
        checkSemantics(payload)
        return payload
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
        if (RemoteUrlNormalizer.normalize(payload.repository.remoteUrl).isEmpty()) {
            throw invalid("repository.remoteUrl is empty")
        }
    }

    private fun invalid(message: String) = ApiException(HttpStatus.BAD_REQUEST, "invalid_payload", message)

    companion object {
        const val SCHEMA_PATH = "schema/scan-v1.json"
        const val SUPPORTED_SCHEMA_VERSION = 1
        private const val MAX_REPORTED_ERRORS = 5
        private const val MAX_ECHO = 100
    }
}
