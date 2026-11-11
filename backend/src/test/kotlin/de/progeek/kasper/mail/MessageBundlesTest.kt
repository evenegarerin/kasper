package de.progeek.kasper.mail

import org.junit.jupiter.api.Test
import java.text.MessageFormat
import java.util.Locale
import java.util.Properties
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MessageBundlesTest {

    private fun load(name: String): Properties {
        val stream = checkNotNull(javaClass.classLoader.getResourceAsStream(name)) { "$name is missing" }
        return stream.reader(Charsets.UTF_8).use { reader -> Properties().apply { load(reader) } }
    }

    private val english = load("messages.properties")
    private val german = load("messages_de.properties")

    @Test
    fun `English and German bundles have the same keys`() {
        assertEquals(english.stringPropertyNames().sorted(), german.stringPropertyNames().sorted())
    }

    @Test
    fun `no message is blank`() {
        listOf(english, german).forEach { bundle ->
            bundle.stringPropertyNames().forEach { key -> assertTrue(bundle.getProperty(key).isNotBlank(), key) }
        }
    }

    @Test
    fun `messages with arguments are valid message formats with the same arguments in both languages`() {
        english.stringPropertyNames().forEach { key ->
            val en = english.getProperty(key)
            val de = german.getProperty(key)
            assertEquals(argumentIndexes(en), argumentIndexes(de), key)
            if (en.contains('{')) {
                MessageFormat(en, Locale.ENGLISH)
                MessageFormat(de, Locale.GERMAN)
            }
        }
    }

    @Test
    fun `plural and number arguments are formatted per locale`() {
        val enSubject = english.getProperty("mail.alert.subject")
        val deSubject = german.getProperty("mail.alert.subject")
        assertEquals("Kasper warning: 0 new findings in your repositories", MessageFormat(enSubject, Locale.ENGLISH).format(arrayOf(0)))
        assertEquals("Kasper warning: 1 new finding in your repositories", MessageFormat(enSubject, Locale.ENGLISH).format(arrayOf(1)))
        assertEquals("Kasper warning: 1,234 new findings in your repositories", MessageFormat(enSubject, Locale.ENGLISH).format(arrayOf(1234)))
        assertEquals("Kasper-Warnung: 1 neuer Befund in deinen Repositories", MessageFormat(deSubject, Locale.GERMAN).format(arrayOf(1)))
        assertEquals("Kasper-Warnung: 1.234 neue Befunde in deinen Repositories", MessageFormat(deSubject, Locale.GERMAN).format(arrayOf(1234)))
    }

    @Test
    fun `no scan report or digest messages are left`() {
        listOf(english, german).forEach { bundle ->
            assertTrue(bundle.stringPropertyNames().none { it.startsWith("mail.scanReport.") || it.startsWith("mail.digest.") })
        }
    }

    private fun argumentIndexes(message: String): Set<String> =
        ARGUMENT.findAll(message).map { it.groupValues[1] }.toSet()

    private companion object {
        val ARGUMENT = Regex("\\{(\\d+)")
    }
}
