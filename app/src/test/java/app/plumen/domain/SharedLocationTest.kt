package app.plumen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharedLocationTest {
    private fun at(t: String) = SharedLocation.withLabel(t)

    @Test fun geoAddresses() {
        assertEquals(SharedPoint(48.1374, 11.5755), at("geo:48.1374,11.5755"))
        assertEquals(SharedPoint(48.1374, 11.5755, "Lindenstraße 12"), at("geo:0,0?q=48.1374,11.5755(Lindenstraße 12)"))
        assertEquals(SharedPoint(48.1374, 11.5755), at("geo:48.1374,11.5755?z=17"))
        assertNull(at("geo:0,0?q=Lindenstraße 12 München"))
    }

    @Test fun mapLinks() {
        assertEquals(SharedPoint(48.1374, 11.5755), at("https://www.openstreetmap.org/?mlat=48.1374&mlon=11.5755#map=17/48.1374/11.5755"))
        assertEquals(SharedPoint(48.1374, 11.5755), at("https://www.openstreetmap.org/#map=17/48.1374/11.5755"))
        assertEquals(SharedPoint(48.1374, 11.5755), at("https://maps.apple.com/?ll=48.1374,11.5755&q=Pin"))
        assertEquals(SharedPoint(48.1374, 11.5755), at("https://www.google.com/maps/place/X/@48.1374,11.5755,17z"))
        assertEquals(SharedPoint(48.1374, 11.5755), at("https://www.google.com/maps/search/?api=1&query=48.1374%2C11.5755"))
        assertEquals(SharedPoint(48.1374, 11.5755, "Lindenstraße 12"), at("Lindenstraße 12\nhttps://maps.apple.com/?ll=48.1374,11.5755"))
    }

    @Test fun plainTextAndNothing() {
        assertEquals(SharedPoint(48.1374, -11.5755), at("48.1374, -11.5755"))
        assertNull(at("https://maps.app.goo.gl/abcdEF123"))
        assertNull(at("Meet you at the bakery"))
        assertNull(at(""))
        assertNull(at("geo:0,0"))
        assertNull(at("123.4, 500.1"))
    }
}
