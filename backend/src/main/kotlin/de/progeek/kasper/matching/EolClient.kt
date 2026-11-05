package de.progeek.kasper.matching

import de.progeek.kasper.config.KasperProperties
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.RestClient
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** One release cycle of an endoflife.date product. */
data class EolCycle(
    val cycle: String,
    val codename: String?,
    /** `eol: true` in the API. */
    val eolFlag: Boolean,
    /** `eol: "YYYY-MM-DD"` in the API. */
    val eolDate: LocalDate?,
) {
    fun isEol(today: LocalDate): Boolean = eolFlag || (eolDate != null && !eolDate.isAfter(today))
}

/** Thin adapter for the endoflife.date API (`kasper.eol.base-url`). */
@Component
class EolClient(
    builder: RestClient.Builder,
    properties: KasperProperties,
    private val jsonMapper: JsonMapper,
) {
    private val api = builder.clone().baseUrl(properties.eol.baseUrl.trimEnd('/')).build()

    /** `GET /{product}.json`; empty if the product is unknown (404). */
    fun cycles(product: String): List<EolCycle> {
        val body = try {
            api.get().uri("/{product}.json", product).accept(MediaType.APPLICATION_JSON).retrieve().body(String::class.java)
        } catch (ex: HttpClientErrorException.NotFound) {
            null
        } ?: return emptyList()
        return parseCycles(jsonMapper.readTree(body))
    }

    companion object {
        internal fun parseCycles(root: JsonNode): List<EolCycle> =
            root.mapNotNull { node ->
                val cycle = node.path("cycle").textOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val eol = node.path("eol")
                EolCycle(
                    cycle = cycle,
                    codename = node.path("codename").textOrNull()?.trim()?.takeIf { it.isNotEmpty() },
                    eolFlag = eol.isBoolean && eol.asBoolean(),
                    eolDate = eol.textOrNull()?.let {
                        try {
                            LocalDate.parse(it)
                        } catch (ex: DateTimeParseException) {
                            null
                        }
                    },
                )
            }
    }
}
