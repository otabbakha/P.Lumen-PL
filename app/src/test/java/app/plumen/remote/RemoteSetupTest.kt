package app.plumen.remote

import app.plumen.R
import app.plumen.core.AppJson
import app.plumen.remote.AuthenticatorRejectedException.Reason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteSetupTest {
    @Test fun refusalsAreToldApart() {
        assertEquals(Reason.WRONG, AuthenticatorRejectedException.of("NOK:ACCESS").reason)
        assertEquals(Reason.BLOCKED, AuthenticatorRejectedException.of("NOK:NOK_BLOCKED").reason)
        assertEquals(Reason.LOCKED, AuthenticatorRejectedException.of("NOK:MAXNBTOOLS").reason)
        assertEquals(Reason.LOCKED, AuthenticatorRejectedException.of("NOK:FORBIDDEN").reason)
        assertEquals(Reason.OTHER, AuthenticatorRejectedException.of(null).reason)
        // Whatever else the server says is not passed on: it could repeat what was typed in.
        val e = AuthenticatorRejectedException.of("code 1234 wrong")
        assertNull(e.code); assertFalse("1234" in e.message!!)
    }

    @Test fun aFailedCheckSaysSoWithoutACommand() {
        val r = CommandReport(null, 1, CommandProblem.SIGN_IN, listOf(StepAt(ReportStep.ACTIVATED, 1), StepAt(ReportStep.REFUSED, 2, "MQTT connect: code 2")))
        assertEquals(R.string.setup_check, r.title); assertEquals(R.string.why_check_refused, r.explain); assertEquals(R.string.setup_refused, r.afterSetup)
        assertEquals(r, AppJson.decodeFromString(CommandReport.serializer(), AppJson.encodeToString(CommandReport.serializer(), r)))
        assertEquals(R.string.setup_no_connection, r.copy(problem = CommandProblem.OFFLINE).afterSetup)
        assertEquals(R.string.setup_limit, r.copy(problem = CommandProblem.LIMIT).afterSetup)
    }

    /** Reports stored by older app versions still open. */
    @Test fun oldReportsCanBeRead() {
        val r = AppJson.decodeFromString(CommandReport.serializer(), """{"command":"WAKE","atMs":1,"problem":"SIGN_IN","steps":[{"step":"STARTED","atMs":1}]}""")
        assertEquals(Command.WAKE, r.command); assertEquals(R.string.why_sign_in, r.explain)
    }
}
