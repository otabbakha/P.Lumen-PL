/*
 * Implemented from docs/remote-protocol.md (clean-room).
 * Copyright (c) 2026 Omar Tabbakha. Licensed under the GNU GPL v3 (see LICENSE).
 */
package app.plumen.remote

import kotlinx.coroutines.CancellationException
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

/**
 * Sends one command and decides what to try again (spec section 5). The broker closes the connection
 * without a word when it does not take the token, so a failed connection gets a new token as well.
 */
internal class CommandExchange(
    private val token: suspend (force: Boolean) -> RemoteToken,
    private val request: suspend (token: String) -> String?,
    private val close: () -> Unit,
    private val markRejected: () -> Unit,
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
                "400" -> {
                    if (tokenRetried) {
                        markRejected()
                        return CommandResult(false, code, "rejected")
                    }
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
