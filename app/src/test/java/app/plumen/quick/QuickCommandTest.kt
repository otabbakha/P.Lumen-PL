package app.plumen.quick

import android.app.Application
import android.content.ComponentName
import android.content.Context
import app.plumen.MainActivity
import app.plumen.remote.Command
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class QuickCommandTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    @Test fun theMainScreenTakesARequestOnce() {
        val i = QuickCommand.open(ctx, Command.CLIMATE_ON)
        assertEquals(ComponentName(ctx, QuickActivity::class.java), i.component)
        QuickCommand.handOver(ctx, i)
        assertEquals(Command.CLIMATE_ON, QuickCommand.take()!!.command)
        assertNull(QuickCommand.take())
        QuickCommand.handOver(ctx, QuickCommand.open(ctx, tab = "stats"))
        QuickCommand.take()!!.let { assertEquals("stats", it.tab); assertNull(it.command) }
    }

    @Test fun anOldRequestIsDropped() {
        QuickCommand.handOver(ctx, QuickCommand.open(ctx, Command.CLIMATE_ON))
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(16))
        assertNull(QuickCommand.take())
    }

    @Test fun theEntranceIsOnlyForTheAppItself() {
        val pm = ctx.packageManager
        assertFalse(pm.getActivityInfo(ComponentName(ctx, QuickActivity::class.java), 0).exported)
        assertEquals(ComponentName(ctx, MainActivity::class.java), QuickCommand.open(ctx).component)
    }

    /** The launcher's shortcuts name the class as text. */
    @Test fun theShortcutsLeadThere() {
        val x = ctx.resources.getXml(app.plumen.R.xml.shortcuts)
        val targets = mutableListOf<String?>()
        while (x.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT)
            if (x.eventType == org.xmlpull.v1.XmlPullParser.START_TAG && x.name == "intent") targets += x.getAttributeValue("http://schemas.android.com/apk/res/android", "targetClass")
        assertEquals(List(4) { QuickActivity::class.java.name }, targets)
    }
}
