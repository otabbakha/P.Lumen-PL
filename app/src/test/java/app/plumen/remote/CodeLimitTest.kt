package app.plumen.remote

import android.app.Application
import android.content.Context
import app.plumen.api.StellantisApi
import app.plumen.api.StellantisAuth
import app.plumen.data.SecureStore
import app.plumen.data.Settings
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CodeLimitTest {
    /** Without a one-time code left, a new set-up must not touch an access that still works. Any request would fail the test. */
    @Test fun noCodeLeftKeepsTheSetUp() {
        val ctx = RuntimeEnvironment.getApplication()
        val store = SecureStore(ctx.getSharedPreferences("test", Context.MODE_PRIVATE))
        val http = OkHttpClient.Builder().addInterceptor { throw AssertionError("request") }.build()
        val auth = StellantisAuth(Settings(ctx), store)
        val remote = RemoteControl(auth, StellantisApi(auth), store, http)
        store.put(SecureStore.OTP_STATE, "state"); store.put(SecureStore.MQTT, "tokens"); store.put(SecureStore.CUSTOMER_ID, "customer")
        store.putLong(SecureStore.OTP_DAY, java.time.LocalDate.now().toEpochDay()); store.putLong(SecureStore.OTP_COUNT, 6)
        assertThrows(CodeLimitException::class.java) { runBlocking { remote.activate("123456", "0000") } }
        assertThrows(CodeLimitException::class.java) { runBlocking { remote.requestSms() } }
        assertEquals("state", store.get(SecureStore.OTP_STATE)); assertEquals("tokens", store.get(SecureStore.MQTT))
    }

    /** Up to 0.3.8-beta.11 two refusals of one command switched remote control off. */
    @Test fun refusedCommandOfOldVersionsIsNoFault() {
        fun report(cmd: Command?, detail: String?) = CommandReport(cmd, 1, CommandProblem.SETUP, listOf(StepAt(ReportStep.SENT, 1), StepAt(ReportStep.REFUSED, 2, detail)))
        assertTrue(report(Command.LIGHTS, "code 400").onlyThisCommand)
        assertFalse(report(null, "code 400").onlyThisCommand)
        assertFalse(report(Command.LIGHTS, "one-time sign-in: HTTP 400 · invalid_grant").onlyThisCommand)
        assertFalse(report(Command.LIGHTS, null).onlyThisCommand)
    }

    @Test fun interimAnswersOfOldVersionsAreNoFault() {
        fun report(detail: String) = CommandReport(Command.WAKE, 1, CommandProblem.REFUSED, listOf(StepAt(ReportStep.SENT, 1), StepAt(ReportStep.REFUSED, 2, detail)))
        for (c in 900..903) assertTrue(report("code $c").onlyInterim)
        assertFalse(report("code 300").onlyInterim); assertFalse(report("HTTP 400 · invalid_grant").onlyInterim)
    }
}
