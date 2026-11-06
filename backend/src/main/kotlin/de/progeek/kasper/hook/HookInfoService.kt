package de.progeek.kasper.hook

import de.progeek.kasper.config.KasperProperties
import de.progeek.kasper.web.ApiException
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import java.io.IOException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.security.MessageDigest
import java.util.HexFormat

/** What the pre-push snippet needs: the current hook version, its public URL and its pinned hash. */
data class HookInfo(val version: String, val url: String, val sha256: String)

class HookUnavailableException(message: String) :
    ApiException(HttpStatus.SERVICE_UNAVAILABLE, "hook_unavailable", message)

/** Thrown at startup when `KASPER_HOOK_SHA256` is set but the served script is missing or doesn't match it. */
class HookIntegrityException(message: String) : IllegalStateException(message)

/**
 * Single source of truth for the pre-push snippet: version (`kasper.hook-version`), public URL (derived from
 * `kasper.base-url`) and the SHA-256 of `<hook-dir>/<version>/script.sh`, computed from the file the server actually serves.
 *
 * The hash is cached and recomputed when the file's size, modification time or identity changes, so a new
 * `just hook-release` is picked up without a restart. If an expected hash (`kasper.hook-sha256`) is configured,
 * startup fails when the file is missing or differs, and later mismatches make the hook unavailable (503) instead
 * of publishing a hash that doesn't match the served file.
 */
@Service
class HookInfoService(properties: KasperProperties) {

    private val log = LoggerFactory.getLogger(javaClass)

    private val version: String = properties.hookVersion?.trim().takeUnless { it.isNullOrEmpty() } ?: DEFAULT_VERSION
    private val scriptFile: Path = properties.hookDir.toAbsolutePath().normalize().resolve(version).resolve(SCRIPT_FILE)
    private val expectedSha256: String? = properties.hookSha256?.trim()?.lowercase().takeUnless { it.isNullOrEmpty() }
    private val url: String = properties.link("/hook/$version/$SCRIPT_FILE")

    @Volatile
    private var cached: Snapshot? = null

    init {
        require(VERSION.matches(version)) { "kasper.hook-version must look like v1, v2, ...: $version" }
        require(expectedSha256 == null || SHA256.matches(expectedSha256)) {
            "KASPER_HOOK_SHA256 must be 64 hexadecimal characters"
        }
        verifyAtStartup()
    }

    /** The current hook info, or [HookUnavailableException] if the script is missing or fails verification. */
    fun current(): HookInfo {
        val snapshot = snapshot()
            ?: throw HookUnavailableException("Hook $version is not available on this server")
        if (expectedSha256 != null && snapshot.sha256 != expectedSha256) {
            throw HookUnavailableException("Hook $version does not match its published hash")
        }
        return HookInfo(version, url, snapshot.sha256)
    }

    private fun verifyAtStartup() {
        val snapshot = snapshot(logMismatch = false)
        when {
            snapshot == null && expectedSha256 != null -> throw HookIntegrityException(
                "KASPER_HOOK_SHA256 is set, but the script of hook $version does not exist at $scriptFile. " +
                    "Release it with `just hook-release $version` (or mount the released dist/hook), " +
                    "and check that KASPER_HOOK_SHA256 equals `just hook-hash $version`.",
            )
            snapshot == null -> log.warn(
                "Hook script {} not found; GET /api/hook answers 503 until `just hook-release {}` has run",
                scriptFile,
                version,
            )
            expectedSha256 != null && snapshot.sha256 != expectedSha256 -> throw HookIntegrityException(
                "Hook $version at $scriptFile does not match KASPER_HOOK_SHA256: " +
                    "expected $expectedSha256, actual ${snapshot.sha256}. " +
                    "Set KASPER_HOOK_SHA256 to the hash published with the release (`just hook-hash $version`) " +
                    "or restore the released file.",
            )
            else -> log.info("Hook {} available at {} (sha256 {})", version, url, snapshot.sha256)
        }
    }

    /** Hash of the current file, recomputed only when the file changed; null if it doesn't exist or can't be read. */
    private fun snapshot(logMismatch: Boolean = true): Snapshot? {
        val state = fileState() ?: return null
        cached?.takeIf { it.state == state }?.let { return it }
        synchronized(this) {
            cached?.takeIf { it.state == state }?.let { return it }
            val sha256 = try {
                snippetSha256(Files.readAllBytes(scriptFile))
            } catch (ex: IOException) {
                log.warn("Cannot read hook script {}: {}", scriptFile, ex.javaClass.simpleName)
                return null
            }
            // If the file changes while it is read, the next call sees a different state and recomputes.
            val snapshot = Snapshot(state, sha256)
            cached = snapshot
            if (logMismatch && expectedSha256 != null && sha256 != expectedSha256) {
                log.error(
                    "Hook {} at {} no longer matches KASPER_HOOK_SHA256 (expected {}, actual {}); " +
                        "GET /api/hook answers 503 until the released file is restored",
                    version,
                    scriptFile,
                    expectedSha256,
                    sha256,
                )
            }
            return snapshot
        }
    }

    private fun fileState(): FileState? = try {
        val attributes = Files.readAttributes(scriptFile, BasicFileAttributes::class.java)
        if (attributes.isRegularFile) {
            FileState(attributes.size(), attributes.lastModifiedTime(), attributes.fileKey())
        } else {
            null
        }
    } catch (_: NoSuchFileException) {
        null
    } catch (ex: IOException) {
        log.warn("Cannot stat hook script {}: {}", scriptFile, ex.javaClass.simpleName)
        null
    }

    private data class FileState(val size: Long, val modified: FileTime, val fileKey: Any?)

    private data class Snapshot(val state: FileState, val sha256: String)

    companion object {
        const val DEFAULT_VERSION = "v1"

        /** File name of a version's loader script; served as `GET /hook/<version>/script.sh`. */
        const val SCRIPT_FILE = "script.sh"
        private val VERSION = Regex("v[0-9]+")
        private val SHA256 = Regex("[0-9a-f]{64}")

        /**
         * The hash the pre-push snippet pins: SHA-256 (lowercase hex) of the script with all trailing `\n` bytes
         * removed, because `script=$(curl ...)` strips them before `printf '%s' "$script" | sha256sum`.
         * Same as `just hook-hash`.
         */
        fun snippetSha256(bytes: ByteArray): String {
            var end = bytes.size
            while (end > 0 && bytes[end - 1] == '\n'.code.toByte()) end--
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(bytes, 0, end)
            return HexFormat.of().formatHex(digest.digest())
        }
    }
}
