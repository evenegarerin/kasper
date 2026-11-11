package de.progeek.kasper.hook

import org.springframework.http.CacheControl
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

@RestController
class HookInfoController(private val hookInfo: HookInfoService) {

    @GetMapping("/api/hook")
    fun hook(): ResponseEntity<HookInfo> =
        ResponseEntity.ok().cacheControl(CacheControl.noCache()).body(hookInfo.current())
}
