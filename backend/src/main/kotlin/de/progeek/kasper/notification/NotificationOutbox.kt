package de.progeek.kasper.notification

import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import java.time.Clock

/** Writes typed payloads into the `notification` outbox. Call inside the caller's transaction. */
@Component
class NotificationOutbox(
    private val notifications: NotificationRepository,
    private val jsonMapper: JsonMapper,
    private val clock: Clock,
) {
    fun enqueue(userId: Long, kind: String, payload: Any): Long =
        notifications.insert(userId, kind, jsonMapper.writeValueAsString(payload), clock.instant())
}

/** Stable hash of a set of findings: sorted `technologyId:advisoryId` and `technologyId:eol` entries. */
internal object FindingsFingerprint {

    fun of(findings: List<Finding>): String {
        val entries = findings.flatMap { finding ->
            val technologyId = finding.technology.id
            finding.advisories.map { "$technologyId:${it.id}" } + listOfNotNull(finding.eol?.let { "$technologyId:eol" })
        }
        return sha256(entries.sorted().joinToString("\n"))
    }

    /** Fingerprint of "no findings"; used when a branch has no stored report state yet. */
    val EMPTY: String = of(emptyList())

    private fun sha256(value: String): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
