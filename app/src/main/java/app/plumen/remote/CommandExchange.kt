/*
 * Implemented from docs/remote-protocol.md (clean-room).
 * Copyright (c) 2026 Omar Tabbakha. Licensed under the GNU GPL v3 (see LICENSE).
 */
package app.plumen.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.withTimeoutOrNull
import org.eclipse.paho.client.mqttv3.MqttException
import java.io.IOException

/**
 * A command that got stuck on the way to Stellantis: at which [step], and the technical
 * [reason]. The step is not called "token" or "code": Redact would remove what follows it.
 */
internal class RemoteFault(val step: String, val reason: String, cause: Throwable? = null) : IOException("$step: $reason", cause) {
    companion object {
        /** The connection was lost after the command had been sent. */
        const val ANSWER = "MQTT answer"

        /** Class names and numbers only: messages of other libraries could quote an address or a token. */
        fun reason(e: Throwable?): String {
            val chain = generateSequence(e) { it.cause }.take(6).toList()
            val code = chain.filterIsInstance<MqttException>().firstOrNull()?.reasonCode
            val root = chain.lastOrNull { it !is MqttException }?.javaClass?.simpleName
            // The first try without a client id was refused as well (see openMqtt).
            val before = chain.filterIsInstance<MqttException>().firstOrNull()?.suppressed?.filterIsInstance<MqttException>()?.firstOrNull()?.reasonCode
            return listOfNotNull(code?.takeIf { it != 0 }?.let { "code $it" }, root, before?.let { "without id $it" }).joinToString(" · ").ifEmpty { "closed" }
        }

        fun describe(e: Throwable): String = if (e is RemoteFault) "${e.step}: ${e.reason}" else reason(e)
    }
}

/** Runs [block] and names the [step] when the connection fails in it. */
internal inline fun <T> remoteStep(step: String, block: () -> T): T = try {
    block()
} catch (e: RemoteFault) {
    throw e
} catch (e: IOException) {
    throw RemoteFault(step, RemoteFault.reason(e), e)
} catch (e: MqttException) {
    throw RemoteFault(step, RemoteFault.reason(e), e)
}

/** How long to wait for the answer to a command; [totalMs] holds however many steps are reported. */
internal data class AnswerWait(val firstMs: Long, val stepMs: Long, val totalMs: Long, val lateMs: Long = 60_000L) {
    companion object {
        /** The final answer can come two minutes after the last step. */
        val USER = AnswerWait(60_000L, 150_000L, 240_000L)
        /** The charge guard looks at the car itself afterwards, and its job may only run for ten minutes. */
        val BACKGROUND = AnswerWait(60_000L, 75_000L, 75_000L)
    }
}

internal object Answers {
    /** Steps on the way, never the outcome: accepted, waking the car, checking, passed on to the car. */
    val INTERIM = setOf("900", "901", "902", "903")
    /** A refusal that only says that the car did not answer in time. */
    const val TIMED_OUT = "timeout"
    /** "400" with the reason that the car's connected services do not include this function. The access itself is fine. */
    const val NOT_INCLUDED = "not_included"

    /** What Stellantis gives as the reason, for the details; left out when it could hold a number or anything personal. */
    fun plainReason(reason: String?): String? = reason?.trim('[', ']', ' ')?.takeIf { Regex("[A-Za-z_. -]{3,120}").matches(it) }

    /** The code to go on with: [reason] tells a "refusal" for lack of an answer from a real one, and a missing function from a refused access. */
    fun code(code: String, reason: String?): String = when {
        reason == null -> code
        code == "300" && Regex("time[ds_. -]*out", RegexOption.IGNORE_CASE).containsMatchIn(reason) -> TIMED_OUT
        code == "400" && reason.contains("no.matching.service.key", ignoreCase = true) -> NOT_INCLUDED
        else -> code
    }

    /**
     * The final code; the last step if only steps came ([INTERIM]); null when the car or Stellantis
     * did not answer in time.
     */
    suspend fun final(inbox: ReceiveChannel<String>, wait: AnswerWait, onStep: (String) -> Unit): String? {
        var step: String? = null
        var stepAt = 0L
        val last = withTimeoutOrNull(wait.totalMs) {
            while (true) {
                val code = try {
                    withTimeoutOrNull(if (step == null) wait.firstMs else wait.stepMs) { inbox.receive() }
                } catch (e: RemoteFault) {
                    // The connection is gone, but the command is on its way: only the car can tell now.
                    if (step == null) throw e
                    null
                } ?: break
                if (code !in INTERIM) return@withTimeoutOrNull code
                step = code
                stepAt = System.nanoTime()
                onStep(code)
            }
            null
        } ?: return step
        // A car without the function says so at once; so late, it is Stellantis that stopped waiting.
        val late = step != null && (System.nanoTime() - stepAt) / 1_000_000 >= wait.lateMs
        return last.takeUnless { it == TIMED_OUT || it == "300" && late }
    }
}

/**
 * Sends one command and decides what to try again (spec section 5). The broker closes the connection
 * without a word when it does not take the token, so a failed connection gets a new token as well.
 */
internal class CommandExchange(
    private val token: suspend (force: Boolean) -> RemoteToken,
    private val request: suspend (token: String) -> String?,
    private val close: () -> Unit,
    private val mayRenew: () -> Boolean,
    private val note: (ReportStep, String?) -> Unit = { _, _ -> },
) {
    suspend fun run(): CommandResult {
        var current = token(false)
        var tokenRetried = false
        var transportRetried = false
        // At most: first try, one retry after a failed connection and one after a refused token.
        while (true) {
            val code = try {
                request(current.value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                close()
                // The car may have got it already: sending again could sound the horn twice.
                if (e is RemoteFault && e.step == RemoteFault.ANSWER) return CommandResult(false, error = "no_answer", detail = RemoteFault.describe(e))
                if (transportRetried) throw if (e is IOException) e else IOException(e)
                transportRetried = true
                val why = RemoteFault.describe(e)
                note(if (CommandProblem.isSignInRefused(why)) ReportStep.REFUSED else ReportStep.NO_CONNECTION, why)
                val renew = !current.fresh && mayRenew()
                note(ReportStep.RETRY, if (renew) "new access" else "same access")
                if (renew) current = token(true)
                continue
            }
            when (code) {
                null -> return CommandResult(false, error = "no_answer")
                "0" -> return CommandResult(true, code)
                in Answers.INTERIM -> return CommandResult(false, code, CommandResult.UNDERWAY)
                Answers.NOT_INCLUDED -> return CommandResult(false, "400", Answers.NOT_INCLUDED)
                "400" -> {
                    // An access that was issued just now and still gets this answer is not the problem: only this command
                    // was refused. Whether the access itself is refused shows when a new one is asked for (TokenProvider).
                    if (tokenRetried || !mayRenew()) return CommandResult(false, code, "refused")
                    tokenRetried = true
                    note(ReportStep.REFUSED, "code 400")
                    note(ReportStep.RETRY, null)
                    current = token(true)
                }
                else -> return CommandResult(false, code, RemoteControl.errorFor(code))
            }
        }
    }
}
