package app.plumen.update

import org.junit.Assert.assertEquals
import org.junit.Test

class PlainNotesTest {
    @Test fun dropsTagsOnly() {
        assertEquals("Back up first.\n\n• 3 < 5 kWh, see <https://example.org>", plainNotes("<p align=\"center\"><b>Back up first.</b></p>\n<br/>\n\n\n• 3 < 5 kWh, see <https://example.org>\n"))
    }
}
