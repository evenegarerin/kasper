package de.progeek.kasper.notification

import de.progeek.kasper.hook.HookInfoService
import de.progeek.kasper.hook.HookUnavailableException
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock

/**
 * Tells users whose most recent scan came from an outdated pre-push hook that a new version is available.
 * The latest version is the one the server currently advertises via [HookInfoService] (`kasper.hook-version`, only
 * while its script is available and verified), so notices go out only once users can actually install it. Each user is notified at most once per version
 * (table `hook_update_notice`); the mail itself goes through the outbox (`hook_update`).
 */
@Service
class HookVersionService(
    private val notices: HookUpdateNoticeRepository,
    private val outbox: NotificationOutbox,
    private val hookInfo: HookInfoService,
    private val transactionTemplate: TransactionTemplate,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(cron = "\${kasper.jobs.daily-cron}")
    @SchedulerLock(name = "hook-update-notice")
    fun notifyOutdatedHooks() {
        val latest = advertisedVersion()
        if (latest == null) {
            log.info("The current hook version is not available; skipping hook update notices")
            return
        }
        notifyOutdatedUsers(latest)
    }

    /** `N` of the hook version `v<N>` that `GET /api/hook` currently advertises, or null if it is unavailable. */
    fun advertisedVersion(): Int? = try {
        hookInfo.current().version.removePrefix("v").toIntOrNull()
    } catch (_: HookUnavailableException) {
        null
    }

    fun notifyOutdatedUsers(latest: Int): Int {
        val outdated = notices.findLatestScannerVersionPerUser()
            .filter { (_, version) -> isOlderThan(version, latest) }
            .map { it.first }
        var notified = 0
        outdated.forEach { userId ->
            val queued = transactionTemplate.execute {
                val inserted = notices.insertIfAbsent(userId, latest, clock.instant())
                if (inserted) outbox.enqueue(userId, NotificationKind.HOOK_UPDATE, HookUpdatePayload(latest))
                inserted
            }
            if (queued == true) notified++
        }
        if (notified > 0) log.info("Queued hook update notices (v{}) for {} users", latest, notified)
        return notified
    }

    companion object {
        private val HOOK_SCANNER_VERSION = Regex("hook-v(\\d{1,9})")

        fun hookVersionOf(scannerVersion: String): Int? =
            HOOK_SCANNER_VERSION.matchEntire(scannerVersion)?.groupValues?.get(1)?.toIntOrNull()

        fun isOlderThan(scannerVersion: String, latest: Int): Boolean =
            hookVersionOf(scannerVersion)?.let { it < latest } ?: false
    }
}
