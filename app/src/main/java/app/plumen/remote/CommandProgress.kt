package app.plumen.remote

import androidx.annotation.StringRes

/** The three steps of a command that the card under the buttons shows. */
enum class CommandStep { SENT, ACCEPTED, DONE }

enum class StepState { NEXT, ACTIVE, OK, FAILED }

/**
 * A running or just finished command. [step] is the one that is under way: SENT until Stellantis
 * took the command, ACCEPTED until the car itself reports, DONE until its report shows the result.
 */
data class CommandProgress(
    val id: Long,
    val cmd: Command,
    /** A setting of the car (delayed charging), not one of the round buttons. */
    val setting: Boolean = false,
    val step: CommandStep = CommandStep.SENT,
    /** Running for [SLOW_SEC]: the car has to wake up first. */
    val slow: Boolean = false,
    val finished: Boolean = false,
    /** Why it failed; the card then stays until the next command. */
    @StringRes val error: Int? = null,
    /** How it came to that, for the details. */
    val report: CommandReport? = null,
) {
    val running: Boolean get() = !finished && error == null

    fun state(of: CommandStep): StepState = when {
        finished || of < step -> StepState.OK
        of > step -> StepState.NEXT
        error != null -> StepState.FAILED
        else -> StepState.ACTIVE
    }

    companion object {
        const val SLOW_SEC = 30L
        /** How long a finished command stays visible. */
        const val SHOW_DONE_SEC = 5L

        /** The step at which [r] failed: with an answer from the car (or none), Stellantis had taken it. */
        fun failedAt(r: CommandResult): CommandStep = if (r.code != null || r.error == "no_answer") {
            if (r.error == "rejected") CommandStep.SENT else CommandStep.ACCEPTED
        } else CommandStep.SENT
    }
}
