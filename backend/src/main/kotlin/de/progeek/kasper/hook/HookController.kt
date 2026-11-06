package de.progeek.kasper.hook

import de.progeek.kasper.config.KasperProperties
import de.progeek.kasper.web.NotFoundException
import org.springframework.core.io.FileSystemResource
import org.springframework.core.io.Resource
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.nio.file.Files
import java.nio.file.Path

/**
 * Serves released hook scripts from `kasper.hook-dir` byte for byte (users pin the script's SHA-256):
 * `GET /hook/v1/script.sh`. Released scripts never change, so they are cacheable forever. Only
 * `<version>/script.sh` with a strict version pattern is resolved, so no other file (and no path outside the
 * directory) can be reached.
 */
@RestController
@RequestMapping("/hook")
class HookController(properties: KasperProperties) {

    private val hookDir: Path = properties.hookDir.toAbsolutePath().normalize()

    @GetMapping("/{version}/$SCRIPT")
    fun script(@PathVariable version: String): ResponseEntity<Resource> {
        if (!VERSION.matches(version)) throw NotFoundException()
        return serve(hookDir.resolve(version).resolve(SCRIPT), SHELL_SCRIPT)
    }

    private fun serve(file: Path, contentType: MediaType): ResponseEntity<Resource> {
        val normalized = file.normalize()
        if (!normalized.startsWith(hookDir) || !Files.isRegularFile(normalized)) throw NotFoundException()
        return ResponseEntity.ok()
            .contentType(contentType)
            .header(HttpHeaders.CACHE_CONTROL, CACHE_FOREVER)
            .body(FileSystemResource(normalized))
    }

    private companion object {
        const val CACHE_FOREVER = "public, max-age=31536000, immutable"
        val VERSION = Regex("v[0-9]+")
        /** File name of a version's loader script, `<hook-dir>/<version>/script.sh`. */
        const val SCRIPT = "script.sh"
        val SHELL_SCRIPT: MediaType = MediaType("text", "x-shellscript", Charsets.UTF_8)
    }
}
