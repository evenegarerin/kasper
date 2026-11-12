package de.progeek.kasper.ingest

import de.progeek.kasper.web.ApiException
import org.springframework.http.HttpStatus

internal object IngestErrors {

    fun invalidPayload(message: String) = ApiException(HttpStatus.BAD_REQUEST, "invalid_payload", message)

    fun payloadTooLarge(message: String) = ApiException(HttpStatus.CONTENT_TOO_LARGE, "payload_too_large", message)

    fun limitExceeded(field: String, maxCharacters: Int) =
        payloadTooLarge("Payload exceeds a size limit: $field exceeds $maxCharacters characters")

    fun checkLength(value: String?, maxCharacters: Int, field: String) {
        if (value != null && value.codePointCount(0, value.length) > maxCharacters) throw limitExceeded(field, maxCharacters)
    }
}
