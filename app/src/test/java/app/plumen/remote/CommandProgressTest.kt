package app.plumen.remote

import app.plumen.remote.StepState.ACTIVE
import app.plumen.remote.StepState.FAILED
import app.plumen.remote.StepState.NEXT
import app.plumen.remote.StepState.OK
import org.junit.Assert.assertEquals
import org.junit.Test

class CommandProgressTest {
    private val c = CommandProgress(1, Command.CLIMATE_ON)
    private fun states(p: CommandProgress) = CommandStep.entries.map { p.state(it) }

    @Test fun stepsFollowEachOther() {
        assertEquals(listOf(ACTIVE, NEXT, NEXT), states(c))
        assertEquals(listOf(OK, ACTIVE, NEXT), states(c.copy(step = CommandStep.ACCEPTED)))
        assertEquals(listOf(OK, OK, ACTIVE), states(c.copy(step = CommandStep.DONE)))
        assertEquals(listOf(OK, OK, OK), states(c.copy(step = CommandStep.ACCEPTED, finished = true)))
    }

    @Test fun failsWhereItStopped() {
        fun after(r: CommandResult) = states(c.copy(step = CommandProgress.failedAt(r), error = 1))
        // Nothing came back from the car, or it refused.
        assertEquals(listOf(OK, FAILED, NEXT), after(CommandResult(false, error = "no_answer")))
        assertEquals(listOf(OK, FAILED, NEXT), after(CommandResult(false, "500", "vehicle_error")))
        // It never got as far as the car.
        for (r in listOf(CommandResult(false, error = "network"), CommandResult(false, error = "limit"), CommandResult(false, "400", "rejected")))
            assertEquals(listOf(FAILED, NEXT, NEXT), after(r))
    }

    @Test fun oneStepAfterTheOther() {
        fun drawn(p: CommandProgress, at: Int, full: Boolean) = CommandStep.entries.map { p.drawn(it, at, full) }
        // Two confirmations at once: the second step waits for the line, then for its own turn.
        val p = c.copy(step = CommandStep.DONE)
        assertEquals(listOf(OK, NEXT, NEXT), drawn(p, 1, false))
        assertEquals(listOf(OK, ACTIVE, NEXT), drawn(p, 1, true))
        assertEquals(listOf(OK, OK, ACTIVE), drawn(p, 2, true))
        assertEquals(listOf(OK, OK, OK), drawn(p.copy(finished = true), 3, true))
        // A refusal shows only once its step has its turn.
        val refused = c.copy(step = CommandStep.ACCEPTED, error = 1)
        assertEquals(listOf(ACTIVE, NEXT, NEXT), drawn(refused, 0, true))
        assertEquals(listOf(OK, FAILED, NEXT), drawn(refused, 1, true))
    }

    @Test fun climateOffOnlyWhenTheCarDidNotAnswerToOn() {
        fun offers(cmd: Command, problem: CommandProblem?, error: Int? = 1) =
            CommandProgress(1, cmd, error = error, report = problem?.let { CommandReport(cmd, 1, it, emptyList()) }).offersClimateOff
        for (p in CommandProblem.entries) assertEquals(p.name, p == CommandProblem.UNCONFIRMED || p == CommandProblem.CAR, offers(Command.CLIMATE_ON, p))
        for (cmd in Command.entries - Command.CLIMATE_ON) assertEquals(cmd.name, false, offers(cmd, CommandProblem.UNCONFIRMED))
        // Still under way, or failed before anything was sent.
        assertEquals(false, offers(Command.CLIMATE_ON, null, error = null))
        assertEquals(false, offers(Command.CLIMATE_ON, null))
    }

    @Test fun unconfirmedIsNoFailure() {
        val report = CommandReport(Command.CLIMATE_ON, 1, CommandProblem.UNCONFIRMED, emptyList())
        assertEquals(listOf(OK, StepState.WAITING, NEXT), states(c.copy(step = CommandStep.ACCEPTED, error = 1, report = report)))
        // The car has reported, only not that it runs: nothing is red, the last step is open.
        assertEquals(listOf(OK, OK, NEXT), states(c.copy(step = CommandStep.DONE, error = 1, report = report)))
        assertEquals(listOf(OK, OK, FAILED), states(c.copy(step = CommandStep.DONE, error = 1, report = report.copy(problem = CommandProblem.NOT_STARTED))))
    }
}
