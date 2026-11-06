package de.progeek.kasper.hook

import org.springframework.http.CacheControl
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

/**
 * Public `GET /api/hook`: what the landing page needs to show the pre-push snippet. Not cached by clients,
 * because the current version (and in development the script itself) can change while the server runs.
 * Answers 503 `hook_unavailable` when the script is missing or doesn't match the configured hash.
 */
@RestController
class HookInfoController(private val hookInfo: HookInfoService) {

    @GetMapping("/api/hook")
    fun hook(): ResponseEntity<HookInfo> =
        ResponseEntity.ok().cacheControl(CacheControl.noCache()).body(hookInfo.current())
}
