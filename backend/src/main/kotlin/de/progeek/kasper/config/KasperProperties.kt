package de.progeek.kasper.config

import jakarta.validation.Valid
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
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
    /** Directory with the static hook files served under the `/hook` path (`KASPER_HOOK_DIR`). */
    val hookDir: Path,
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
