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

    @Test fun theZipHoldsWhatIsShown() {
        val report = ReportMail.full("P.Lumen 1\n\n", listOf("2026-01-02 03:04:05 · level 70.0 %"), "log line")
        assertEquals("P.Lumen 1\n\n--- Battery readings, last 14 days ---\n2026-01-02 03:04:05 · level 70.0 %\n\n--- App log, last 14 days ---\nlog line", report)
        val text = ReportMail.text("No map", report)
        java.util.zip.ZipInputStream(ReportMail.zip(text).inputStream()).use { z ->
            assertEquals(ReportMail.FILE, z.nextEntry!!.name)
            assertEquals(text, z.readBytes().decodeToString())
            assertNull(z.nextEntry)
        }
        assertEquals("p-lumen-report-2026-01-02.zip", ReportMail.zipName(java.time.LocalDate.of(2026, 1, 2)))
        assertEquals("application/zip", ReportMail.intent("No map", file).type)
    }

    @Test fun aDescriptionIsNeeded() {
        assertFalse(ReportMail.ready("   ab  "))
        assertTrue(ReportMail.ready("No map"))
    }

    @Test fun mailAppsAreAddressedByNameWhenTheSystemFindsNone() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val pm = org.robolectric.Shadows.shadowOf(ctx.packageManager)
        fun app(name: String, vararg filters: android.content.IntentFilter) {
            val c = android.content.ComponentName(name, "$name.Compose")
            pm.addActivityIfNotPresent(c)
            filters.forEach { it.addCategory(Intent.CATEGORY_DEFAULT); pm.addIntentFilterForActivity(c, it) }
        }
        fun mailto() = android.content.IntentFilter(Intent.ACTION_SENDTO).apply { addDataScheme("mailto") }
        fun send() = android.content.IntentFilter(Intent.ACTION_SEND).apply { addDataType("*/*") }
        val i = ReportMail.intent("No map", file)
        assertTrue(ReportMail.named(ctx, i).isEmpty())
        app("org.example.mail", mailto(), send())
        app("org.example.links", mailto()) // takes no attachment
        app("org.example.notes", send())   // no mail app
        val found = ReportMail.named(ctx, i).single()
        assertEquals("org.example.mail", found.`package`)
        assertNull(found.selector)
        assertEquals(file, found.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        assertTrue(found.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }

    @Test fun everyMailAppMayReadTheReport() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val pm = org.robolectric.Shadows.shadowOf(app.packageManager)
        listOf("org.example.mail", "org.example.post").forEach { name ->
            val c = android.content.ComponentName(name, "$name.Compose")
            pm.addActivityIfNotPresent(c)
            pm.addIntentFilterForActivity(c, android.content.IntentFilter(Intent.ACTION_SENDTO).apply { addDataScheme("mailto"); addCategory(Intent.CATEGORY_DEFAULT) })
        }
        val granted = mutableListOf<String>()
        val ctx = object : android.content.ContextWrapper(app) {
            override fun startActivity(intent: Intent) = Unit
            override fun grantUriPermission(toPackage: String, uri: Uri, modeFlags: Int) {
                assertEquals(file, uri); assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, modeFlags); granted += toPackage
            }
        }
        ReportMail.open(ctx, "No map", null)
        assertTrue(granted.isEmpty())
        ReportMail.open(ctx, "No map", file)
        assertEquals(listOf("org.example.mail", "org.example.post"), granted.sorted())
    }
}
