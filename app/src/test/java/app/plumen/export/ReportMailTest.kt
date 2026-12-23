package app.plumen.export

import android.app.Application
import android.content.Intent
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ReportMailTest {
    private val file = Uri.parse("content://app.test.files/exports/report.txt")

    @Test fun onlyMailAppsGetTheReport() {
        val i = ReportMail.intent("  The car didn't respond. ", file)
        assertEquals(Intent.ACTION_SENDTO, i.selector!!.action)
        assertEquals("mailto", i.selector!!.data!!.scheme)
        assertEquals(listOf(ReportMail.ADDRESS), i.getStringArrayExtra(Intent.EXTRA_EMAIL)!!.toList())
        assertEquals("The car didn't respond.\n\n— sent from P.Lumen", i.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals(file, i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        assertEquals(file, i.clipData!!.getItemAt(0).uri)
        assertTrue(i.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }

    @Test fun withoutTheTickNothingGoesAlong() {
        val i = ReportMail.intent("The car didn't respond.", null)
        assertFalse(i.hasExtra(Intent.EXTRA_STREAM))
        assertNull(i.clipData)
        assertEquals(0, i.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    @Test fun theCopyStartsWithTheDescriptionIfThereIsOne() {
        assertEquals("No map\n\nreport", ReportMail.copy(" No map ", "report"))
        assertEquals("report", ReportMail.copy("  ", "report"))
        assertEquals("No map", ReportMail.copy("No map", null))
        assertEquals(300_000, ReportMail.copy("", "x".repeat(400_000)).length)
    }

    @Test fun aDescriptionIsNeeded() {
        assertFalse(ReportMail.ready("   ab  "))
        assertTrue(ReportMail.ready("No map"))
    }
}
