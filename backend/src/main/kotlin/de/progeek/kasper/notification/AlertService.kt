package de.progeek.kasper.notification

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * Fans newly detected problems of stored technologies out to every affected user: one `alert` row per user
 * (EVERY_SCAN / FINDINGS_ONLY) or one `digest_item` row (DAILY_DIGEST); OFF repositories are skipped.
 */
@Service
class AlertService(
    private val findings: FindingsRepository,
    private val settings: NotificationSettingsService,
    private val outbox: NotificationOutbox,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Alerts for newly linked (technology, advisory) pairs. */
    @Transactional
    fun alertNewAdvisories(matches: Collection<NewAdvisoryMatch>) {
        if (matches.isEmpty()) return
        val advisories = findings.findAdvisories(matches.map { it.advisoryId }.toSet())
        val advisoriesByTechnology = matches.groupBy({ it.technologyId }, { advisories[it.advisoryId] })
            .mapValues { (_, refs) -> refs.filterNotNull() }
        fanOut(advisoriesByTechnology.keys) { technology, usage ->
            advisoriesByTechnology[technology.id].orEmpty().map { advisory ->
                usage.toItem(AlertItem.VULNERABILITY, technology, advisory = advisory)
            }
        }
    }

    /** Alerts for technologies that just became end-of-life. */
    @Transactional
    fun alertEolTransitions(technologyIds: Collection<Long>) {
        if (technologyIds.isEmpty()) return
        val eol = findings.findEol(technologyIds)
        fanOut(eol.keys) { technology, usage ->
            listOf(usage.toItem(AlertItem.EOL, technology, eol = eol.getValue(technology.id)))
        }
    }

    private fun fanOut(technologyIds: Set<Long>, itemsFor: (TechnologyRef, AffectedBranch) -> List<AlertItem>) {
        if (technologyIds.isEmpty()) return
        val technologies = findings.findTechnologies(technologyIds)
        val usages = findings.findAffectedBranches(technologyIds)
        val modes = HashMap<Pair<Long, Long>, NotificationMode>()
        var users = 0
        usages.groupBy { it.userId }.forEach { (userId, userUsages) ->
            val alerts = mutableListOf<AlertItem>()
            val digest = mutableListOf<AlertItem>()
            userUsages.forEach { usage ->
                val technology = technologies[usage.technologyId] ?: return@forEach
                val mode = modes.getOrPut(userId to usage.repositoryId) { settings.effectiveMode(userId, usage.repositoryId) }
                val target = when (mode) {
                    NotificationMode.OFF -> return@forEach
                    NotificationMode.DAILY_DIGEST -> digest
                    NotificationMode.EVERY_SCAN, NotificationMode.FINDINGS_ONLY -> alerts
                }
                target += itemsFor(technology, usage)
            }
            if (alerts.isNotEmpty()) outbox.enqueue(userId, NotificationKind.ALERT, AlertPayload(alerts))
            if (digest.isNotEmpty()) outbox.enqueue(userId, NotificationKind.DIGEST_ITEM, DigestItemPayload(alerts = digest))
            if (alerts.isNotEmpty() || digest.isNotEmpty()) users++
        }
        log.info("Queued alerts for {} technologies to {} users", technologyIds.size, users)
    }

    private fun AffectedBranch.toItem(
        type: String,
        technology: TechnologyRef,
        advisory: AdvisoryRef? = null,
        eol: EolRef? = null,
    ) = AlertItem(
        type = type,
        repositoryId = repositoryId,
        repoName = repoName,
        branchId = branchId,
        branchName = branchName,
        technology = technology,
        advisory = advisory,
        eol = eol,
    )
}
