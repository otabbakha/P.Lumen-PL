package app.plumen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OldDepartureTest {
    private fun plan(set: Boolean, more: String = "") =
        """{"departTs":1000000,"target":90,"precondition":true,"startTs":990000,"delayedSet":$set$more}"""

    @Test fun ownSettingComesBackOnlyWhenThePlanChangedIt() {
        assertEquals(OldDeparture.Own(true, 22, 30), OldDeparture.own(plan(true, ""","prevDelayed":true,"prevHour":22,"prevMinute":30"""), 999_000))
        // Values that were the default are not in the saved text.
        assertEquals(OldDeparture.Own(false, 23, 0), OldDeparture.own(plan(true), 999_000))
        assertNull(OldDeparture.own(plan(false), 999_000))
        assertNull(OldDeparture.own(plan(true), 1_000_000 + 8 * 86400))
        assertNull(OldDeparture.own("", 999_000))
    }
}
