package app.plumen.ui

import app.plumen.ui.screens.SettingsPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsPageTest {
    /** An update installed while a page was open restores that page by its name. */
    @Test fun namesOfOlderVersionsStillOpenAPage() {
        val names = listOf(
            "CONNECTION", "VEHICLE", "PRICES", "NOTIFICATIONS", "MAP", "SECURITY", "APP", "ABOUT", "ADVANCED", "CLOUD", "DATA", "RAW",
            "REMOTE", "WEATHER", "BATTERY", "UPDATES", "BACKUP", "ANDROID_AUTO", "PLACES", "CLOUD_TRIPS",
        )
        names.forEach { assertEquals(it, SettingsPage.valueOf(it).name) }
        SettingsPage.entries.forEach { assertEquals(it.name, it.current, it.current.current) }
        // Where the content went.
        assertEquals(SettingsPage.APP, SettingsPage.WEATHER.current)
        assertEquals(SettingsPage.MAP, SettingsPage.PLACES.current)
        assertEquals(SettingsPage.SECURITY, SettingsPage.BACKUP.current)
    }

    @Test fun backLeadsToThePageThatOpensIt() {
        assertEquals(SettingsPage.ABOUT, SettingsPage.UPDATES.parent)
        assertEquals(SettingsPage.SECURITY, SettingsPage.DATA.parent)
        assertEquals(SettingsPage.CLOUD, SettingsPage.RAW.parent)
        assertTrue(SettingsPage.entries.all { it.parent == null || it.parent!!.current == it.parent })
    }
}
