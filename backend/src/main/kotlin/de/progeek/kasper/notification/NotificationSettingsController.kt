package de.progeek.kasper.notification

import de.progeek.kasper.security.CurrentUser
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/notification-settings")
class NotificationSettingsController(private val service: NotificationSettingsService) {

    @GetMapping
    fun get(): NotificationSettings = service.get(CurrentUser.id())

    @PutMapping
    fun replace(@Valid @RequestBody request: NotificationSettings): NotificationSettings =
        service.replace(CurrentUser.id(), request)
}
