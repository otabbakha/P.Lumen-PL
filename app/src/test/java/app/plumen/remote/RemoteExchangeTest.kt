package app.plumen.remote

import app.plumen.core.AppJson
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigInteger

/**
 * An activation and two one-time codes, recorded on 22 December 2026 with the authenticator of the
 * Home Assistant integration against a made-up server (no real account, keys or codes). Given the
 * same answers and the same random numbers, every request has to be the same here. The codes are not
 * that client's: it puts the encrypted secret into them. They were calculated separately from what
 * the server knows, with the decrypted secret (docs/remote-protocol.md, 3.4).
 */
class RemoteExchangeTest {
    private val rec = AppJson.parseToJsonElement(javaClass.getResource("/remote/exchange.json")!!.readText()).jsonObject
    private fun JsonObject.text(k: String) = getValue(k).jsonPrimitive.content
    private fun list(k: String) = rec.getValue(k).jsonArray.map { it.jsonPrimitive.content }

    /** What the server reads with its private key ([key]: modulus and private exponent). */
    private fun open(hex: String, key: String): ByteArray {
        val (n, d) = list(key).map { BigInteger(it, 16) }
        return Crypto.oaepDecode(Crypto.toFixed(BigInteger(hex, 16).modPow(d, n), 128))
    }

    @Test fun sameRequestsAsAnotherClientAndCodesOfTheServer() {
        val steps: JsonArray = rec.getValue("steps").jsonArray
        var at = 0
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val step = steps[at++].jsonObject
            val url = chain.request().url
            val sent = url.queryParameterNames.associateWith { k ->
                val v = url.queryParameter(k).orEmpty()
                when (k) {
                    "Kma" -> Crypto.hex(open(v, "kiw"))
                    "pin" -> String(open(v, "kiw"))
                    "ms_val0" -> Crypto.hex(open(v, "ms"))
                    else -> v
                }
            }
            assertEquals("request $at", step.getValue("request").jsonObject.mapValues { it.value.jsonPrimitive.content }.toSortedMap(), sent.toSortedMap())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(step.text("answer").toResponseBody()).build()
        }.build()
        val random = list("random").map { Crypto.unhex(it) }.toMutableList()
        val authenticator = Authenticator(http) { n -> random.removeAt(0).also { assertEquals(n, it.size) } }
        val codes = runBlocking {
            var st = authenticator.activate(rec.text("sms"), rec.text("pin"))
            assertEquals("Kfact is kept", 256, st.kfact.length)
            List(2) {
                // Kept on the phone in between, as in the app.
                st = AppJson.decodeFromString(AuthenticatorState.serializer(), AppJson.encodeToString(AuthenticatorState.serializer(), st))
                authenticator.nextCode(st).also { st = it.state }.code
            }
        }
        assertEquals(list("codes"), codes)
        assertEquals(steps.size, at)
    }
}
