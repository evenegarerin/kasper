package de.progeek.kasper.mail

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class HtmlToTextTest {

    @Test
    fun `table rows become paragraphs and inline elements stay on one line`() {
        val html = """
            <!DOCTYPE html>
            <html><head><title>Kasper warning</title><style>td { color: red; }</style></head>
            <body>
            <table><tr><td>Kasper</td></tr>
            <tr><td>Since its last
                daily check, Kasper found 1 new problem.</td></tr>
            <tr><td><div><span>acme/app</span>
                (<span>main</span>)</div>
                <strong>lodash</strong>
                <span>4.17.4</span></td></tr></table>
            </body></html>
        """.trimIndent()

        assertEquals(
            "Kasper\n\nSince its last daily check, Kasper found 1 new problem.\n\nacme/app (main)\nlodash 4.17.4\n",
            HtmlToText.convert(html),
        )
    }

    @Test
    fun `links keep their target, line breaks are kept and entities are decoded`() {
        val html = """
            <p><a href="https://x.example.com/a?b=1&amp;c=2">Open &amp; check</a></p>
            <p>Copy this link:<br><a href="https://x.example.com/v">https://x.example.com/v</a></p>
            <p><a href="#">anchor</a> &lt;b&gt; &#39;q&#39; &#x263A;</p>
        """.trimIndent()

        assertEquals(
            "Open & check (https://x.example.com/a?b=1&c=2)\n\nCopy this link:\nhttps://x.example.com/v\n\nanchor <b> 'q' ☺\n",
            HtmlToText.convert(html),
        )
    }
}
