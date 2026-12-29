package app.plumen.core

import android.app.ApplicationExitInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class HouseGuardTest {
    @Test fun onlyABreakdownTurnsTheBuildingsOff() {
        // A crash, one in the map, no memory left, standing still, ended by a signal, and nobody knows.
        for (r in listOf(ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_LOW_MEMORY, ApplicationExitInfo.REASON_ANR, ApplicationExitInfo.REASON_SIGNALED, null)) assertEquals("$r", true, HouseGuard.brokeDown(r))
        // Closed by the user, stopped in the settings, a changed permission, an update.
        for (r in listOf(ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_USER_STOPPED, ApplicationExitInfo.REASON_PERMISSION_CHANGE, 15, 16)) assertEquals("$r", false, HouseGuard.brokeDown(r))
    }
}
