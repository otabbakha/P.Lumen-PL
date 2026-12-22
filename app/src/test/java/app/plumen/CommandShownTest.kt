package app.plumen

import app.plumen.domain.VehicleStatus
import app.plumen.remote.Command
import app.plumen.ui.MainViewModel
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandShownTest {
    private val sent = 1_800_000_000L
    private val s = VehicleStatus(fetchedAt = sent + 60, updatedAt = sent + 60)

    private fun early(cmd: Command, s: VehicleStatus, at: Pair<Int, Int>? = null) = MainViewModel.showsEarly(cmd, s, sent, at)

    @Test fun beforeTheFinalAnswerOnlyRealEffectsCount() {
        assertTrue(early(Command.WAKE, s))
        assertFalse(early(Command.WAKE, s.copy(updatedAt = sent - 60)))
        assertTrue(early(Command.CLIMATE_ON, s.copy(preconditioning = true)))
        // Known from before the command.
        assertFalse(early(Command.CLIMATE_ON, s.copy(preconditioning = true, updatedAt = sent - 60)))
        // The report of the car waking up: it still charges.
        assertFalse(early(Command.CHARGE_STOP, s.copy(charging = true)))
        assertTrue(early(Command.CHARGE_STOP, s))
        assertTrue(early(Command.CHARGE_STOP, s.copy(charging = true, nextDelayedTime = "PT22H30M"), 22 to 30))
        for (c in listOf(Command.HORN, Command.LIGHTS, Command.LOCK, Command.UNLOCK, Command.PROGRAMS)) assertFalse(c.name, early(c, s.copy(doorsLocked = c == Command.LOCK)))
    }
}
