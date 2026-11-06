package de.progeek.kasper.hook

import de.progeek.kasper.config.KasperProperties
import de.progeek.kasper.web.GlobalExceptionHandler
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class HookInfoServiceTest {

    @TempDir
    lateinit var dir: Path

    private fun properties(version: String? = null, sha256: String? = null, baseUrl: String = "https://kasper.example.test/") =
        KasperProperties(
            baseUrl = baseUrl,
            hookDir = dir,
            hookVersion = version,
            hookSha256 = sha256,
            mail = KasperProperties.Mail(from = "kasper@example.test"),
            ingest = KasperProperties.Ingest(maxPayloadBytes = 1, rateLimitPerMinute = 1),
            osv = KasperProperties.Osv(baseUrl = "http://osv.invalid", feedBaseUrl = "http://feed.invalid"),
            eol = KasperProperties.Eol(baseUrl = "http://eol.invalid"),
            jobs = KasperProperties.Jobs("-", "-", "-", "-"),
        )

    /** Writes the loader script of [version] to `<dir>/<version>/script.sh`. */
    private fun writeScript(version: String, content: String): Path =
        Files.writeString(Files.createDirectories(dir.resolve(version)).resolve("script.sh"), content)

    @Test
    fun `snippet hash strips all trailing newlines like printf of a command substitution`() {
        // Expected values from: printf '%s' "$(printf '<content>')" | sha256sum
        val abc = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertEquals(abc, HookInfoService.snippetSha256("abc".toByteArray()))
        assertEquals(abc, HookInfoService.snippetSha256("abc\n".toByteArray()))
        assertEquals(abc, HookInfoService.snippetSha256("abc\n\n\n".toByteArray()))
        // Only \n is stripped: a trailing \r stays (hash of "abc\r").
        assertEquals(
            "e2af64b38bbaf25b74d1e999d27370bde03f62b612f43a3f8f548287079ef77e",
            HookInfoService.snippetSha256("abc\r\n".toByteArray()),
        )
        assertEquals(
            "56a79f3b115448072387c2480044bfa2cf8f90e4f5fddd8c943b4e051b81f80b",
            HookInfoService.snippetSha256("echo hi\n\n\n".toByteArray()),
        )
        // Only newlines: the empty string.
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            HookInfoService.snippetSha256("\n\n".toByteArray()),
        )
    }

    @Test
    fun `computes version, url and hash without an expected hash`() {
        writeScript("v1", "echo hi\n\n\n")
        val info = HookInfoService(properties()).current()
        assertEquals(
            HookInfo(
                "v1",
                "https://kasper.example.test/hook/v1/script.sh",
                "56a79f3b115448072387c2480044bfa2cf8f90e4f5fddd8c943b4e051b81f80b",
            ),
            info,
        )
    }

    @Test
    fun `uses the configured version and treats blank values as unset`() {
        writeScript("v1", "echo hi\n")
        writeScript("v2", "echo yo\n")
        assertEquals("v1", HookInfoService(properties(version = "", sha256 = " ")).current().version)
        val v2 = HookInfoService(properties(version = "v2")).current()
        assertEquals("https://kasper.example.test/hook/v2/script.sh", v2.url)
        assertEquals("e5c1097162fc0c65b044376a86b8b72a110b0f97dd926e21ecbde769c544e79a", v2.sha256)
    }

    @Test
    fun `accepts a matching expected hash in upper case`() {
        writeScript("v1", "echo hi\n")
        val sha = HookInfoService.snippetSha256("echo hi".toByteArray())
        assertEquals(sha, HookInfoService(properties(sha256 = sha.uppercase())).current().sha256)
    }

    @Test
    fun `missing script starts without an expected hash but is unavailable`() {
        val service = HookInfoService(properties())
        val ex = assertFailsWith<HookUnavailableException> { service.current() }
        assertEquals("hook_unavailable", ex.code)
        assertEquals(503, ex.status.value())

        // Released while the server runs: picked up without a restart.
        writeScript("v1", "echo hi\n")
        assertEquals("v1", service.current().version)
    }

    @Test
    fun `a script outside the version directory does not count`() {
        Files.writeString(dir.resolve("v1.sh"), "echo old layout\n")
        Files.createDirectories(dir.resolve("v1"))
        assertFailsWith<HookUnavailableException> { HookInfoService(properties()).current() }
    }

    @Test
    fun `startup fails when the expected hash does not match the script`() {
        val file = writeScript("v1", "echo hi\n")
        val expected = "0".repeat(64)
        val ex = assertFailsWith<HookIntegrityException> { HookInfoService(properties(sha256 = expected)) }
        val message = ex.message.orEmpty()
        assertTrue(message.contains("v1"), message)
        assertTrue(message.contains(expected), message)
        assertTrue(message.contains(HookInfoService.snippetSha256("echo hi".toByteArray())), message)
        assertTrue(message.contains(file.toAbsolutePath().normalize().toString()), message)
        assertTrue(message.contains("just hook-hash v1"), message)
    }

    @Test
    fun `startup fails when an expected hash is set but the script is missing`() {
        val ex = assertFailsWith<HookIntegrityException> { HookInfoService(properties(version = "v3", sha256 = "a".repeat(64))) }
        val message = ex.message.orEmpty()
        assertTrue(message.contains("v3"), message)
        assertTrue(message.contains(dir.resolve("v3").resolve("script.sh").toAbsolutePath().normalize().toString()), message)
        assertTrue(message.contains("just hook-hash v3"), message)
    }

    @Test
    fun `invalid configuration is rejected`() {
        assertFailsWith<IllegalArgumentException> { HookInfoService(properties(version = "1")) }
        assertFailsWith<IllegalArgumentException> { HookInfoService(properties(version = "v1/../x")) }
        assertFailsWith<IllegalArgumentException> { HookInfoService(properties(sha256 = "abc")) }
    }

    @Test
    fun `recomputes the hash when the file's modification time changes`() {
        val file = writeScript("v1", "echo hi\n")
        val modified = Files.getLastModifiedTime(file)
        val service = HookInfoService(properties())
        val first = service.current().sha256

        // Same size, same mtime: the cached hash is used (no re-read).
        Files.writeString(file, "echo ho\n")
        Files.setLastModifiedTime(file, modified)
        assertEquals(first, service.current().sha256)

        // A newer mtime triggers a recompute.
        Files.setLastModifiedTime(file, FileTime.fromMillis(modified.toMillis() + 2_000))
        val second = service.current().sha256
        assertNotEquals(first, second)
        assertEquals(HookInfoService.snippetSha256("echo ho".toByteArray()), second)
    }

    @Test
    fun `a script changed after startup no longer matching the expected hash is unavailable`() {
        val file = writeScript("v1", "echo hi\n")
        val service = HookInfoService(properties(sha256 = HookInfoService.snippetSha256("echo hi".toByteArray())))
        service.current()

        Files.writeString(file, "echo tampered\n")
        assertFailsWith<HookUnavailableException> { service.current() }
    }

    @Test
    fun `endpoint answers 503 with the error JSON when the script is missing`() {
        val mockMvc = MockMvcBuilders.standaloneSetup(HookInfoController(HookInfoService(properties())))
            .setControllerAdvice(GlobalExceptionHandler())
            .build()
        mockMvc.get("/api/hook").andExpect {
            status { isServiceUnavailable() }
            jsonPath("$.error") { value("hook_unavailable") }
            jsonPath("$.message") { isNotEmpty() }
        }
    }
}
