package app.plumen.update

import android.app.Application
import android.content.Context
import android.content.pm.PackageInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayTestTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val test = PlayTest(200, "https://groups.google.com/g/example", "https://play.google.com/apps/testing/example")
    private val now = 1_800_000_000L
    private val day = 86400L

    @Test fun onlyAVersionThatCanMoveIsInvited() {
        assertTrue(test.openFor(199))
        assertFalse("the same version: Google Play has no update to offer", test.openFor(200))
        assertFalse("the test is older: Android would refuse it", test.openFor(201))
        assertFalse(PlayTest().openFor(0))
        assertFalse(test.copy(join = "https://example.com/").openFor(1))
        assertFalse(test.copy(group = "http://groups.google.com/g/example").openFor(1))
    }

    @Test fun theFileOfTheRepositoryCanBeRead() {
        assertNotNull(PlayTest.parse(File("../play.json").readText()))
        assertEquals(PlayTest(7), PlayTest.parse("""{"version": 7, "later": "x"}"""))
        assertNull(PlayTest.parse("<html>")); assertNull(PlayTest.parse("""{"version": "x"}""")); assertNull(PlayTest.parse(""))
    }

    @Test fun withoutGooglePlayNobodyIsInvited() {
        val invite = PlayInvite(ctx, 150)
        assertTrue(invite.due(now)); assertNull(invite.test())
        invite.keep(test)
        assertNull(invite.test())
        shadowOf(ctx.packageManager).installPackage(PackageInfo().apply { packageName = "com.android.vending" })
        assertEquals(test, invite.test())
        assertNull(PlayInvite(ctx, 300).test())
        invite.asked(now)
        assertFalse("also when the try got no answer", invite.due(now + day - 1)); assertTrue(invite.due(now + day))
        assertTrue("the clock was wrong", invite.due(now - day))
        invite.keep(PlayTest())
        assertNull("closed again", invite.test())
    }

    @Test fun laterMeansTwoWeeksAndThenNever() {
        val invite = PlayInvite(ctx, 150)
        assertTrue(invite.card(now))
        invite.later(now)
        assertFalse(invite.card(now + 14 * day - 1)); assertTrue(invite.card(now + 14 * day))
        invite.later(now + 15 * day)
        assertFalse(invite.card(now + 400 * day))
    }
}
