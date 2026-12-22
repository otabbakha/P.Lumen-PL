package app.plumen.remote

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
    private var rejected = false
    private val notes = mutableListOf<ReportStep>()

    /** [answers]: per request a return code, null for no answer, or an exception. */
    private fun run(vararg answers: Any?, fresh: Boolean = false, mayRenew: Boolean = true): CommandResult = runBlocking {
        val left = answers.toMutableList()
        CommandExchange(
            token = { force -> forced += force; if (force) RemoteToken("new", true) else RemoteToken("old", fresh) },
            request = { t -> used += t; when (val a = left.removeAt(0)) { is Exception -> throw a; else -> a as String? } },
            close = { closed++ },
            markRejected = { rejected = true },
            mayRenew = { mayRenew },
            note = { s, _ -> notes += s },
        ).run()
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
        assertEquals("rejected", run("400", "400").error)
        assertTrue(rejected)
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
