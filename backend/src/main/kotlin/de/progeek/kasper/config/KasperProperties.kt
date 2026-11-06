package de.progeek.kasper.config

import jakarta.validation.Valid
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Positive
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.validation.annotation.Validated
import java.nio.file.Path

/**
 * Application settings under `kasper.*`. Defaults for non-secret values live in `application.yml`;
 * required environment variables are checked at startup by [RequiredEnvironmentPostProcessor].
 */
@Validated
@ConfigurationProperties(prefix = "kasper")
data class KasperProperties(
    /** Public frontend URL used to build links in mails (`APP_BASE_URL`). */
    @field:NotBlank val baseUrl: String,
    /** Directory with the released hook scripts, `<version>/script.sh`, served under `/hook` (`KASPER_HOOK_DIR`). */
    val hookDir: Path,
    /**
     * Current hook version offered to users, e.g. `v1` (`KASPER_HOOK_VERSION`); blank means `v1`.
     * Its script is `<hookDir>/<version>/script.sh`.
     */
    @field:Pattern(regexp = "\\s*(v[0-9]+)?\\s*", message = "must look like v1, v2, ...")
    val hookVersion: String? = null,
    /**
     * Expected snippet SHA-256 of the current hook script, 64 hex characters (`KASPER_HOOK_SHA256`).
     * Blank means the hash is computed from the file without verification (development).
     */
    @field:Pattern(regexp = "\\s*([0-9a-fA-F]{64})?\\s*", message = "must be 64 hexadecimal characters")
    val hookSha256: String? = null,
    @field:Valid val mail: Mail,
    @field:Valid val ingest: Ingest,
    @field:Valid val osv: Osv,
    @field:Valid val eol: Eol,
    @field:Valid val jobs: Jobs,
) {
    /** Builds an absolute frontend link, e.g. `link("/verify?token=x")`. */
    fun link(pathAndQuery: String): String = baseUrl.trimEnd('/') + pathAndQuery

    data class Mail(
        /** Sender address (`MAIL_FROM`). */
        @field:NotBlank val from: String,
        /** Optional Reply-To address (`MAIL_REPLY_TO`); blank means no Reply-To header. */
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

    /** Spring cron expressions (6 fields). Use `-` to disable a job. */
    data class Jobs(
        @field:NotBlank val osvCron: String,
        @field:NotBlank val eolCron: String,
        @field:NotBlank val digestCron: String,
        @field:NotBlank val mailCron: String,
    )
}
