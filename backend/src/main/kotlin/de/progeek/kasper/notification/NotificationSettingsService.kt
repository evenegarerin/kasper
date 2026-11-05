package de.progeek.kasper.notification

import de.progeek.kasper.web.ApiException
import de.progeek.kasper.web.NotFoundException
import jakarta.validation.Valid
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

private const val MODE_PATTERN = "EVERY_SCAN|FINDINGS_ONLY|DAILY_DIGEST|OFF"
private const val MODE_MESSAGE = "must be one of EVERY_SCAN, FINDINGS_ONLY, DAILY_DIGEST, OFF"

/** Request and response body of `/api/notification-settings`. Modes are validated as strings for a clear 400. */
data class NotificationSettings(
    @field:NotNull @field:Pattern(regexp = MODE_PATTERN, message = MODE_MESSAGE)
    val defaultMode: String?,
    @field:NotNull @field:Valid // type-argument @Valid would need -Xemit-jvm-type-annotations
    val repos: List<RepositoryNotificationSetting>?,
)

data class RepositoryNotificationSetting(
    @field:NotNull
    val repositoryId: Long?,
    @field:NotNull @field:Pattern(regexp = MODE_PATTERN, message = MODE_MESSAGE)
    val mode: String?,
)

@Service
class NotificationSettingsService(private val settings: NotificationSettingsRepository) {

    @Transactional(readOnly = true)
    fun get(userId: Long): NotificationSettings =
        NotificationSettings(
            defaultMode = (settings.findDefault(userId) ?: NotificationMode.DEFAULT).name,
            repos = settings.findRepositoryOverrides(userId),
        )

    /** Stores the default and replaces all per-repository overrides. Repositories must belong to the user. */
    @Transactional
    fun replace(userId: Long, request: NotificationSettings): NotificationSettings {
        val defaultMode = NotificationMode.valueOf(requireNotNull(request.defaultMode))
        val overrides = request.repos.orEmpty().map {
            requireNotNull(it.repositoryId) to NotificationMode.valueOf(requireNotNull(it.mode))
        }
        val repositoryIds = overrides.map { it.first }.toSet()
        if (repositoryIds.size != overrides.size) {
            throw ApiException(HttpStatus.BAD_REQUEST, "validation_failed", "repos: each repository may appear only once")
        }
        if (repositoryIds.isNotEmpty() && settings.countOwnedRepositories(userId, repositoryIds) != repositoryIds.size) {
            throw NotFoundException("Repository not found")
        }
        settings.upsertDefault(userId, defaultMode)
        settings.deleteRepositoryOverrides(userId)
        overrides.forEach { (repositoryId, mode) -> settings.insertRepositoryOverride(userId, repositoryId, mode) }
        return get(userId)
    }

    /** Repository override, else user default, else [NotificationMode.DEFAULT]. */
    @Transactional(readOnly = true)
    fun effectiveMode(userId: Long, repositoryId: Long): NotificationMode =
        settings.findEffective(userId, repositoryId) ?: NotificationMode.DEFAULT
}
