package app.plumen.update

import android.app.Application
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayUpdateTest {
    private val now = 1_800_000_000L
    private val day = 86400L
    private fun app(mine: String) = PlayUpdate(RuntimeEnvironment.getApplication(), mine)
    private fun PlayUpdate.at(t: Long, v: PlayVersions?) = runBlocking { look(t) { v } }

    @Test fun eachVersionLooksAtItsOwnTrack() {
        val v = PlayVersions(beta = "1.2.4-beta.3", stable = "1.2.3")
        assertEquals("1.2.4-beta.3", v.above("1.2.4-beta.2"))
        assertNull("the same", v.above("1.2.4-beta.3")); assertNull("older", v.above("1.2.4-beta.10"))
        assertEquals("1.2.3", v.above("1.2.2")); assertNull(v.above("1.2.3")); assertNull(v.above("1.3.0"))
        assertEquals("the release after its betas", "1.2.4", PlayVersions(beta = "1.2.4").above("1.2.4-beta.9"))
        assertNull(PlayVersions().above("1.0.0")); assertNull(PlayVersions(stable = "9 from https://example.com").above("1.0.0"))
    }

    @Test fun aBrokenFileSaysNothing() {
        assertEquals(PlayVersions("1.2.4-beta.3", "1.2.3"), PlayVersions.parse("""{"beta": "1.2.4-beta.3", "stable": "1.2.3", "later": 1}"""))
        assertNull(PlayVersions.parse("<html>")); assertNull(PlayVersions.parse("")); assertNull(PlayVersions.parse("""{"beta": {}}"""))
    }

    @Test fun oneNotificationForEachVersion() {
        val u = app("1.2.2"); val v = PlayVersions(stable = "1.2.3")
        assertEquals("1.2.3", u.at(now, v)); assertEquals("1.2.3", u.card.value)
        assertNull(u.at(now + day, v)); assertEquals("1.2.3", u.card.value)
        assertEquals("1.2.4", u.at(now + 2 * day, PlayVersions(stable = "1.2.4")))
        assertNull("updated", app("1.2.4").card.value)
    }

    @Test fun closedUntilTheNextVersion() {
        val u = app("1.2.2"); u.at(now, PlayVersions(stable = "1.2.3"))
        u.close()
        assertNull(u.card.value); assertNull(app("1.2.2").card.value)
        u.at(now + day, PlayVersions(stable = "1.2.3")); assertNull(u.card.value)
        u.at(now + 2 * day, PlayVersions(stable = "1.2.4")); assertEquals("1.2.4", u.card.value)
    }

    @Test fun onceADayAlsoWithoutAnAnswer() {
        val u = app("1.2.2"); var asked = 0
        fun look(t: Long) = runBlocking { u.look(t) { asked++; null } }
        assertNull(look(now)); assertNull(look(now + 3600)); assertEquals(1, asked)
        look(now + day); assertEquals(2, asked); assertNull(u.card.value)
        look(now - day); assertEquals("the clock was wrong", 3, asked)
    }
}
