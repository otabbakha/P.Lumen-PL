package app.plumen.remote

import app.plumen.R
import app.plumen.domain.Powertrain
import app.plumen.domain.VehicleStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** All values are made up. */
class ClimateStartTest {
    private val sent = 1_700_000_000L
    private fun s(after: Long, on: Boolean = false, fail: String? = null, failAt: Long? = null, soc: Double? = 60.0, type: Powertrain = Powertrain.ELECTRIC) =
        VehicleStatus(fetchedAt = sent + after, updatedAt = sent + after, preconditioning = on, climateFail = fail, climateAt = failAt, soc = soc, powertrain = type)

    @Test fun `off in a later report means it did not start`() {
        assertTrue(ClimateStart.failed(s(60), null, sent))
        assertFalse("runs", ClimateStart.failed(s(60, on = true), null, sent))
        assertFalse("too early to tell", ClimateStart.failed(s(20), null, sent))
        assertFalse("from before", ClimateStart.failed(s(-60), null, sent)); assertFalse(ClimateStart.failed(null, null, sent))
        assertTrue("says why at once", ClimateStart.failed(s(20, fail = "DoorOpened", failAt = sent + 10), null, sent))
    }

    @Test fun `only a reason of this command counts`() {
        assertEquals(ClimateStart.Reason.DOOR, ClimateStart.reason(s(60, fail = "DoorOpened", failAt = sent + 30), null, sent))
        assertNull("an old one", ClimateStart.reason(s(60, fail = "DoorOpened", failAt = sent - 30), null, sent))
        // Without a time: only when it was not there before.
        assertEquals(ClimateStart.Reason.BATTERY, ClimateStart.reason(s(60, fail = "LowBattery"), s(-100), sent))
        assertNull(ClimateStart.reason(s(60, fail = "LowBattery"), s(-100, fail = "LowBattery"), sent))
        assertNull("not known", ClimateStart.reason(s(60, fail = "Something", failAt = sent + 30), null, sent)); assertNull(ClimateStart.reason(s(60), null, sent))
    }

    @Test fun `a later report that it runs puts the card away`() {
        fun r(pr: CommandProblem, c: Command = Command.CLIMATE_ON) = CommandReport(c, sent * 1000, pr, emptyList())
        for (pr in listOf(CommandProblem.NOT_STARTED, CommandProblem.UNCONFIRMED)) {
            assertTrue(r(pr).overtaken(s(600, on = true)))
            assertFalse("still off", r(pr).overtaken(s(600))); assertFalse("from before", r(pr).overtaken(s(-5, on = true))); assertFalse(r(pr).overtaken(null))
        }
        assertFalse(r(CommandProblem.UNCONFIRMED, Command.LOCK).overtaken(s(600, on = true))); assertFalse(r(CommandProblem.CAR).overtaken(s(600, on = true)))
    }

    @Test fun `the battery is named only where it can be the reason`() {
        assertEquals(50, ClimateStart.lowLevel(s(60, soc = 49.0))); assertNull(ClimateStart.lowLevel(s(60, soc = 50.0))); assertEquals(50, ClimateStart.lowLevel(s(60, soc = null)))
        assertEquals(20, ClimateStart.lowLevel(s(60, soc = 10.0, type = Powertrain.PLUGIN_HYBRID))); assertNull(ClimateStart.lowLevel(s(60, soc = 10.0, type = Powertrain.PLUGIN_HYBRID).copy(charging = true)))
        fun text(level: Int?, r: ClimateStart.Reason? = null) = CommandReport(Command.CLIMATE_ON, 1, CommandProblem.NOT_STARTED, emptyList(), "Brand", r, level).let { it.explain to it.explainArg }
        assertEquals(R.string.climate_check_level to "50", text(50)); assertEquals(R.string.climate_check to "", text(null)); assertEquals(R.string.climate_why_door, text(50, ClimateStart.Reason.DOOR).first)
    }
}
