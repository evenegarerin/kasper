package de.progeek.kasper.hook

import de.progeek.kasper.config.KasperProperties
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.env.YamlPropertySourceLoader
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.core.env.MapPropertySource
import org.springframework.core.env.StandardEnvironment
import org.springframework.core.io.ClassPathResource
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Maps `KASPER_HOOK_*` through the real `application.yml` into [HookInfoService], with the host environment removed
 * so direnv exports cannot interfere. Covers that empty values (as passed by compose) mean "unset" and that a
 * mismatching expected hash stops the application context.
 */
class HookConfigMappingTest {

    @TempDir
    lateinit var dir: Path

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(KasperProperties::class)
    @Import(HookInfoService::class)
    class Config

    private fun runner(env: Map<String, String>) = ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration::class.java))
        .withUserConfiguration(Config::class.java)
        .withInitializer { context: ConfigurableApplicationContext ->
            val sources = context.environment.propertySources
            sources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME)
            sources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME)
            sources.addFirst(YamlPropertySourceLoader().load("application.yml", ClassPathResource("application.yml")).single())
            val required = mapOf(
                "APP_BASE_URL" to "https://kasper.example.test",
                "MAIL_FROM" to "kasper@example.test",
                "KASPER_HOOK_DIR" to dir.toString(),
            )
            sources.addFirst(MapPropertySource("env", required + env))
        }

    @Test
    fun `empty variables mean default version and computed hash`() {
        Files.writeString(Files.createDirectories(dir.resolve("v1")).resolve("script.sh"), "echo hi\n")
        runner(mapOf("KASPER_HOOK_VERSION" to "", "KASPER_HOOK_SHA256" to "")).run { context ->
            assertNull(context.startupFailure)
            val info = context.getBean(HookInfoService::class.java).current()
            assertEquals("v1", info.version)
            assertEquals("https://kasper.example.test/hook/v1/script.sh", info.url)
            assertEquals(HookInfoService.snippetSha256("echo hi".toByteArray()), info.sha256)
        }
    }

    @Test
    fun `variables select the version and verify the hash`() {
        Files.writeString(Files.createDirectories(dir.resolve("v2")).resolve("script.sh"), "echo two\n")
        val sha = HookInfoService.snippetSha256("echo two".toByteArray())
        runner(mapOf("KASPER_HOOK_VERSION" to "v2", "KASPER_HOOK_SHA256" to sha.uppercase())).run { context ->
            assertNull(context.startupFailure)
            assertEquals(sha, context.getBean(HookInfoService::class.java).current().sha256)
        }
    }

    @Test
    fun `startup fails on a hash mismatch`() {
        Files.writeString(Files.createDirectories(dir.resolve("v1")).resolve("script.sh"), "echo hi\n")
        runner(mapOf("KASPER_HOOK_SHA256" to "f".repeat(64))).run { context ->
            val failure = assertNotNull(context.startupFailure)
            val root = generateSequence(failure as Throwable) { it.cause }.last()
            assertTrue(root is HookIntegrityException, root.toString())
            assertTrue(root.message.orEmpty().contains("f".repeat(64)))
        }
    }

    @Test
    fun `startup fails on an invalid version`() {
        runner(mapOf("KASPER_HOOK_VERSION" to "latest")).run { context ->
            assertNotNull(context.startupFailure)
        }
    }
}
