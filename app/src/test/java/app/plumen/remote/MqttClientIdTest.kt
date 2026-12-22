package app.plumen.remote

import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.MqttCallback
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttException
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** Checks the real CONNECT packets against a small local broker. */
class MqttClientIdTest {
    private class Connect(val level: Int, val clean: Boolean, val id: String)

    /** Answers one connection after the other with [codes] and records what the client sent. */
    private class Broker(private vararg val codes: Int) : AutoCloseable {
        val seen = CopyOnWriteArrayList<Connect>()
        private val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        val uri = "tcp://127.0.0.1:${server.localPort}"

        init {
            thread(isDaemon = true) {
                runCatching {
                    for (code in codes) {
                        val s = server.accept()
                        val d = DataInputStream(s.getInputStream())
                        d.readUnsignedByte() // CONNECT
                        while (d.readUnsignedByte() and 0x80 != 0) Unit // remaining length
                        d.readUTF() // "MQTT"
                        val level = d.readUnsignedByte()
                        val flags = d.readUnsignedByte()
                        d.readUnsignedShort() // keep-alive
                        seen += Connect(level, flags and 0x02 != 0, d.readUTF())
                        s.getOutputStream().run { write(byteArrayOf(0x20, 2, 0, code.toByte())); flush() }
                        if (code != 0) s.close()
                    }
                }
            }
        }

        override fun close() = server.close()
    }

    private val options = MqttConnectOptions().apply {
        mqttVersion = MqttConnectOptions.MQTT_VERSION_3_1_1
        isCleanSession = true
        connectionTimeout = 5
        userName = "user"
        password = "secret".toCharArray()
    }

    private val callback = object : MqttCallback {
        override fun connectionLost(cause: Throwable?) {}
        override fun messageArrived(topic: String?, message: MqttMessage?) {}
        override fun deliveryComplete(token: IMqttDeliveryToken?) {}
    }

    @Test
    fun connectsWithoutAClientId() = Broker(0).use { b ->
        val c = openMqtt(b.uri, options, callback)
        assertTrue(c.isConnected)
        assertEquals(listOf(""), b.seen.map { it.id })
        assertEquals(4, b.seen[0].level)
        assertTrue(b.seen[0].clean)
        c.disconnectForcibly(0, 100)
    }

    /**
     * The whole first packet, byte for byte. The expected one was recorded from paho-mqtt for Python 2.1.0
     * with the settings of psa_car_controller and the Home Assistant integration, on 22 December 2026.
     */
    @Test
    fun sendsTheSameBytesAsOtherClients() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            thread(isDaemon = true) { runCatching { openMqtt("tcp://127.0.0.1:${server.localPort}", mqttOptions("secret"), callback) } }
            val expected = "102c00044d51545404c2007800000016494d415f4f415554485f4143434553535f544f4b454e0006736563726574"
            server.accept().use { s ->
                s.soTimeout = 5000
                val got = ByteArray(expected.length / 2)
                DataInputStream(s.getInputStream()).readFully(got)
                assertEquals(expected, Crypto.hex(got))
            }
        }
    }

    @Test
    fun namesARandomIdOnlyAfterCode2() = Broker(2, 0).use { b ->
        val c = openMqtt(b.uri, options, callback)
        assertTrue(c.isConnected)
        assertEquals(2, b.seen.size)
        assertEquals("", b.seen[0].id)
        assertTrue(b.seen[1].id.matches(Regex("[0-9A-Za-z]{22}")))
        c.disconnectForcibly(0, 100)
    }

    @Test
    fun reportsCode2WhenBothAreRefused() = Broker(2, 2).use { b ->
        val e = assertThrows(MqttException::class.java) { openMqtt(b.uri, options, callback) }
        assertEquals("code 2 · without id 2", RemoteFault.reason(e))
        assertTrue(CommandProblem.isSignInRefused("MQTT connect: " + RemoteFault.reason(e)))
        assertEquals(2, b.seen.size)
    }

    @Test
    fun doesNotTryAnotherIdWhenThePasswordIsRefused() = Broker(4, 0).use { b ->
        val e = assertThrows(MqttException::class.java) { openMqtt(b.uri, options, callback) }
        assertEquals("code 4", RemoteFault.reason(e))
        assertEquals(1, b.seen.size)
    }
}
