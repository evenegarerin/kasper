package de.progeek.kasper.common

import com.networknt.schema.ExecutionContext
import com.networknt.schema.Schema
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SpecificationVersion
import org.springframework.core.io.ClassPathResource
import tools.jackson.databind.node.JsonNodeFactory
import java.util.Locale

object ScanSchema {

    const val PATH = "schema/scan-v1.json"
    private const val AUTHOR_EMAIL_POINTER = "/properties/author/properties/email"

    private val registry = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)

    val payload: Schema = ClassPathResource(PATH).inputStream.use { input -> registry.getSchema(input) }

    private val authorEmail: Schema = payload.schemaNode.at(AUTHOR_EMAIL_POINTER).let { node ->
        check(node.isObject) { "$PATH has no $AUTHOR_EMAIL_POINTER schema" }
        registry.getSchema(node)
    }

    fun assertFormats(context: ExecutionContext) {
        context.executionConfig { it.formatAssertionsEnabled(true).locale(Locale.ENGLISH) }
    }

    fun isValidAuthorEmail(email: String): Boolean =
        authorEmail.validate(JsonNodeFactory.instance.stringNode(email)) { context -> assertFormats(context) }.isEmpty()
}
