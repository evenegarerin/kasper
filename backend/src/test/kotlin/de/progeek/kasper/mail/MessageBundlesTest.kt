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
        val enSubject = english.getProperty("mail.scanReport.subject")
        val deSubject = german.getProperty("mail.scanReport.subject")
        assertEquals("Kasper scan report: a (b) - no findings", MessageFormat(enSubject, Locale.ENGLISH).format(arrayOf("a", "b", 0)))
        assertEquals("Kasper scan report: a (b) - 1 affected technology", MessageFormat(enSubject, Locale.ENGLISH).format(arrayOf("a", "b", 1)))
        assertEquals("Kasper scan report: a (b) - 1,234 affected technologies", MessageFormat(enSubject, Locale.ENGLISH).format(arrayOf("a", "b", 1234)))
        assertEquals("Kasper-Scan-Report: a (b) - keine Befunde", MessageFormat(deSubject, Locale.GERMAN).format(arrayOf("a", "b", 0)))
        assertEquals("Kasper-Scan-Report: a (b) - 1 betroffene Technologie", MessageFormat(deSubject, Locale.GERMAN).format(arrayOf("a", "b", 1)))
        assertEquals("Kasper-Scan-Report: a (b) - 1.234 betroffene Technologien", MessageFormat(deSubject, Locale.GERMAN).format(arrayOf("a", "b", 1234)))
    }

    private fun argumentIndexes(message: String): Set<String> =
        ARGUMENT.findAll(message).map { it.groupValues[1] }.toSet()

    private companion object {
        val ARGUMENT = Regex("\\{(\\d+)")
    }
}
