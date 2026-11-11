package de.progeek.kasper.notification

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class AlertService(
    private val findings: FindingsRepository,
    private val settings: NotificationSettingsService,
    private val outbox: NotificationOutbox,
) {
    private val log = LoggerFactory.getLogger(javaClass)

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
            val items = userUsages.flatMap { usage ->
                val technology = technologies[usage.technologyId] ?: return@flatMap emptyList()
                val mode = modes.getOrPut(userId to usage.repositoryId) { settings.effectiveMode(userId, usage.repositoryId) }
                if (mode == NotificationMode.OFF) emptyList() else itemsFor(technology, usage)
            }
            if (items.isNotEmpty()) {
                outbox.enqueue(userId, NotificationKind.ALERT, AlertPayload(items))
                users++
            }
        }
        log.info("Queued warnings for {} technologies to {} users", technologyIds.size, users)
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
