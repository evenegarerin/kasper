package de.progeek.kasper.notification

import de.progeek.kasper.common.toDb
import de.progeek.kasper.config.KasperProperties
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name

/**
 * Tells users whose most recent scan came from an outdated pre-push hook that a new version is available.
 * The latest version is the highest `v<N>.sh` in `kasper.hook-dir`. Each user is notified at most once per version
 * (table `hook_update_notice`); the mail itself goes through the outbox (`hook_update`).
 */
@Service
class HookVersionService(
    private val jdbc: JdbcClient,
    private val outbox: NotificationOutbox,
    private val properties: KasperProperties,
    private val transactionTemplate: TransactionTemplate,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(cron = "\${kasper.jobs.eol-cron}")
    @SchedulerLock(name = "hook-update-notice")
    fun notifyOutdatedHooks() {
        val latest = latestVersion(properties.hookDir)
        if (latest == null) {
            log.info("No hook versions found in the hook directory; skipping hook update notices")
            return
        }
        notifyOutdatedUsers(latest)
    }

    /** Highest `N` of the `v<N>.sh` files in [dir], or null if there are none. */
    fun latestVersion(dir: Path): Int? {
        if (!dir.isDirectory()) return null
        return try {
            dir.listDirectoryEntries()
                .filter { Files.isRegularFile(it) }
                .mapNotNull { HOOK_FILE.matchEntire(it.name)?.groupValues?.get(1)?.toIntOrNull() }
                .maxOrNull()
        } catch (ex: IOException) {
            log.warn("Cannot list the hook directory: {}", ex.javaClass.simpleName)
            null
        }
    }

    /** Queues a `hook_update` notice for every user whose latest scan isn't from hook [latest]. Returns the count. */
    fun notifyOutdatedUsers(latest: Int): Int {
        val prefix = "v$latest-"
        val outdated = latestScannerVersions()
            .filter { (_, version) -> !version.startsWith("dev") && !version.startsWith(prefix) }
            .map { it.first }
        var notified = 0
        outdated.forEach { userId ->
            val queued = transactionTemplate.execute {
                val inserted = jdbc.sql(
                    """
                    INSERT INTO hook_update_notice (user_id, hook_version, created_at) VALUES (:userId, :version, :now)
                    ON CONFLICT DO NOTHING
                    """,
                )
                    .param("userId", userId)
                    .param("version", latest)
                    .param("now", clock.instant().toDb())
                    .update()
                if (inserted == 1) outbox.enqueue(userId, NotificationKind.HOOK_UPDATE, HookUpdatePayload(latest))
                inserted == 1
            }
            if (queued == true) notified++
        }
        if (notified > 0) log.info("Queued hook update notices (v{}) for {} users", latest, notified)
        return notified
    }

    /** (userId, scanner_version of the user's most recent scan). */
    private fun latestScannerVersions(): List<Pair<Long, String>> =
        jdbc.sql(
            """
            SELECT DISTINCT ON (r.user_id) r.user_id, s.scanner_version
            FROM scan s
            JOIN branch b ON b.id = s.branch_id
            JOIN repository r ON r.id = b.repository_id
            ORDER BY r.user_id, s.received_at DESC, s.id DESC
            """,
        )
            .query { rs, _ -> rs.getLong("user_id") to rs.getString("scanner_version") }
            .list()

    private companion object {
        val HOOK_FILE = Regex("v(\\d+)\\.sh")
    }
}
