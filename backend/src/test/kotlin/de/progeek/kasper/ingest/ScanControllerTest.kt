package de.progeek.kasper.ingest

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ScanControllerTest {

    @Test
    fun `capped reading rejects bodies above the limit regardless of Content-Length`() {
        assertEquals(3, ScanController.readCapped("abc".byteInputStream(), 3)?.size)
        assertNull(ScanController.readCapped("abcd".byteInputStream(), 3))
    }
}
