package de.progeek.kasper.notification

import de.progeek.kasper.hook.HookInfoService
import de.progeek.kasper.hook.HookUnavailableException
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock

@Service
class HookVersionService(
    private val notices: HookUpdateNoticeRepository,
    private val outbox: NotificationOutbox,
    private val settings: NotificationSettingsService,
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

    fun advertisedVersion(): Int? = try {
        hookInfo.current().version.removePrefix("v").toIntOrNull()
    } catch (_: HookUnavailableException) {
        null
    }

    fun notifyOutdatedUsers(latest: Int): Int {
        val outdated = notices.findLatestScannerVersionPerUser()
            .filter { (_, version) -> isOlderThan(version, latest) }
            .map { it.first }
        val unsubscribed = settings.usersWithGlobalOff(outdated)
        var notified = 0
        outdated.filterNot { it in unsubscribed }.forEach { userId ->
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
