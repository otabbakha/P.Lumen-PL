package app.plumen.ui

import app.plumen.R
import app.plumen.ui.screens.SERVICES
import app.plumen.ui.screens.TERMS_VERSION
import app.plumen.ui.screens.termsNews
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TermsNoticeTest {
    /** The update notice opens the terms at these blocks, so each must exist exactly once. */
    @Test fun noticeBlocksExistInTheTerms() {
        val blocks = File("src/main/res/raw/legal.txt").readText().split("\n\n").map { it.trim() }
        assertEquals(1, blocks.count { it.startsWith(SERVICES) })
    }

    /** Whoever is asked also reads why, and only what they have not seen. */
    @Test fun noticeTellsOnlyWhatIsNew() {
        assertEquals(listOf(R.string.terms_update_readings, R.string.terms_update_places, R.string.terms_update_here, R.string.terms_update_route, R.string.terms_update_report_days, R.string.terms_update_chargers, R.string.terms_update_map, R.string.terms_update_body, R.string.terms_update_reports), termsNews(5))
        assertEquals(listOf(R.string.terms_update_readings, R.string.terms_update_places, R.string.terms_update_here, R.string.terms_update_route, R.string.terms_update_report_days, R.string.terms_update_chargers, R.string.terms_update_map, R.string.terms_update_reports), termsNews(6))
        assertEquals(listOf(R.string.terms_update_readings, R.string.terms_update_places, R.string.terms_update_here, R.string.terms_update_route, R.string.terms_update_report_days, R.string.terms_update_chargers, R.string.terms_update_map), termsNews(7))
        assertEquals("the name of the town is new in 13", listOf(R.string.terms_update_readings, R.string.terms_update_places, R.string.terms_update_here), termsNews(12))
        assertEquals("places on the map and car parks are new in 14", listOf(R.string.terms_update_readings, R.string.terms_update_places), termsNews(13))
        assertEquals("battery readings for 12 months are new in 15", listOf(R.string.terms_update_readings), termsNews(14))
        assertTrue(termsNews(TERMS_VERSION - 1).isNotEmpty())
        assertTrue(termsNews(TERMS_VERSION).isEmpty())
    }

    /** The page on GitHub, linked from Google Play, says the same as the policy in the app. */
    @Test fun privacyPageMatchesTheApp() {
        fun lines(s: String) = s.lines().map { it.removePrefix("- ").removePrefix("+ ").trim() }.filter { it.isNotEmpty() }
        val app = lines(File("src/main/res/raw/legal.txt").readText().substringAfter("# Privacy Policy"))
        val page = lines(File("../docs/privacy.md").readText())
        assertEquals(app, page.dropWhile { it != app.first() })
    }
}
