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
        val advisoriesByComponent = matches.groupBy({ it.componentId }, { advisories[it.advisoryId] })
            .mapValues { (_, refs) -> refs.filterNotNull() }
        fanOut(advisoriesByComponent.keys) { component, usage ->
            advisoriesByComponent[component.id].orEmpty().map { advisory ->
                usage.toItem(AlertItem.VULNERABILITY, component, advisory = advisory)
            }
        }
    }

    @Transactional
    fun alertEolTransitions(componentIds: Collection<Long>) {
        if (componentIds.isEmpty()) return
        val eol = findings.findEol(componentIds)
        fanOut(eol.keys) { component, usage ->
            listOf(usage.toItem(AlertItem.EOL, component, eol = eol.getValue(component.id)))
        }
    }

    private fun fanOut(componentIds: Set<Long>, itemsFor: (ComponentRef, AffectedBranch) -> List<AlertItem>) {
        if (componentIds.isEmpty()) return
        val components = findings.findComponents(componentIds)
        val usages = findings.findAffectedBranches(componentIds)
        val modes = HashMap<Pair<Long, Long>, NotificationMode>()
        var users = 0
        usages.groupBy { it.userId }.forEach { (userId, userUsages) ->
            val items = userUsages.flatMap { usage ->
                val component = components[usage.componentId] ?: return@flatMap emptyList()
                val mode = modes.getOrPut(userId to usage.repositoryId) { settings.effectiveMode(userId, usage.repositoryId) }
                if (mode == NotificationMode.OFF) emptyList() else itemsFor(component, usage)
            }
            if (items.isNotEmpty()) {
                outbox.enqueue(userId, NotificationKind.ALERT, AlertPayload(items))
                users++
            }
        }
        log.info("Queued warnings for {} components to {} users", componentIds.size, users)
    }

    private fun AffectedBranch.toItem(
        type: String,
        component: ComponentRef,
        advisory: AdvisoryRef? = null,
        eol: EolRef? = null,
    ) = AlertItem(
        type = type,
        repositoryId = repositoryId,
        repoName = repoName,
        branchId = branchId,
        branchName = branchName,
        component = component,
        advisory = advisory,
        eol = eol,
    )
}
