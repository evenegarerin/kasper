package de.progeek.kasper.hook

import de.progeek.kasper.IntegrationTest
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.not
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.get
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HookIntegrationTest : IntegrationTest() {

    @Test
    fun `serves the loader script byte for byte with immutable caching`() {
        val response = mockMvc.get("/hook/v1/script.sh").andExpect {
            status { isOk() }
            header { string("Cache-Control", "public, max-age=31536000, immutable") }
            content { contentTypeCompatibleWith(MediaType.parseMediaType("text/x-shellscript;charset=utf-8")) }
        }.andReturn().response
        assertContentEquals(SCRIPT, response.contentAsByteArray)
        assertEquals("utf-8", response.contentType?.substringAfter("charset=")?.lowercase())
    }

    @Test
    fun `api hook returns version, public url and snippet hash without login`() {
        // sha256 = printf '%s' "$(cat v1/script.sh)" | sha256sum for SCRIPT below
        mockMvc.get("/api/hook").andExpect {
            status { isOk() }
            header { string("Cache-Control", "no-cache") }
            content { json("""
                {"version":"v1","url":"http://localhost:5173/hook/v1/script.sh",
                 "sha256":"9f5647f16600f291a240ee438d5d16fecb248bc2108937a8977f8e11e2f310cc"}
            """, strict = true) }
        }
    }

    @Test
    fun `former scanner binary paths are not served even if such files exist`() {
        listOf("/hook/v1/kasper-scanner-linux-amd64", "/hook/v1/kasper-scanner-windows-amd64.exe").forEach { path ->
            mockMvc.get(path).andExpect {
                status { isNotFound() }
                jsonPath("$.error") { value("not_found") }
                header { string("Cache-Control", not(containsString("immutable"))) }
            }
        }
    }

    @Test
    fun `missing files and names outside the allow-list are not found`() {
        listOf(
            "/hook/v2/script.sh", // valid name, no such file
            "/hook/v1.sh", // old flat layout is no longer served
            "/hook/v0.sh", // a stray flat file in the hook dir is not served either
            "/hook/v1/v1.sh",
            "/hook/secret.txt", // exists in the hook dir, but not an allowed name
            "/hook/v1/secret.txt", // exists in the version dir, but not an allowed name
            "/hook/V1/script.sh",
            "/hook/v1/script.sh.bak",
            "/hook/v1/other.sh",
            "/hook/v1/Script.sh",
            "/hook/vx/script.sh",
            "/hook/1/script.sh",
            "/hook/script.sh",
            "/hook/v1/kasper-scanner-darwin-arm64", // former binary name, no such file
            "/hook/1/kasper-scanner-linux-amd64",
        ).forEach { path ->
            mockMvc.get(path).andExpect {
                status { isNotFound() }
                jsonPath("$.error") { value("not_found") }
                header { string("Cache-Control", not(containsString("immutable"))) }
            }
        }
    }

    @Test
    fun `path traversal attempts are rejected`() {
        // Encoded traversal never reaches the controller: Spring Security's StrictHttpFirewall rejects it first
        // (400 by default; 404 if a RequestRejectedHandler is configured). Either way no file is served.
        listOf(
            "/hook/..%2fsecret.txt",
            "/hook/..%2f..%2fetc%2fpasswd",
            "/hook/v1/..%2f..%2fsecret.txt",
            "/hook/%2e%2e/secret.txt",
            "/hook/v1/..%5csecret.txt",
            "/hook/v1/%2e%2e%2fv1%2fscript.sh",
            "/hook/v1/../v1/script.sh",
            "/hook/v1/..%2fscript.sh",
            "/hook/v2/..%2fv1%2fscript.sh",
            "/hook/v2/../v1/script.sh",
            "/hook/v1/..%2fsecret.txt",
            "/hook/..%2fv1%2fscript.sh",
        ).forEach { path ->
            val response = mockMvc.get(URI.create(path)).andReturn().response
            assertTrue(response.status == 400 || response.status == 404, "$path returned ${response.status}")
            assertFalse(response.contentAsString.contains("secret"), path)
            assertFalse(response.contentAsByteArray.contentEquals(SCRIPT), path)
        }
    }

    companion object {
        private val hookDir: Path = Files.createTempDirectory("kasper-hook-test").also { dir ->
            Runtime.getRuntime().addShutdownHook(Thread { dir.toFile().deleteRecursively() })
        }

        // Bytes that would change under any re-encoding or newline conversion.
        private val SCRIPT = "#!/usr/bin/env bash\r\n# äöü ✓\nset -euo pipefail\n\n".toByteArray()

        init {
            Files.writeString(hookDir.resolve("secret.txt"), "secret")
            Files.writeString(hookDir.resolve("v0.sh"), "secret")
            Files.createDirectories(hookDir.resolve("v1"))
            Files.write(hookDir.resolve("v1/script.sh"), SCRIPT)
            Files.writeString(hookDir.resolve("v1/secret.txt"), "secret")
            // Leftovers of the former scanner binaries must not become reachable.
            Files.writeString(hookDir.resolve("v1/kasper-scanner-linux-amd64"), "secret")
            Files.writeString(hookDir.resolve("v1/kasper-scanner-windows-amd64.exe"), "secret")
        }

        @JvmStatic
        @DynamicPropertySource
        fun hookDirProperty(registry: DynamicPropertyRegistry) {
            registry.add("kasper.hook-dir") { hookDir.toString() }
        }
    }
}
