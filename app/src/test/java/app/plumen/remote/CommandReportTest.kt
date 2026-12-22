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
        assertEquals(CommandProblem.CONNECTION, CommandProblem.of(of(error = "network", detail = "MQTT connect: code 5")))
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

    @Test fun lastStep() {
        assertEquals(ReportStep.ACCEPTED, CommandProblem.lastStep(CommandResult(true, "0")))
        assertEquals(ReportStep.LOST, CommandProblem.lastStep(of(error = "no_answer", detail = "MQTT answer: closed")))
        assertEquals(ReportStep.NO_ANSWER, CommandProblem.lastStep(of(error = "no_answer")))
    }

    @Test fun isStoredAndRead() {
        val r = CommandReport(Command.WAKE, 1_000, CommandProblem.CONNECTION, listOf(StepAt(ReportStep.STARTED, 1_000), StepAt(ReportStep.NO_CONNECTION, 21_000, "MQTT connect: code 5")))
        assertEquals(r, AppJson.decodeFromString(CommandReport.serializer(), AppJson.encodeToString(CommandReport.serializer(), r)))
    }

    /** The log and the copied report go through Redact, which must leave the reason readable. */
    @Test fun reasonsSurviveRedact() {
        for (s in listOf("sign-in: HTTP 500", "one-time access: IOException", "one-time sign-in: HTTP 503", "MQTT connect: code 32109 · EOFException", "MQTT send: code 32104", "MQTT answer: closed", "code 400"))
            assertEquals(s, Redact.text(s))
    }
}
