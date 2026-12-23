package app.plumen.ui

import app.plumen.ui.screens.REPORTS
import app.plumen.ui.screens.SERVICES
import app.plumen.ui.screens.missedMapNotice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TermsNoticeTest {
    /** The update notice opens the terms at these blocks, so each must exist exactly once. */
    @Test fun noticeBlocksExistInTheTerms() {
        val blocks = File("src/main/res/raw/legal.txt").readText().split("\n\n").map { it.trim() }
        assertEquals(1, blocks.count { it.startsWith(SERVICES) })
        assertEquals(1, blocks.count { it.startsWith(REPORTS) })
    }

    @Test fun mapNoticeOnlyForPeopleWhoHaveNotSeenIt() {
        assertTrue(missedMapNotice(4))
        assertTrue(missedMapNotice(5))
        assertFalse(missedMapNotice(6))
    }
}
