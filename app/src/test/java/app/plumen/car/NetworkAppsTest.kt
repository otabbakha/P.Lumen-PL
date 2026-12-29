package app.plumen.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NetworkAppsTest {
    private fun at(operator: String) = Charger("Station", 0.0, 0.0, 0.0, null, 150.0, true, false, operator)

    @Test fun findsTheNetworkOfAStation() {
        assertEquals("EnBW", NetworkApps.network(at("EnBW mobility+ AG und Co.KG")))
        assertEquals("Ionity", NetworkApps.network(at("IONITY GmbH")))
        assertNull(NetworkApps.network(at("Stadtwerke Musterstadt"))); assertNull(NetworkApps.network(at("")))
    }

    @Test fun everyNetworkIsOneToPreferAndInTheManifest() {
        val manifest = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map(::File).first { it.exists() }.readText()
        NetworkApps.PACKAGES.forEach { (name, pkg) ->
            assertTrue(name, name in Chargers.NETWORKS)
            assertTrue(pkg, "<package android:name=\"$pkg\" />" in manifest)
        }
        // And Google Play, for the invitation to the test there.
        assertTrue("<package android:name=\"com.android.vending\" />" in manifest)
        // And Android Auto, to know whether the phone is connected to the car.
        assertTrue("<package android:name=\"com.google.android.projection.gearhead\" />" in manifest)
        assertEquals(NetworkApps.PACKAGES.size + 2, Regex("<package android:name=").findAll(manifest).count())
    }
}
