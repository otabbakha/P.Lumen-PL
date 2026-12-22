package app.plumen.remote

import kotlinx.coroutines.runBlocking
import org.eclipse.paho.client.mqttv3.MqttException
import org.junit.Assert.assertEquals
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

    /** [answers]: per request a return code, null for no answer, or an exception. */
    private fun run(vararg answers: Any?, fresh: Boolean = false, mayRenew: Boolean = true): CommandResult = runBlocking {
        val left = answers.toMutableList()
        CommandExchange(
            token = { force -> forced += force; if (force) RemoteToken("new", true) else RemoteToken("old", fresh) },
            request = { t -> used += t; when (val a = left.removeAt(0)) { is Exception -> throw a; else -> a as String? } },
            close = { closed++ },
            markRejected = { rejected = true },
            mayRenew = { mayRenew },
        ).run()
    }

    @Test fun oneTryWhenItWorks() {
        assertTrue(run("0").ok)
        assertEquals(listOf("old"), used)
    }

    @Test fun failedConnectionGetsANewToken() {
        assertTrue(run(IOException("closed"), "0").ok)
        assertEquals(listOf("old", "new"), used)
        assertEquals(1, closed)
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

    @Test fun reasonNamesStepAndCodeOnly() {
        val lost = MqttException(MqttException.REASON_CODE_CONNECTION_LOST.toInt(), EOFException("secret"))
        assertEquals("code 32109 · EOFException", RemoteFault.reason(lost))
        assertEquals("code 5", RemoteFault.reason(MqttException(5)))
        assertEquals("closed", RemoteFault.reason(null))
        val e = assertThrows(RemoteFault::class.java) { remoteStep("token") { throw UnknownHostException("host.example") } }
        assertEquals("token: UnknownHostException", RemoteFault.describe(e))
    }
}
