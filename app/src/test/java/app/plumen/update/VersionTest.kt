package app.plumen.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionTest {
    @Test
    fun comparesVersions() {
        assertTrue(Version.compare("0.2.0", "0.1.9") > 0)
        assertTrue(Version.compare("1.2.10", "1.2.9") > 0)
        assertTrue(Version.compare("v1.0.0", "1.0.0-beta.2") > 0)
        assertTrue(Version.compare("1.0.0-beta.10", "1.0.0-beta.2") > 0)
        assertTrue(Version.compare("1.0.0-alpha", "1.0.0-beta") < 0)
        assertEquals(0, Version.compare("1.0", "1.0.0"))
    }
}
