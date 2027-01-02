package app.plumen.remote

import app.plumen.core.AppJson
import app.plumen.domain.Redact
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class CommandReportTest {
    private fun of(code: String? = null, error: String? = null, detail: String? = null) = CommandResult(false, code, error, detail)

    @Test fun everyFailureHasItsSentence() {
        for (c in listOf(2, 4, 5)) assertEquals(CommandProblem.SIGN_IN, CommandProblem.of(of(error = "network", detail = "MQTT connect: code $c")))
        assertEquals(CommandProblem.CONNECTION, CommandProblem.of(of(error = "network", detail = "MQTT connect: code 3")))
        assertEquals(CommandProblem.CONNECTION, CommandProblem.of(of(error = "network", detail = "MQTT connect: code 32109 · EOFException")))
        assertEquals(CommandProblem.OFFLINE, CommandProblem.of(of(error = "network", detail = "sign-in: UnknownHostException")))
        assertEquals(CommandProblem.CONNECTION, CommandProblem.of(of(error = "failed")))
        assertEquals(CommandProblem.CAR, CommandProblem.of(of(error = "no_answer")))
        assertEquals(CommandProblem.CAR_ERROR, CommandProblem.of(of("500", "vehicle_error")))
        assertEquals(CommandProblem.REFUSED, CommandProblem.of(of("300", "refused")))
        assertEquals(CommandProblem.REFUSED, CommandProblem.of(of("700", "failed")))
        assertEquals(CommandProblem.SETUP, CommandProblem.of(of("400", "rejected")))
        assertEquals(CommandProblem.LIMIT, CommandProblem.of(of(error = "limit")))
        assertFalse(CommandProblem.LIMIT.canRetry)
        assertNull(CommandProblem.of(CommandResult(true, "0")))
        assertNull(CommandProblem.of(of(error = "not_ready")))
    }

    @Test fun setUpAgainOnlyWhereItHelps() {
        val setup = setOf(CommandProblem.SIGN_IN, CommandProblem.SETUP)
        for (p in CommandProblem.entries) {
            val command = CommandReport(Command.WAKE, 0, p, emptyList())
            assertEquals(p.name, p in setup, command.setupAtFault)
            assertEquals(p.name, p in setup || p == CommandProblem.CONNECTION || p == CommandProblem.SERVICES, command.remoteDown)
            // The connection check after the set-up.
            val check = CommandReport(null, 0, p, emptyList())
            // Without the service a new SMS would not help either.
            assertEquals(p.name, p != CommandProblem.SERVICES, check.setupAtFault)
            assertEquals(p.name, true, check.remoteDown)
        }
    }

    @Test fun knownAnswersSayWhy() {
        val known = mapOf(
            "422" to CommandProblem.PRIVACY, "423" to CommandProblem.BATTERY, "501" to CommandProblem.QUOTA, "502" to CommandProblem.RUNNING,
            "503" to CommandProblem.TOO_OFTEN, "504" to CommandProblem.TOO_OFTEN, "505" to CommandProblem.TOO_OFTEN,
        )
        for ((code, problem) in known) {
            val r = of(code, RemoteControl.errorFor(code))
            assertEquals(code, problem, CommandProblem.of(r))
            assertEquals(code, code == "422", problem.canRetry)
            assertEquals(code, ReportStep.REFUSED, CommandProblem.lastStep(r))
        }
        assertEquals(CommandProblem.REFUSED, CommandProblem.of(of("506", RemoteControl.errorFor("506"))))
    }

    @Test fun lastStep() {
        assertEquals(ReportStep.ACCEPTED, CommandProblem.lastStep(CommandResult(true, "0")))
        assertEquals(ReportStep.REFUSED, CommandProblem.lastStep(of(error = "network", detail = "MQTT connect: code 2")))
        assertEquals(ReportStep.LOST, CommandProblem.lastStep(of(error = "no_answer", detail = "MQTT answer: closed")))
        assertEquals(ReportStep.NO_ANSWER, CommandProblem.lastStep(of(error = "no_answer")))
    }

    @Test fun isStoredAndRead() {
        val r = CommandReport(Command.WAKE, 1_000, CommandProblem.CONNECTION, listOf(StepAt(ReportStep.STARTED, 1_000), StepAt(ReportStep.NO_CONNECTION, 21_000, "MQTT connect: code 5")))
        assertEquals(r, AppJson.decodeFromString(CommandReport.serializer(), AppJson.encodeToString(CommandReport.serializer(), r)))
    }

    /** The log and the copied report go through Redact, which must leave the reason readable. */
    @Test fun reasonsSurviveRedact() {
        for (s in listOf("sign-in: HTTP 500", "one-time access: IOException", "one-time sign-in: HTTP 503", "MQTT connect: code 32109 · EOFException", "MQTT connect: code 2", "MQTT subscribe: code 128", "MQTT send: code 32104", "new access", "same access", "MQTT answer: closed", "code 400", "code 400 · authorization.denied.cvs.response.no.matching.service.key"))
            assertEquals(s, Redact.text(s))
    }
}
