package app.plumen.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrandsTest {
    @Test fun allFiveBrandsWithOwnScheme() {
        assertEquals(listOf("peugeot", "citroen", "ds", "opel", "vauxhall"), Brands.all.map { it.id })
        assertEquals(5, Brands.all.map { it.scheme }.toSet().size)
        Brands.all.forEach { b ->
            assertTrue(b.id, b.countries.isNotEmpty())
            assertTrue(b.id, b.oauthBase.startsWith("https://idpcvs.") && b.oauthBase.endsWith("/am/oauth2"))
        }
    }

    @Test fun countryFallsBackWhenBrandDoesNotServeIt() {
        val vauxhall = Brands.byId("vauxhall")
        assertEquals("gb", vauxhall.countryOrDefault("de"))
        assertEquals("de", Brands.byId("peugeot").countryOrDefault("DE"))
        assertEquals("mymap://oauth2redirect/de", Brands.byId("peugeot").redirectUri("de"))
    }

    @Test fun unknownBrandIsPeugeot() {
        assertEquals("peugeot", Brands.byId("unknown").id)
        assertEquals("peugeot", Brands.byId(null).id)
    }

    @Test fun multilingualCountriesFollowThePhone() {
        assertEquals("de-CH", BrandConfig.localeFor("ch", "fr-CH", "de"))
        assertEquals("fr-CH", BrandConfig.localeFor("ch", "fr-CH", "en"))
        assertEquals("nl-BE", BrandConfig.localeFor("be", "fr-BE", "nl"))
        assertEquals("de-DE", BrandConfig.localeFor("de", "de-DE", "fr"))
    }
}
