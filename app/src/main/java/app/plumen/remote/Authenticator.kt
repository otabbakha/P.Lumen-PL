/*
 * Implemented from docs/remote-protocol.md (clean-room).
 * Copyright (c) 2026 Omar Tabbakha. Licensed under the GNU GPL v3 (see LICENSE).
 */
package app.plumen.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.w3c.dom.Element
import java.io.IOException
import javax.xml.parsers.DocumentBuilderFactory

/** Persistent state of the software authenticator (spec section 2, step 4). */
@Serializable
data class AuthenticatorState(
    val deviceId: String,
    val alea: String,
    val serial: String,
    /** Local AES-128 key as 32 hex characters. */
    val kma: String,
    val pin: String,
    val id: String = "",
    val lastsync: String = "0",
    val k0: String = "",
    val k1: String = "",
    val sId: String = "[]",
    val secVal: String = "",
    /** "synchro" once a secret was registered, otherwise empty. */
    val action: String = "",
    val challenge: String = "",
    /** The server's signing key (a modulus, not secret), needed to register a new secret later; empty for older set-ups. */
    val kfact: String = "",
) {
    internal val localKey: ByteArray get() = Crypto.unhex(kma)

    /**
     * The secret as it goes into a code: decrypted when the challenge number is above 0, otherwise
     * as it is stored (encrypted with the local key).
     */
    internal fun secretFor(defi: Long): String =
        if (defi > 0) Crypto.hex(Crypto.aesDecrypt(localKey, Crypto.unhex(secVal))) else secVal

    /** Parts of the set-up that the server did not deliver. Names only. */
    val missing: List<String>
        get() = listOfNotNull(
            "id".takeIf { id.isEmpty() },
            "K0".takeIf { k0.isEmpty() },
            "K1".takeIf { k1.isEmpty() },
            "secret".takeIf { secVal.isEmpty() },
            "secret id".takeIf { sId.isEmpty() || sId == "[]" },
        )

    /** For the problem report: whether everything is there and how long the keys are, never a value. */
    val summary: String
        get() = (if (missing.isEmpty()) "complete" else "missing " + missing.joinToString()) + " (K0 ${k0.length}, K1 ${k1.length}, secret ${secVal.length})"

    companion object {
        fun create(pin: String, random: (Int) -> ByteArray = Crypto::randomBytes): AuthenticatorState {
            val deviceId = Crypto.hex(random(8))
            val alea = Crypto.hex(random(16))
            val serial = "$deviceId/_/$alea"
            return AuthenticatorState(deviceId, alea, serial, Crypto.localKeyHex(pin, serial), pin)
        }
    }
}

/** The authenticator server answered with an error: the enrolment is no longer valid. */
class AuthenticatorRejectedException(message: String, val reason: Reason = Reason.OTHER, val code: String? = null) : Exception(message) {
    /** WRONG: SMS code or PIN; BLOCKED: too many wrong PINs; LOCKED: too many devices or activations for the account.
     * BLOCKED and LOCKED are what other projects read from these codes; Stellantis does not document them. */
    enum class Reason { WRONG, BLOCKED, LOCKED, OTHER }

    companion object {
        /** From the `err` value of an answer, such as "NOK:ACCESS". Only plain codes are kept, never anything the user typed. */
        fun of(err: String?): AuthenticatorRejectedException {
            val reason = when {
                err == null -> Reason.OTHER
                "MAXNBTOOLS" in err || "FORBIDDEN" in err -> Reason.LOCKED
                "BLOCKED" in err -> Reason.BLOCKED
                "ACCESS" in err -> Reason.WRONG
                else -> Reason.OTHER
            }
            val plain = err?.takeIf { Regex("[A-Z_:]{2,40}").matches(it) }
            return AuthenticatorRejectedException("authenticator error ${plain ?: "unknown"}", reason, plain)
        }
    }
}

/** The challenge number of an answer. Missing, empty or unreadable counts as 0; [kind] says which, never the number. */
internal class Challenge private constructor(val number: Long, val kind: String) {
    companion object {
        fun of(text: String?): Challenge {
            val t = text?.trim().orEmpty()
            val n = t.toIntOrNull()?.toLong()
            return when {
                t.isEmpty() -> Challenge(0, "missing")
                n == null -> Challenge(0, "unreadable")
                n == 0L -> Challenge(0, "zero")
                n < 0 -> Challenge(n, "below zero")
                else -> Challenge(n, "above zero")
            }
        }
    }
}

/**
 * What came out of making a one-time code. [code] is null when the server left it unfinished; such a
 * code would only be refused. [note] says how it went, without anything secret.
 */
class OneTimeCode(val code: String?, val state: AuthenticatorState, val note: String)

/** Parsed XML answer: root element name and first-occurrence key/value pairs. */
internal class IwAnswer(val root: String, val values: Map<String, String>) {
    operator fun get(key: String): String? = values[key]
    fun nonEmpty(key: String): String? = values[key]?.takeIf { it.isNotEmpty() }
    fun has(key: String) = values.containsKey(key)
}

/**
 * Software authenticator of the inWebo type (spec section 3): activation and one-time codes.
 * All network work runs on [Dispatchers.IO].
 */
class Authenticator(private val http: OkHttpClient, private val random: (Int) -> ByteArray = Crypto::randomBytes) {

    /** Runs the activation exchange (3.3) and returns the enrolled state. */
    suspend fun activate(sms: String, pin: String): AuthenticatorState = withContext(Dispatchers.IO) {
        var st = AuthenticatorState.create(pin, random)

        // 1. setup
        val setup = call(
            "ActionSetup",
            common(st, "activate") + listOf("action" to "ActionSetup", "code" to sms),
        )
        val kfactHex = setup.nonEmpty("Kfact") ?: throw AuthenticatorRejectedException("Kfact missing")
        val kfact = Crypto.modulus(kfactHex)
        val kiw = Crypto.modulus(Crypto.openWithPublicKey(setup.nonEmpty("Kiw") ?: throw AuthenticatorRejectedException("Kiw missing"), kfact))
        st = st.copy(challenge = "", kfact = kfactHex)

        // 2. finalize
        val fin = call(
            "ActionFinalize",
            common(st, "activate") + listOf(
                "action" to "ActionFinalize",
                "lang" to "fr",
                "ack" to "",
                "serial" to st.serial,
                "code" to sms,
                "Kma" to Crypto.hex(Crypto.encryptForServer(st.localKey, kiw)),
                "pin" to Crypto.hex(Crypto.encryptForServer(pin.toByteArray(Charsets.UTF_8), kiw)),
                "name" to DEVICE_NAME,
            ) + responses(st),
        )
        st = synchronise(st, fin)
        val msN = fin["ms_n"]
        // Without a registered secret the set-up would look fine and every code would be refused.
        if (msN.isNullOrEmpty() || msN == "0") throw AuthenticatorRejectedException("no secret registered")
        // Only one secret is known how to register. With more, every later code would be wrong.
        if (msN != "1") throw AuthenticatorRejectedException("more than one secret")

        // 3. register a secret
        st = st.copy(challenge = fin["challenge"].orEmpty(), action = SYNCHRO)
        val m = Crypto.modulus(Crypto.openWithPublicKey(fin.nonEmpty("ms_key") ?: throw AuthenticatorRejectedException("ms_key missing"), kfact))
        val rb = random(16)
        st = st.copy(secVal = Crypto.hex(Crypto.aesEncrypt(st.localKey, rb)), sId = fin["s_id"] ?: st.sId)
        val ms = call(
            "ActionFinalize",
            listOf(
                "action" to "ActionFinalize",
                "mode" to "ms",
                "ms_id0" to fin["ms_id"].orEmpty(),
                "ms_val0" to Crypto.hex(Crypto.encryptForServer(rb, m)),
                "macid" to MACID,
                "id" to st.id,
                "lastsync" to st.lastsync,
                "ms_n" to "1",
            ) + responses(st),
        )
        synchronise(st, ms).copy(challenge = "")
    }

    /**
     * Generates one one-time code (3.4). The caller must persist the updated state, also when
     * there is no code.
     */
    suspend fun nextCode(state: AuthenticatorState): OneTimeCode = withContext(Dispatchers.IO) {
        var st = state
        var defi = Challenge.of(null)
        var format = ""
        var offered = false
        var keySent = false
        var rounds = 0
        val got = mutableListOf<String>()
        var again = true
        while (again && rounds < 2) {
            rounds++
            val setup = call("ActionSetup", common(st, "otp") + listOf("action" to "ActionSetup", "sid" to st.sId))
            val key = setup.nonEmpty("Kfact")
            if (key != null) keySent = true
            st = st.copy(challenge = setup["challenge"].orEmpty(), kfact = key ?: st.kfact)
            val fin = call(
                "ActionFinalize",
                common(st, "otp") + listOf(
                    "action" to "ActionFinalize",
                    "lang" to "fr",
                    "ack" to "",
                    "keytype" to "0",
                    "sid" to st.sId,
                ) + responses(st),
            )
            st = synchronise(st, fin)
            defi = Challenge.of(fin["defi"])
            format = fin.nonEmpty("format") ?: ""
            if ((fin["ms_n"]?.trim()?.toIntOrNull() ?: 0) > 0) offered = true
            again = fin.has("J")
            got += KEY_FIELDS.filter { fin.nonEmpty(it) != null }.joinToString("+").ifEmpty { "no new key" }
        }
        val made = if (again) null else Crypto.otpCode(st.k1, defi.number, st.secretFor(defi.number), format.ifEmpty { Crypto.LETTERS })
        val note = listOfNotNull(
            (if (again) "not finished after $rounds rounds" else if (rounds == 1) "1 round" else "$rounds rounds") + " (" + got.joinToString(", ") + ")",
            "defi ${defi.kind}",
            "format " + when (format) { "" -> "missing"; Crypto.LETTERS, Crypto.DIGITS -> format; else -> "other" },
            made?.let { "${it.length} characters" } ?: "not sent",
            // Not followed yet: whether the server ever does this here is not known.
            if (offered) "new secret offered (key sent: ${if (keySent) "yes" else "no"}, stored: ${if (state.kfact.isEmpty()) "no" else "yes"})" else null,
        ).joinToString(" · ")
        OneTimeCode(made, st, note)
    }

    // ---------------------------------------------------------------- protocol helpers

    private fun common(st: AuthenticatorState, mode: String) = listOf(
        "mode" to mode,
        "id" to st.id,
        "lastsync" to st.lastsync,
        "version" to VERSION,
        "macid" to MACID,
    )

    private fun responses(st: AuthenticatorState) = listOf(
        "R0" to Crypto.r0(st.challenge, st.k0, st.serial),
        "R1" to Crypto.r1(st.challenge, st.k0, st.k1),
        "R2" to Crypto.r2(st.challenge, st.k0, st.pin, st.action == SYNCHRO),
    )

    private fun call(expectedRoot: String, params: List<Pair<String, String>>): IwAnswer {
        val url = ENDPOINT.toHttpUrl().newBuilder().apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        val req = Request.Builder().url(url).get().header("User-Agent", USER_AGENT).build()
        val body = http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("authenticator HTTP ${r.code}")
            r.body?.string().orEmpty()
        }
        val answer = parseAnswer(body)
        if (answer.root != expectedRoot) throw AuthenticatorRejectedException("unexpected answer ${answer.root}")
        val err = answer["err"]
        if (err != "OK") throw AuthenticatorRejectedException.of(err)
        return answer
    }

    internal companion object {
        const val ENDPOINT = "https://otp.mpsa.com/iwws/MAC"
        const val USER_AGENT = "Dalvik/2.1.0 (Linux; U; Android 8.0.0; Android SDK built for x86_64 Build/OSR1.180418.004)"
        const val VERSION = "Generator-1.0/0.2.11"
        const val MACID = "bb8e981582b0f31353108fb020bead1c"
        const val DEVICE_NAME = "Android SDK built for x86_64 / UNKNOWN"
        const val SYNCHRO = "synchro"
        /** Which of these an answer has is worth knowing when a code is refused; their values are secret. */
        val KEY_FIELDS = listOf("K0", "K1", "dK1", "J")

        /** Applies the "synchronising state" rules of 3.2. */
        fun synchronise(st: AuthenticatorState, a: IwAnswer): AuthenticatorState {
            var s = st
            a.nonEmpty("id")?.let { s = s.copy(id = it) }
            a.nonEmpty("K0")?.let { s = s.copy(k0 = Crypto.hex(Crypto.aesDecrypt(s.localKey, Crypto.unhex(it)))) }
            a.nonEmpty("K1")?.let { s = s.copy(k1 = Crypto.hex(Crypto.aesDecrypt(s.localKey, Crypto.unhex(it)))) }
            a.nonEmpty("dK1")?.let { s = s.copy(k1 = Crypto.nextK1(s.k1, it)) }
            if (a.nonEmpty("s_n") != null) a.nonEmpty("Tsync")?.let { s = s.copy(lastsync = it) }
            return s
        }

        /** Parses an authenticator answer with the JDK DOM parser. */
        fun parseAnswer(xml: String): IwAnswer {
            val f = DocumentBuilderFactory.newInstance()
            runCatching { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { f.setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { f.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            f.isNamespaceAware = false
            f.isExpandEntityReferences = false
            val doc = try {
                f.newDocumentBuilder().parse(org.xml.sax.InputSource(java.io.StringReader(xml.trim())))
            } catch (e: Exception) {
                throw IOException("authenticator answer is not XML", e)
            }
            val root = doc.documentElement
            val values = LinkedHashMap<String, String>()
            val children = root.childNodes
            for (i in 0 until children.length) {
                val n = children.item(i)
                if (n is Element && !values.containsKey(n.tagName)) values[n.tagName] = n.textContent.orEmpty().trim()
            }
            return IwAnswer(root.tagName, values)
        }
    }
}
