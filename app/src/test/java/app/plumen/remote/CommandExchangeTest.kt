package app.plumen.remote

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.eclipse.paho.client.mqttv3.MqttException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.EOFException
import java.io.IOException
import java.net.UnknownHostException

class CommandExchangeTest {
    private val forced = mutableListOf<Boolean>()
    private val used = mutableListOf<String>()
    private var closed = 0
    private val notes = mutableListOf<ReportStep>()

    /** [answers]: per request a return code, null for no answer, or an exception. */
    private fun run(vararg answers: Any?, fresh: Boolean = false, mayRenew: Boolean = true): CommandResult = runBlocking {
        val left = answers.toMutableList()
        CommandExchange(
            token = { force -> forced += force; if (force) RemoteToken("new", true) else RemoteToken("old", fresh) },
            request = { t -> used += t; when (val a = left.removeAt(0)) { is Exception -> throw a; else -> a as String? } },
            close = { closed++ },
            mayRenew = { mayRenew },
            note = { s, _ -> notes += s },
        ).run()
    }

    /** [codes] as they come in, then nothing more; a number is a pause in ms. */
    private fun final(vararg codes: Any): Pair<String?, List<String>> = runBlocking {
        val inbox = Channel<String>(Channel.UNLIMITED)
        val seen = mutableListOf<String>()
        launch { for (c in codes) if (c is Int) delay(c.toLong()) else inbox.send(c as String) }
        Answers.final(inbox, AnswerWait(firstMs = 400, stepMs = 800, totalMs = 2_000, lateMs = 300)) { seen += it } to seen
    }

    @Test fun stepsAreNoOutcome() {
        assertEquals("0" to listOf("900", "901", "902", "903"), final("900", "901", "902", "903", "0"))
        // The final answer may come later than a first answer would have to.
        assertEquals("0" to listOf("903"), final("903", 550, "0"))
        assertEquals("903" to listOf("901", "903"), final("901", "903"))
        assertEquals(null to emptyList<String>(), final())
    }

    @Test fun lostConnectionAfterAStepIsStillUnderWay() = runBlocking {
        val lost = RemoteFault(RemoteFault.ANSWER, "closed")
        val wait = AnswerWait(400, 800, 2_000)
        val inbox = Channel<String>(Channel.UNLIMITED)
        inbox.send("903"); inbox.close(lost)
        assertEquals("903", Answers.final(inbox, wait) {})
        val before = Channel<String>(Channel.UNLIMITED).apply { close(lost) }
        assertTrue(runCatching { Answers.final(before, wait) {} }.exceptionOrNull() is RemoteFault)
    }

    @Test fun lateRefusalMeansNoAnswer() {
        assertEquals("300", final("300").first)
        assertEquals("300", final("903", "300").first)
        assertEquals(null, final("901", 450, "300").first)
        assertEquals("500", final("901", 450, "500").first)
        assertEquals(null, final("901", Answers.code("300", "request time out")).first)
        assertEquals("300", Answers.code("300", null))
        assertEquals("300", Answers.code("300", "not supported"))
    }

    @Test fun passedOnIsNotRefused() {
        val r = run("903")
        assertFalse(r.ok)
        assertTrue(r.underway)
        assertEquals(1, used.size)
        assertEquals(CommandProblem.UNCONFIRMED, CommandProblem.of(r))
        assertEquals(CommandStep.ACCEPTED, CommandProgress.failedAt(r))
    }

    @Test fun oneTryWhenItWorks() {
        assertTrue(run("0").ok)
        assertEquals(listOf("old"), used)
    }

    @Test fun failedConnectionGetsANewToken() {
        assertTrue(run(IOException("closed"), "0").ok)
        assertEquals(listOf("old", "new"), used)
        assertEquals(listOf(ReportStep.NO_CONNECTION, ReportStep.RETRY), notes)
        assertEquals(1, closed)
    }

    @Test fun refusedConnectionIsNotCalledNoConnection() {
        assertTrue(run(RemoteFault("MQTT connect", "code 2"), "0").ok)
        assertEquals(listOf(ReportStep.REFUSED, ReportStep.RETRY), notes)
    }

    @Test fun noNewTokenWhenItIsAlreadyNew() {
        assertTrue(run(IOException(), "0", fresh = true).ok)
        used.clear()
        assertTrue(run(IOException(), "0", mayRenew = false).ok)
        assertEquals(listOf("old", "old"), used)
        assertTrue(forced.none { it })
    }

    @Test fun givesUpAfterTheSecondFailedConnection() {
        assertThrows(IOException::class.java) { run(IOException(), IOException(), "0") }
        assertEquals(2, used.size)
    }

    @Test fun refusedTokenIsRenewedOnce() {
        assertTrue(run("400", "0").ok)
        assertEquals(listOf("old", "new"), used)
    }

    /** Refused with a new access as well: only this command, remote control stays set up. */
    @Test fun refusedCommandIsNoRefusedAccess() {
        val r = run("400", "400")
        assertEquals("refused", r.error)
        assertEquals("400", r.code)
        assertEquals(CommandProblem.REFUSED, CommandProblem.of(r))
        assertFalse(r.notSupported)
        assertFalse(CommandReport(Command.LIGHTS, 0, CommandProblem.of(r)!!, emptyList()).remoteDown)
    }

    @Test fun accessFromAMomentAgoIsNotRenewed() {
        assertEquals("refused", run("400", mayRenew = false).error)
        assertEquals(listOf("old"), used)
        assertTrue(forced.none { it })
    }

    @Test fun functionOutsideTheServicesIsNotRepeated() {
        val code = Answers.code("400", "[authorization.denied.cvs.response.no.matching.service.key]")
        val r = run(code)
        assertTrue(r.notSupported)
        assertEquals("400", r.code)
        assertEquals(1, used.size)
        assertEquals("400", Answers.code("400", "[authorization.denied]"))
        assertEquals("400", Answers.code("400", null))
    }

    @Test fun reasonHoldsNothingPersonal() {
        assertEquals("authorization.denied.cvs.response.no.matching.service.key", Answers.plainReason("[authorization.denied.cvs.response.no.matching.service.key]"))
        for (s in listOf(null, "", "customer 12345", "a@b.example", "x".repeat(200))) assertEquals(null, Answers.plainReason(s))
    }

    @Test fun answersOfTheCarAreNotRepeated() {
        assertEquals("no_answer", run(null).error)
        assertEquals("refused", run("300").error)
        assertEquals(2, used.size)
    }

    @Test fun commandIsNotSentTwiceWhenTheAnswerIsLost() {
        val r = run(RemoteFault(RemoteFault.ANSWER, "code 32109"), "0")
        assertEquals("no_answer", r.error)
        assertEquals("MQTT answer: code 32109", r.detail)
        assertEquals(1, used.size)
        assertTrue(run(RemoteFault("MQTT send", "code 32104"), "0").ok)
    }

    @Test fun aNightOfServerErrorsLeavesCodes() {
        // The refresh token answers with a server error every 5 minutes for 12 hours; each code works.
        var used = 0
        var fallbackAt = 0L
        for (now in 1_000_000L until 1_000_000L + 12 * 3600 step 300) {
            if (CodeBudget(used, fallbackAt, 0, now).allowsFallback(background = true)) { used++; fallbackAt = now }
        }
        assertEquals(4, used)
        // The user still gets one, but not two in a row.
        val now = fallbackAt + CodeBudget.PAUSE
        assertTrue(CodeBudget(used, fallbackAt, 0, now).allowsFallback(background = false))
        assertFalse(CodeBudget(used, now, 0, now + 60).allowsFallback(background = false))
    }

    @Test fun noFurtherCodeRightAfterAUselessOne() {
        assertFalse(CodeBudget(1, 0, failedAt = 5_000, now = 5_060).allowsCode())
        assertFalse(CodeBudget(1, 0, failedAt = 5_000, now = 5_060).allowsFallback(background = false))
        assertTrue(CodeBudget(1, 0, failedAt = 5_000, now = 5_000 + CodeBudget.PAUSE).allowsCode())
    }

    @Test fun reasonNamesStepAndCodeOnly() {
        val lost = MqttException(MqttException.REASON_CODE_CONNECTION_LOST.toInt(), EOFException("secret"))
        assertEquals("code 32109 · EOFException", RemoteFault.reason(lost))
        assertEquals("code 5", RemoteFault.reason(MqttException(5)))
        assertEquals("closed", RemoteFault.reason(null))
        val e = assertThrows(RemoteFault::class.java) { remoteStep("sign-in") { throw UnknownHostException("host.example") } }
        assertEquals("sign-in: UnknownHostException", RemoteFault.describe(e))
    }
}
