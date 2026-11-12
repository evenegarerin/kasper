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
    @field:Valid val rateLimit: RateLimits = RateLimits(),
    @field:Valid val apiTokens: ApiTokens = ApiTokens(),
    @field:Valid val feedRetry: FeedRetry = FeedRetry(),
) {
    fun link(pathAndQuery: String): String = baseUrl.trimEnd('/') + pathAndQuery

    data class Mail(
        @field:NotBlank val from: String,
        @field:Email val replyTo: String? = null,
    )

    data class Ingest(
        @field:Positive val maxPayloadBytes: Long,
        @field:Positive val rateLimitPerMinute: Int,
        @field:Positive val maxConcurrent: Int = 6,
        val bulkheadWait: Duration = Duration.ofSeconds(5),
        val bulkheadRetryAfter: Duration = Duration.ofSeconds(10),
    ) {
        init {
            require(!bulkheadWait.isNegative) { "kasper.ingest.bulkhead-wait must not be negative" }
            require(!bulkheadRetryAfter.isNegative && !bulkheadRetryAfter.isZero) { "kasper.ingest.bulkhead-retry-after must be positive" }
        }
    }

    data class ApiTokens(
        @field:Positive val maxPerUser: Int = 50,
    )

    data class Osv(
        @field:NotBlank val baseUrl: String,
        @field:NotBlank val feedBaseUrl: String,
    )

    data class Eol(
        @field:NotBlank val baseUrl: String,
    )

    data class FeedRetry(
        val maxRetries: Int = 3,
        val initialDelay: Duration = Duration.ofSeconds(2),
        val multiplier: Double = 3.0,
        val maxDelay: Duration = Duration.ofSeconds(30),
        val jitter: Duration = Duration.ofMillis(500),
        val maxRetryAfter: Duration = Duration.ofSeconds(60),
        val timeout: Duration = Duration.ofMinutes(2),
        @field:Positive val circuitOpenAfter: Int = 3,
        val circuitOpenFor: Duration = Duration.ofHours(1),
    ) {
        init {
            require(maxRetries in 0..10) { "kasper.feed-retry.max-retries must be between 0 and 10" }
            require(!initialDelay.isNegative && !initialDelay.isZero) { "kasper.feed-retry.initial-delay must be positive" }
            require(multiplier >= 1.0) { "kasper.feed-retry.multiplier must be at least 1" }
            require(maxDelay >= initialDelay) { "kasper.feed-retry.max-delay must not be shorter than initial-delay" }
            require(!jitter.isNegative && jitter <= initialDelay) { "kasper.feed-retry.jitter must be between 0 and initial-delay" }
            require(!maxRetryAfter.isNegative) { "kasper.feed-retry.max-retry-after must not be negative" }
            require(!timeout.isNegative && !timeout.isZero) { "kasper.feed-retry.timeout must be positive" }
            require(!circuitOpenFor.isNegative) { "kasper.feed-retry.circuit-open-for must not be negative" }
        }
    }

    data class Jobs(
        @field:NotBlank val dailyCron: String,
        @field:NotBlank val mailCron: String,
        @field:NotBlank val retentionCron: String = "0 0 5 * * *",
    )

    data class Retention(
        val unverifiedAccounts: Duration = Duration.ofDays(7),
        val notifications: Duration = Duration.ofDays(90),
        val scans: Duration = Duration.ofDays(180),
        val eventPublications: Duration = Duration.ofDays(7),
    ) {
        init {
            require(!unverifiedAccounts.isNegative && !unverifiedAccounts.isZero) { "kasper.retention.unverified-accounts must be positive" }
            require(!notifications.isNegative && !notifications.isZero) { "kasper.retention.notifications must be positive" }
            require(!scans.isNegative && !scans.isZero) { "kasper.retention.scans must be positive" }
            require(!eventPublications.isNegative && !eventPublications.isZero) { "kasper.retention.event-publications must be positive" }
        }
    }

    data class RateLimits(
        @field:Valid val mailPerAddress: Limit = Limit(5, Duration.ofHours(1)),
        @field:Valid val mailPerClient: Limit = Limit(20, Duration.ofHours(1)),
        @field:Valid val loginPerAccountAndClient: Limit = Limit(10, Duration.ofMinutes(15)),
        @field:Valid val loginPerAccount: Limit = Limit(50, Duration.ofHours(1)),
        @field:Valid val passwordPerClient: Limit = Limit(100, Duration.ofHours(1)),
        @field:Valid val passwordConfirmPerUser: Limit = Limit(10, Duration.ofMinutes(15)),
        @field:Valid val unsubscribePerClient: Limit = Limit(60, Duration.ofHours(1)),
    )

    data class Limit(
        @field:Positive val max: Int,
        val window: Duration,
    ) {
        init {
            require(!window.isNegative && !window.isZero) { "kasper.rate-limit.*.window must be positive" }
        }
    }
}
