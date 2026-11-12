package de.progeek.kasper.common

import com.networknt.schema.InputFormat
import com.networknt.schema.Schema
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SpecificationVersion
import tools.jackson.databind.node.JsonNodeFactory
import java.util.Locale

object EmailAddressRule {

    const val MAX_LENGTH = 254

    private val schema: Schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
        .getSchema("""{"type":"string","maxLength":$MAX_LENGTH,"format":"email"}""", InputFormat.JSON)

    fun isValid(email: String): Boolean =
        schema.validate(JsonNodeFactory.instance.stringNode(email)) { context ->
            context.executionConfig { it.formatAssertionsEnabled(true).locale(Locale.ENGLISH) }
        }.isEmpty()
}
