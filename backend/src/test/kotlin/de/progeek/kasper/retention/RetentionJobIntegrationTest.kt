package de.progeek.kasper.retention

import de.progeek.kasper.auth.PasswordResetService
import de.progeek.kasper.ingest.IngestRetentionService
import de.progeek.kasper.matching.TechnologyGraphTest
import de.progeek.kasper.notification.HookUpdatePayload
import de.progeek.kasper.notification.NotificationKind
import de.progeek.kasper.notification.NotificationOutbox
import de.progeek.kasper.user.UserService
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RetentionJobIntegrationTest : TechnologyGraphTest() {

    @Autowired
    lateinit var job: RetentionJob

    @Autowired
    lateinit var userService: UserService

    @Autowired
    lateinit var passwordResets: PasswordResetService

    @Autowired
    lateinit var outbox: NotificationOutbox

    @Autowired
    lateinit var ingestRetention: IngestRetentionService

    private fun ago(duration: Duration) = Instant.now().minus(duration).atOffset(ZoneOffset.UTC)

    private fun days(n: Long) = Duration.ofDays(n)

    private fun userCreated(age: Duration, verified: Boolean): TestUser {
        val user = createUser()
        jdbc.sql("UPDATE users SET created_at = :at WHERE id = :id").param("at", ago(age)).param("id", user.id).update()
        if (!verified) {
            jdbc.sql("UPDATE user_email SET verified_at = NULL WHERE user_id = :id").param("id", user.id).update()
        }
        return user
    }

    private fun userExists(userId: Long): Boolean =
        jdbc.sql("SELECT count(*) FROM users WHERE id = :id").param("id", userId).query(Int::class.javaObjectType).single() == 1

    private fun emailIdOf(userId: Long): Long =
        jdbc.sql("SELECT id FROM user_email WHERE user_id = :id AND is_primary").param("id", userId)
            .query(Long::class.javaObjectType).single()

    private fun insertVerificationToken(userId: Long, expiresIn: Duration, used: Boolean = false): String {
        val hash = unique("verify-hash")
        jdbc.sql("INSERT INTO email_verification_token (token_hash, user_email_id, expires_at, used_at) VALUES (:h, :e, :x, :u)")
            .param("h", hash).param("e", emailIdOf(userId)).param("x", ago(expiresIn.negated()))
            .param("u", if (used) ago(Duration.ofMinutes(1)) else null).update()
        return hash
    }

    private fun insertResetToken(userId: Long, expiresIn: Duration): String {
        val hash = unique("reset-hash")
        jdbc.sql("INSERT INTO password_reset_token (token_hash, user_id, expires_at) VALUES (:h, :u, :x)")
            .param("h", hash).param("u", userId).param("x", ago(expiresIn.negated())).update()
        return hash
    }

    private fun exists(table: String, column: String, value: Any): Boolean =
        jdbc.sql("SELECT count(*) FROM $table WHERE $column = :v").param("v", value).query(Int::class.javaObjectType).single() > 0

    private fun notification(userId: Long, sentAgo: Duration?, failedAgo: Duration?): Long {
        val id = outbox.enqueue(userId, NotificationKind.HOOK_UPDATE, HookUpdatePayload(1))
        jdbc.sql("UPDATE notification SET created_at = :created, sent_at = :sent, failed_at = :failed WHERE id = :id")
            .param("created", ago(days(400)))
            .param("sent", sentAgo?.let(::ago))
            .param("failed", failedAgo?.let(::ago))
            .param("id", id)
            .update()
        return id
    }

    @Test
    fun `unverified accounts older than seven days are deleted, everything else stays`() {
        val oldUnverified = userCreated(days(8), verified = false)
        val youngUnverified = userCreated(days(6), verified = false)
        val oldVerified = userCreated(days(30), verified = true)
        val oldWithVerifiedSecondary = userCreated(days(30), verified = false)
        jdbc.sql("INSERT INTO user_email (user_id, email, is_primary, verified_at) VALUES (:u, :e, false, now())")
            .param("u", oldWithVerifiedSecondary.id).param("e", uniqueEmail()).update()
        val oldButJustReRegistered = userCreated(days(8), verified = false)
        insertVerificationToken(oldButJustReRegistered.id, Duration.ofHours(20))

        val deleted = userService.deleteUnverifiedUsersCreatedBefore(Instant.now().minus(days(7)))

        assertTrue(deleted >= 1)
        assertFalse(userExists(oldUnverified.id))
        assertTrue(userExists(youngUnverified.id))
        assertTrue(userExists(oldVerified.id))
        assertTrue(userExists(oldWithVerifiedSecondary.id))
        assertTrue(userExists(oldButJustReRegistered.id), "an unexpired verification link keeps the account")
    }

    @Test
    fun `expired verification and password reset tokens are deleted as soon as they expire`() {
        val user = createUser()
        val expiredVerification = insertVerificationToken(user.id, Duration.ofSeconds(-1))
        val validVerification = insertVerificationToken(user.id, Duration.ofHours(1))
        val usedValidVerification = insertVerificationToken(user.id, Duration.ofHours(1), used = true)
        val expiredReset = insertResetToken(user.id, Duration.ofSeconds(-1))
        val validReset = insertResetToken(user.id, Duration.ofMinutes(30))

        userService.deleteExpiredVerificationTokens()
        passwordResets.deleteExpiredTokens()

        assertFalse(exists("email_verification_token", "token_hash", expiredVerification))
        assertTrue(exists("email_verification_token", "token_hash", validVerification))
        assertTrue(exists("email_verification_token", "token_hash", usedValidVerification))
        assertFalse(exists("password_reset_token", "token_hash", expiredReset))
        assertTrue(exists("password_reset_token", "token_hash", validReset))
    }

    @Test
    fun `sent and failed notifications older than ninety days are deleted, pending ones never`() {
        val user = createUser()
        val oldSent = notification(user.id, sentAgo = days(91), failedAgo = null)
        val oldFailed = notification(user.id, sentAgo = null, failedAgo = days(91))
        val recentSent = notification(user.id, sentAgo = days(89), failedAgo = null)
        val recentFailed = notification(user.id, sentAgo = null, failedAgo = days(1))
        val oldPending = notification(user.id, sentAgo = null, failedAgo = null)

        outbox.deleteFinishedBefore(Instant.now().minus(days(90)))

        val remaining = notificationsOf(user.id).map { it.id }.toSet()
        assertFalse(oldSent in remaining)
        assertFalse(oldFailed in remaining)
        assertEquals(setOf(recentSent, recentFailed, oldPending), remaining)
    }

    @Test
    fun `scan history older than 180 days is deleted but each branch keeps its latest scan and current graph`() {
        val user = createUser()
        val branch = createBranch(createRepository(user.id))
        val technology = npm(unique("retained"), "1.0.0")
        val child = npm(unique("retained-child"), "1.0.0")
        use(branch, technology, child)
        jdbc.sql("INSERT INTO branch_edge (branch_id, parent_technology_id, child_technology_id) VALUES (:b, :p, :c)")
            .param("b", branch).param("p", technology).param("c", child).update()
        val veryOld = createScan(branch, "hook-v1", Instant.now().minus(days(400)))
        val old = createScan(branch, "hook-v1", Instant.now().minus(days(181)))
        val recent = createScan(branch, "hook-v1", Instant.now().minus(days(179)))
        val staleBranch = createBranch(createRepository(user.id))
        val onlyScanOfStaleBranch = createScan(staleBranch, "hook-v1", Instant.now().minus(days(500)))
        val staleOlder = createScan(staleBranch, "hook-v1", Instant.now().minus(days(600)))

        ingestRetention.deleteScansReceivedBefore(Instant.now().minus(days(180)))

        assertFalse(exists("scan", "id", veryOld))
        assertFalse(exists("scan", "id", old))
        assertTrue(exists("scan", "id", recent))
        assertTrue(exists("scan", "id", onlyScanOfStaleBranch), "the latest scan of a branch is kept regardless of age")
        assertFalse(exists("scan", "id", staleOlder))
        assertTrue(exists("branch_technology", "branch_id", branch))
        assertTrue(exists("branch_edge", "branch_id", branch))
    }

    @Test
    fun `orphaned technologies are deleted, referenced ones stay`() {
        val user = createUser()
        val branch = createBranch(createRepository(user.id))
        val used = npm(unique("used"), "1.0.0")
        val edgeParent = npm(unique("edge-parent"), "1.0.0")
        val edgeChild = npm(unique("edge-child"), "1.0.0")
        val orphan = npm(unique("orphan"), "1.0.0")
        use(branch, used)
        jdbc.sql("INSERT INTO branch_edge (branch_id, parent_technology_id, child_technology_id) VALUES (:b, :p, :c)")
            .param("b", branch).param("p", edgeParent).param("c", edgeChild).update()
        val advisoryId = unique("GHSA-orphan")
        jdbc.sql("INSERT INTO advisory (id, source, ecosystem, package, modified_at, raw) VALUES (:id, 'osv', 'npm', 'x', now(), '{}')")
            .param("id", advisoryId).update()
        jdbc.sql("INSERT INTO technology_advisory (technology_id, advisory_id) VALUES (:t, :a)").param("t", orphan).param("a", advisoryId).update()
        jdbc.sql("INSERT INTO technology_advisory (technology_id, advisory_id) VALUES (:t, :a)").param("t", used).param("a", advisoryId).update()

        assertTrue(ingestRetention.deleteOrphanedTechnologies() >= 1)

        assertFalse(exists("technology", "id", orphan))
        assertFalse(exists("technology_advisory", "technology_id", orphan))
        listOf(used, edgeParent, edgeChild).forEach { assertTrue(exists("technology", "id", it)) }
        assertTrue(exists("technology_advisory", "technology_id", used))
        assertTrue(exists("advisory", "id", advisoryId), "advisories are kept")
    }

    @Test
    fun `the job applies every rule and leaves current data alone`() {
        val current = createUser()
        val branch = createBranch(createRepository(current.id))
        val technology = npm(unique("job-current"), "1.0.0")
        use(branch, technology)
        val currentScan = createScan(branch)
        val pending = outbox.enqueue(current.id, NotificationKind.HOOK_UPDATE, HookUpdatePayload(5))
        val oldUnverified = userCreated(days(10), verified = false)
        val orphan = npm(unique("job-orphan"), "1.0.0")
        val oldSent = notification(current.id, sentAgo = days(100), failedAgo = null)

        job.run()

        assertTrue(userExists(current.id))
        assertFalse(userExists(oldUnverified.id))
        assertTrue(exists("scan", "id", currentScan))
        assertTrue(exists("technology", "id", technology))
        assertTrue(exists("branch_technology", "branch_id", branch))
        assertFalse(exists("technology", "id", orphan))
        assertTrue(exists("notification", "id", pending))
        assertFalse(exists("notification", "id", oldSent))
    }
}
