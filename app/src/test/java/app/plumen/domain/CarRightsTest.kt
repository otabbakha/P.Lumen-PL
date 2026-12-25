package app.plumen.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class CarRightsTest {
    private fun rights(vararg codes: String) = """{"services":{"BTA":[${codes.joinToString { """{"code":"$it","name":"x","mqtt_services":["RemoteServices"]}""" }}]}}"""

    @Test fun carWithoutDoorsHornAndLights() =
        assertEquals(setOf("DOORS", "HORN", "LIGHTS"), CarRights.missing(rights("NAS01", "NBM01", "NAO01")))

    @Test fun carWithAllFunctions() = assertEquals(emptySet<String>(), CarRights.missing(rights("NAS01", "NBM01", "NEE02", "NEF01")))

    @Test fun unknownAnswersHideNothing() {
        for (s in listOf(null, "", "[]", "{}", rights(), rights("NAO01"), """{"services":{"BTA":null}}""")) assertEquals(emptySet<String>(), CarRights.missing(s))
    }

    @Test fun servicesWithoutAnyRemoteFunction() {
        org.junit.Assert.assertTrue(CarRights.withoutRemote(rights("NAE01", "NAO01")))
        // No answer or no services say nothing.
        for (r in listOf(null, "", "[]", "{}", """{"services":{}}""", rights(), rights("NAE01", "NAS01"))) org.junit.Assert.assertFalse(CarRights.withoutRemote(r))
    }
}
