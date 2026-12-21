package app.plumen.api

import app.plumen.domain.SharedLocation
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortLinksTest {
    @Test fun detectsShortLinks() {
        assertEquals("https://maps.app.goo.gl/abc123", SharedLocation.shortLink("Café Rot\nhttps://maps.app.goo.gl/abc123"))
        assertEquals("https://goo.gl/maps/xyz", SharedLocation.shortLink("https://goo.gl/maps/xyz"))
        assertNull(SharedLocation.shortLink("https://goo.gl/other"))
        assertNull(SharedLocation.shortLink("https://www.openstreetmap.org/#map=17/48.1/11.5"))
        assertTrue(SharedLocation.isShortLink("https://maps.app.goo.gl/abc123"))
        assertFalse(SharedLocation.isShortLink("https://evil.example/maps.app.goo.gl/x"))
    }

    @Test fun staysOnGoogle() {
        assertTrue(ShortLinks.isGoogle("maps.app.goo.gl"))
        assertTrue(ShortLinks.isGoogle("www.google.com"))
        assertTrue(ShortLinks.isGoogle("consent.google.de"))
        assertTrue(ShortLinks.isGoogle("www.google.co.uk"))
        assertFalse(ShortLinks.isGoogle("google.com.evil.example"))
        assertFalse(ShortLinks.isGoogle("notgoogle.example"))
    }

    @Test fun alwaysHttps() {
        assertEquals("https://maps.app.goo.gl/abc", ShortLinks.secure("http://maps.app.goo.gl/abc".toHttpUrl()).toString())
        assertEquals("https://www.google.com/maps/place/X", ShortLinks.secure("http://www.google.com/maps/place/X".toHttpUrl()).toString())
        assertEquals("https://www.google.com/maps", ShortLinks.secure("https://www.google.com/maps".toHttpUrl()).toString())
    }

    @Test fun placeNames() {
        assertEquals("Café Rot", ShortLinks.placeName("https://www.google.com/maps/place/Caf%C3%A9+Rot/data=!4m2"))
        assertEquals("Lindenstraße 12, München", ShortLinks.placeName("https://maps.google.com/?q=Lindenstra%C3%9Fe+12,+M%C3%BCnchen&ftid=0x1"))
        assertNull(ShortLinks.placeName("https://www.google.com/maps"))
    }
}
