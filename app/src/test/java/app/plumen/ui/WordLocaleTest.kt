package app.plumen.ui

import app.plumen.core.wordLocale
import app.plumen.domain.Stats
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

/** On a phone set to Dutch the app is in English, and so are its times and dates; numbers stay Dutch. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class WordLocaleTest {
    private val before = Locale.getDefault()
    private val now = LocalDateTime.of(2030, 10, 24, 12, 0).atZone(Stats.zone).toEpochSecond()

    @Before fun dutch() = Locale.setDefault(Locale("nl", "NL"))
    @After fun reset() = Locale.setDefault(before)

    private fun ago(sec: Long) = Fmt.ago(now - sec, "just now", now * 1000)

    @Test fun timesAgoAreInEnglish() {
        assertEquals("just now", ago(30))
        assertEquals("1 minute ago", ago(60))
        assertEquals("2 hours ago", ago(2 * 3600))
        assertEquals("Yesterday", ago(26 * 3600))
        assertEquals("3 days ago", ago(3 * 86400))
        assertEquals("14 Oct 2030", ago(10 * 86400))
    }

    @Test fun howOldTheReportIsReadsAsPartOfALine() {
        fun updated(sec: Long) = Fmt.updated(now - sec, "updated just now", now * 1000) { "updated $it" }
        assertEquals("updated just now", updated(30))
        assertEquals("updated 9 hours ago", updated(9 * 3600))
        assertEquals("updated yesterday", updated(26 * 3600))
        assertEquals("updated 14 Oct 2030", updated(10 * 86400))
        assertEquals(null, Fmt.updated(null, "updated just now", now * 1000) { it })
    }

    @Test fun daysAreInEnglishAndNumbersStayDutch() {
        assertEquals("Thursday 24 Oct", Fmt.dayTitle(LocalDate.of(2030, 10, 24)))
        assertEquals("16.720,5", Fmt.n(16720.5, 1))
    }

    @Test fun ownLanguagesStayAsTheyAre() {
        assertEquals(Locale.GERMANY, wordLocale(Locale.GERMANY))
        assertEquals(Locale("fr", "BE"), wordLocale(Locale("fr", "BE")))
        assertEquals(Locale("pt", "PT"), wordLocale(Locale("pt", "PT")))
        assertEquals(Locale.UK, wordLocale(Locale("es", "ES")))
    }
}
