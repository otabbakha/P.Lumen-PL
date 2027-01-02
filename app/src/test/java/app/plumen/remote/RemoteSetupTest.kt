package app.plumen.remote

import app.plumen.R
import app.plumen.core.AppJson
import app.plumen.remote.AuthenticatorRejectedException.Reason
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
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

    /** Connected, but not allowed to listen: with no remote service in the car's rights the sentence about the services comes, and no new SMS is asked for. */
    @Test fun aCarWithoutRemoteServicesSaysSo() {
        val r = CommandResult(false, error = "network", detail = "MQTT subscribe: code 128")
        assertTrue(CommandProblem.isListeningRefused(r.detail)); assertFalse(CommandProblem.isListeningRefused("MQTT subscribe: code 1280")); assertFalse(CommandProblem.isListeningRefused(null))
        assertEquals("rights unknown", CommandProblem.CONNECTION, CommandProblem.of(r))
        assertEquals(CommandProblem.SERVICES, CommandProblem.of(r.copy(noServices = true)))
        val check = CommandReport(null, 1, CommandProblem.SERVICES, emptyList(), "Peugeot")
        assertEquals(R.string.sms_no_remote, check.explain); assertEquals(R.string.sms_no_remote, check.afterSetup)
        assertFalse(check.setupAtFault); assertTrue(check.remoteDown); assertTrue("the buttons stay", check.problem.canRetry)
        assertEquals(R.string.sms_no_remote, check.copy(command = Command.WAKE).explain)
    }

    /** The reason of a refused one-time code reaches the details and survives copying, without the answer's free text. */
    @Test fun aRefusedCodeSaysWhy() {
        assertEquals("HTTP 400 · invalid_grant", refusal(400, "invalid_grant"))
        assertEquals("HTTP 403 · 40300", refusal(403, "40300"))
        assertEquals("HTTP 400", refusal(400, "Code abc123 is wrong")); assertEquals("HTTP 400", refusal(400, null))
        val why = "one-time sign-in: " + refusal(400, "invalid_grant")
        assertEquals(why, app.plumen.domain.Redact.text(why))
        assertEquals("one-time access: NOK:ACCESS", app.plumen.domain.Redact.text("one-time access: NOK:ACCESS"))
        assertEquals(CommandProblem.SETUP, CommandProblem.of(CommandResult(false, error = "rejected", detail = why)))
    }

    @Test fun aRefusedCodeSaysHowItWasMade() {
        val why = codeRefusal(refusal(400, "invalid_grant", "grant is invalid"), "2 rounds (dK1+J, dK1)", 3, renewed = true)
        assertEquals("one-time sign-in: HTTP 400 · invalid_grant · grant is invalid · 2 rounds (dK1+J, dK1) · try 3 of 6 today · account sign-in renewed", why)
        assertEquals(why, app.plumen.domain.Redact.text(why))
        // Text that is not known stays out.
        assertEquals("HTTP 400 · invalid_grant", refusal(400, "invalid_grant", "password sql9it0b is wrong"))
        val token = codeRefusal(refusal(401, "invalid_token"), "1 round (dK1)", 1, renewed = false)
        assertEquals(token, app.plumen.domain.Redact.text(token))
    }

    /** An authenticator server that gives the answers of [finals] one after another. */
    private fun authenticator(vararg finals: String): Authenticator {
        val left = finals.toMutableList()
        return Authenticator(okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
            val action = chain.request().url.queryParameter("action")
            val inner = if (action == "ActionSetup") "<challenge>c</challenge>" else left.removeAt(0)
            okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
                .body("<?xml version=\"1.0\"?><$action><err>OK</err>$inner</$action>".toResponseBody()).build()
        }.build())
    }

    private val state = AuthenticatorState.create("1234").copy(kma = "00112233445566778899aabbccddeeff", k1 = "c81e728d9d4c2f636f067f89cc14862c", secVal = "0f1e2d3c4b5a69788796a5b4c3d2e1f0")
    private fun made(vararg finals: String) = kotlinx.coroutines.runBlocking { authenticator(*finals).nextCode(state) }

    @Test fun aSecondRoundCountsAndAnUnfinishedCodeIsNotUsed() {
        val one = made("<defi>007</defi><format>8LC</format>")
        assertEquals("iu6bztla", one.code); assertEquals("1 round (no new key) · defi above zero · format 8LC · 8 characters", one.note)
        // The first answer asks for another round; only the second challenge counts, with the state after both.
        val two = made("<defi>1</defi><J>x</J><dK1>a</dK1>", "<defi>2</defi><dK1>b</dK1>")
        val k1 = Crypto.nextK1(Crypto.nextK1(state.k1, "a"), "b")
        assertEquals(Crypto.otpCode(k1, 2, "863491093846e80d0e491742a58f3f18", "8LC"), two.code); assertEquals(k1, two.state.k1)
        assertEquals("2 rounds (dK1+J, dK1) · defi above zero · format missing · 8 characters", two.note)
        assertNull(made("<defi>1</defi><J>x</J>", "<defi>2</defi><J>x</J>").code)
    }

    @Test fun theFormatAndAMissingChallengeAreFollowed() {
        assertEquals("03272728", made("<defi>7</defi><format>8C</format>").code)
        // No challenge counts as 0 and then the stored form of the secret is used.
        val none = made("<format>8LC</format>")
        assertEquals(Crypto.otpCode(state.k1, 0, state.secVal, "8LC"), none.code); assertTrue(none.note, "defi missing" in none.note)
        // A new secret offered along with the challenge is only noted.
        val offer = made("<defi>7</defi><format>8LC</format><ms_n>1</ms_n>")
        assertEquals("iu6bztla", offer.code); assertEquals("1 round (no new key) · defi above zero · format 8LC · 8 characters · new secret offered (key sent: no, stored: no)", offer.note)
        assertEquals(offer.note, app.plumen.domain.Redact.text(offer.note))
        // An unknown format gives no code, and its text is not repeated.
        val other = made("<defi>7</defi><format>secret9</format>")
        assertNull(other.code); assertEquals("1 round (no new key) · defi above zero · format other · not sent", other.note)
        assertEquals(other.note, app.plumen.domain.Redact.text(other.note))
    }

    /** The recorded activation, but the server says [change] instead of naming one secret to register. */
    private fun activation(change: String) {
        val rec = AppJson.parseToJsonElement(javaClass.getResource("/remote/exchange.json")!!.readText()).jsonObject
        val answers = rec.getValue("steps").jsonArray.take(2).map { it.jsonObject.getValue("answer").jsonPrimitive.content }.toMutableList()
        assertTrue(answers[1].contains("<ms_n>1</ms_n>"))
        answers[1] = answers[1].replace("<ms_n>1</ms_n>", change)
        val http = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
            okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK").body(answers.removeAt(0).toResponseBody()).build()
        }.build()
        val random = rec.getValue("random").jsonArray.map { Crypto.unhex(it.jsonPrimitive.content) }.toMutableList()
        kotlinx.coroutines.runBlocking {
            Authenticator(http) { random.removeAt(0) }.activate(rec.getValue("sms").jsonPrimitive.content, rec.getValue("pin").jsonPrimitive.content)
        }
    }

    @Test fun anActivationWithoutASecretFails() {
        for (change in listOf("<ms_n>0</ms_n>", "")) {
            val e = assertThrows(AuthenticatorRejectedException::class.java) { activation(change) }
            assertEquals("no secret registered", e.message)
        }
    }

    @Test fun anIncompleteSetupIsNamedWithoutItsValues() {
        val fresh = AuthenticatorState.create("1234")
        assertEquals(listOf("id", "K0", "K1", "secret", "secret id"), fresh.missing)
        val full = fresh.copy(id = "7", k0 = "ab".repeat(16), k1 = "cd".repeat(16), secVal = "ef".repeat(16), sId = "9")
        assertEquals("complete (K0 32, K1 32, secret 32)", full.summary)
        assertEquals("missing secret (K0 32, K1 32, secret 0)", full.copy(secVal = "").summary)
    }

    @Test fun theAccessIsRenewedBeforeItRunsOut() {
        val issued = 1_000_000L
        val c = TokenCache("a", issued + 780, "r", issued + TokenProvider.REFRESH_LIFETIME)
        assertFalse(c.renewalDue(issued + 7 * 3600)); assertTrue(c.renewalDue(issued + 8 * 3600)); assertTrue(c.renewalDue(issued + 30 * 3600))
        assertFalse(c.copy(refresh = null).renewalDue(issued + 9 * 3600)); assertFalse(c.renewalDue(c.refreshUntil))
    }

    /** Reports stored by older app versions still open. */
    @Test fun oldReportsCanBeRead() {
        val r = AppJson.decodeFromString(CommandReport.serializer(), """{"command":"WAKE","atMs":1,"problem":"SIGN_IN","steps":[{"step":"STARTED","atMs":1}]}""")
        assertEquals(Command.WAKE, r.command); assertEquals(R.string.why_sign_in, r.explain)
    }
}
