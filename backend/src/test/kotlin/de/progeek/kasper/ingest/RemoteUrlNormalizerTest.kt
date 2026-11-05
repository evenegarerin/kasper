package de.progeek.kasper.ingest

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class RemoteUrlNormalizerTest {

    private fun normalize(url: String) = RemoteUrlNormalizer.normalize(url)

    @Test
    fun `scp-like ssh remotes`() {
        assertEquals("github.com/acme/shop", normalize("git@github.com:acme/shop.git"))
        assertEquals("github.com/acme/shop", normalize("git@GitHub.com:acme/shop"))
        assertEquals("gitlab.example.com/group/sub/project", normalize("gitlab.example.com:group/sub/project.git"))
    }

    @Test
    fun `ssh urls with user and port`() {
        assertEquals("github.com/acme/shop", normalize("ssh://git@github.com:22/acme/shop.git"))
        assertEquals("host/path", normalize("ssh://git@host:22/path"))
        assertEquals("host/path", normalize("git+ssh://git@HOST/path.git"))
    }

    @Test
    fun `https with credentials`() {
        assertEquals("github.com/acme/shop", normalize("https://user:secret@GitHub.com/acme/shop.git"))
        assertEquals("github.com/acme/shop", normalize("https://ghp_token@github.com/acme/shop"))
        assertEquals("git.example.com/Acme/Shop", normalize("http://git.example.com:8080/Acme/Shop.git"))
    }

    @Test
    fun `trailing slashes, git suffix and whitespace`() {
        assertEquals("github.com/acme/shop", normalize("https://github.com/acme/shop/"))
        assertEquals("github.com/acme/shop", normalize("https://github.com/acme/shop.git/"))
        assertEquals("github.com/acme/shop", normalize("  https://github.com/acme/shop.git?ref=x#frag  "))
    }

    @Test
    fun `all spellings of one repository normalize to the same key`() {
        val keys = listOf(
            "git@github.com:acme/shop.git",
            "ssh://git@github.com:22/acme/shop",
            "https://u:p@github.com/acme/shop.git",
            "https://github.com/acme/shop/",
        ).map(::normalize).toSet()
        assertEquals(setOf("github.com/acme/shop"), keys)
    }

    @Test
    fun `local paths and empty values`() {
        assertEquals("srv/git/shop", normalize("/srv/git/shop.git"))
        assertEquals("srv/git/shop", normalize("file:///srv/git/shop.git"))
        assertEquals("", normalize("   "))
    }

    @Test
    fun `display name drops the host`() {
        assertEquals("acme/shop", RemoteUrlNormalizer.displayName("github.com/acme/shop"))
        assertEquals("localhost", RemoteUrlNormalizer.displayName("localhost"))
    }

    @Test
    fun `credentials are redacted from stored urls`() {
        assertEquals("https://github.com/acme/shop.git", RemoteUrlNormalizer.redactCredentials("https://u:p@github.com/acme/shop.git"))
        assertEquals("https://github.com/acme/shop", RemoteUrlNormalizer.redactCredentials("https://ghp_x@github.com/acme/shop"))
        assertEquals("ssh://git@host:22/path", RemoteUrlNormalizer.redactCredentials("ssh://git@host:22/path"))
        assertEquals("ssh://host/path", RemoteUrlNormalizer.redactCredentials("ssh://git:pw@host/path"))
        assertEquals("git@github.com:acme/shop.git", RemoteUrlNormalizer.redactCredentials("git@github.com:acme/shop.git"))
    }
}
