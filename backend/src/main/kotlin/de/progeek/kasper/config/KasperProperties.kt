package de.progeek.kasper.config

import jakarta.validation.Valid
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Positive
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.validation.annotation.Validated
import java.nio.file.Path
import java.time.Duration

@Validated
@ConfigurationProperties(prefix = "kasper")
data class KasperProperties(
    @field:NotBlank val baseUrl: String,
    val hookDir: Path,
    @field:Pattern(regexp = "\\s*(v[0-9]+)?\\s*", message = "must look like v1, v2, ...")
    val hookVersion: String? = null,
    @field:Pattern(regexp = "\\s*([0-9a-fA-F]{64})?\\s*", message = "must be 64 hexadecimal characters")
    val hookSha256: String? = null,
    @field:Valid val mail: Mail,
    @field:Valid val ingest: Ingest,
    @field:Valid val osv: Osv,
    @field:Valid val eol: Eol,
    @field:Valid val jobs: Jobs,
    @field:Valid val retention: Retention = Retention(),
) {
    fun link(pathAndQuery: String): String = baseUrl.trimEnd('/') + pathAndQuery

    data class Mail(
        @field:NotBlank val from: String,
        @field:Email val replyTo: String? = null,
    )

    data class Ingest(
        @field:Positive val maxPayloadBytes: Long,
        @field:Positive val rateLimitPerMinute: Int,
    )

    data class Osv(
        @field:NotBlank val baseUrl: String,
        @field:NotBlank val feedBaseUrl: String,
    )

    data class Eol(
        @field:NotBlank val baseUrl: String,
    )

    data class Jobs(
        @field:NotBlank val dailyCron: String,
        @field:NotBlank val mailCron: String,
        @field:NotBlank val retentionCron: String = "0 0 5 * * *",
    )

    data class Retention(
        val unverifiedAccounts: Duration = Duration.ofDays(7),
        val notifications: Duration = Duration.ofDays(90),
        val scans: Duration = Duration.ofDays(180),
    ) {
        init {
            require(!unverifiedAccounts.isNegative && !unverifiedAccounts.isZero) { "kasper.retention.unverified-accounts must be positive" }
            require(!notifications.isNegative && !notifications.isZero) { "kasper.retention.notifications must be positive" }
            require(!scans.isNegative && !scans.isZero) { "kasper.retention.scans must be positive" }
        }
    }
}
