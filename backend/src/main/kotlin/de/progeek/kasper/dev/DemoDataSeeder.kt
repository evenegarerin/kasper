package de.progeek.kasper.dev

import de.progeek.kasper.config.RequiredEnvironmentPostProcessor
import de.progeek.kasper.ingest.ScanIngestService
import de.progeek.kasper.ingest.ScanPayloadParser
import de.progeek.kasper.repo.RepoService
import de.progeek.kasper.token.ApiTokenService
import de.progeek.kasper.user.UserService
import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.context.annotation.Profile
import org.springframework.core.env.Environment
import org.springframework.core.env.Profiles
import org.springframework.core.io.ClassPathResource
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Component

/**
 * Seeds a demo account for local development (`just dev` starts the backend with the `dev` profile):
 * a verified user, a known API token named `demo` and, if the user has no repositories yet, two scans of
 * `kasper-demo/shop` (branches `main` and `feature/upgrade-deps`) that produce OSV and end-of-life findings.
 *
 * Idempotent: creates only what is missing and never changes existing data (an existing user keeps its password).
 * Refuses to run when the `prod` profile is active as well. Never logs the password or the token.
 */
@Component
@Profile(DemoDataSeeder.DEV_PROFILE)
class DemoDataSeeder(
    private val properties: DemoProperties,
    private val environment: Environment,
    private val userService: UserService,
    private val passwordEncoder: PasswordEncoder,
    private val apiTokenService: ApiTokenService,
    private val repoService: RepoService,
    private val scanIngestService: ScanIngestService,
    private val scanPayloadParser: ScanPayloadParser,
) : ApplicationRunner {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun run(args: ApplicationArguments) {
        seed()
    }

    /** Runs the seeding; returns what was created, or null if seeding was skipped. */
    fun seed(): Result? {
        if (environment.acceptsProfiles(Profiles.of(RequiredEnvironmentPostProcessor.PRODUCTION_PROFILE))) {
            log.warn("Demo data seeding skipped: the prod profile is active")
            return null
        }
        val email = properties.email?.trim().orEmpty()
        val password = properties.password.orEmpty()
        val apiToken = properties.apiToken?.trim().orEmpty()
        val missing = buildList {
            if (email.isEmpty()) add(EMAIL_VARIABLE)
            if (password.isBlank()) add(PASSWORD_VARIABLE)
            if (apiToken.isEmpty()) add(TOKEN_VARIABLE)
        }
        if (missing.isNotEmpty()) {
            log.warn("Demo data seeding skipped: environment variable(s) not set: {}", missing.joinToString(", "))
            return null
        }
        if (!ApiTokenService.isWellFormed(apiToken)) {
            log.warn("Demo data seeding skipped: {} must be kspr_ followed by 43 base64url characters", TOKEN_VARIABLE)
            return null
        }

        val (userId, userCreated) = findOrCreateUser(email, password)
        val tokenCreated = apiTokenService.createWithValueIfAbsent(userId, TOKEN_NAME, apiToken)
        val scansIngested = if (repoService.list(userId).isEmpty()) ingestDemoScans(userId, email) else 0

        val result = Result(userCreated, tokenCreated, scansIngested)
        if (result.createdAnything) {
            log.info(
                "Demo data seeded for {} (user created: {}, token created: {}, scans ingested: {})",
                email, userCreated, tokenCreated, scansIngested,
            )
        } else {
            log.info("Demo data already present for {}; nothing seeded", email)
        }
        return result
    }

    private fun findOrCreateUser(email: String, password: String): Pair<Long, Boolean> {
        val found = userService.findEmail(email)
        if (found != null) {
            warnIfUnverified(found.userId)
            return found.userId to false
        }
        val passwordHash = checkNotNull(passwordEncoder.encode(password))
        userService.createVerifiedUser(email, passwordHash)?.let { return it to true }
        // Registered concurrently between the lookup and the insert.
        val existing = checkNotNull(userService.findEmail(email)) { "Demo user could neither be found nor created" }
        return existing.userId to false
    }

    private fun warnIfUnverified(userId: Long) {
        if (!userService.isPrimaryEmailVerified(userId)) {
            log.warn("Demo account exists but its primary email is not verified; left unchanged")
        }
    }

    private fun ingestDemoScans(userId: Long, email: String): Int {
        DEMO_SCANS.forEach { path ->
            val payload = scanPayloadParser.parse(ClassPathResource(path).inputStream.use { it.readAllBytes() })
            scanIngestService.ingest(userId, payload.copy(author = payload.author.copy(email = email)))
        }
        return DEMO_SCANS.size
    }

    data class Result(val userCreated: Boolean, val tokenCreated: Boolean, val scansIngested: Int) {
        val createdAnything: Boolean get() = userCreated || tokenCreated || scansIngested > 0
    }

    companion object {
        const val DEV_PROFILE = "dev"
        const val TOKEN_NAME = "demo"
        private const val EMAIL_VARIABLE = "DEMO_USER_EMAIL"
        private const val PASSWORD_VARIABLE = "DEMO_USER_PASSWORD"
        private const val TOKEN_VARIABLE = "DEMO_API_TOKEN"

        /** Scanner payloads of the demo repository, ingested in this order. */
        val DEMO_SCANS = listOf("dev/demo-scan-main.json", "dev/demo-scan-feature-upgrade-deps.json")
    }
}
