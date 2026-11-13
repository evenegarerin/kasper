package de.progeek.kasper.ingest

import com.networknt.schema.Error
import com.networknt.schema.Schema
import com.networknt.schema.SchemaLocation
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.dialect.Dialect
import com.networknt.schema.dialect.Dialects
import com.networknt.schema.keyword.NonValidationKeyword
import tools.jackson.databind.JsonNode
import java.util.concurrent.ConcurrentHashMap

object CycloneDxSchemas {

    val SUPPORTED_SPEC_VERSIONS = listOf("1.4", "1.5", "1.6", "1.7")

    private const val SCHEMA_ID_PREFIX = "http://cyclonedx.org/schema/"
    private const val BUNDLED_SCHEMA_PREFIX = "classpath:"

    private val dialect: Dialect = Dialect.builder(Dialects.getDraft7())
        .keyword(NonValidationKeyword("meta:enum"))
        .keyword(NonValidationKeyword("deprecated"))
        .build()

    private val registry: SchemaRegistry = SchemaRegistry.withDialect(dialect) { builder ->
        builder.schemaLoader { loader ->
            loader.fetchRemoteResources(false)
                .schemaIdResolvers { resolvers -> resolvers.mapPrefix(SCHEMA_ID_PREFIX, BUNDLED_SCHEMA_PREFIX) }
        }
    }

    private val schemas = ConcurrentHashMap<String, Schema>()

    fun validate(document: JsonNode, specVersion: String): List<Error> {
        require(specVersion in SUPPORTED_SPEC_VERSIONS) { "Unsupported CycloneDX spec version $specVersion" }
        return schemaFor(specVersion).validate(document) { context ->
            context.executionConfig { it.formatAssertionsEnabled(false) }
        }
    }

    private fun schemaFor(specVersion: String): Schema = schemas.computeIfAbsent(specVersion) { version ->
        registry.getSchema(SchemaLocation.of("${SCHEMA_ID_PREFIX}bom-$version.schema.json"))
    }
}
