package app.plumen.remote

import androidx.annotation.StringRes

/** The three steps of a command that the card under the buttons shows. */
enum class CommandStep { SENT, ACCEPTED, DONE }

/** [WAITING]: nobody confirmed it in time, but the car may still do it. */
enum class StepState { NEXT, ACTIVE, OK, FAILED, WAITING }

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

    val unconfirmed: Boolean get() = error != null && report?.problem == CommandProblem.UNCONFIRMED

    /**
     * "Climate on" went out, but nothing came back from the car: it may run all the same, and the
     * round button offers "off" only once the car reports it. The card then has a button for that.
     */
    val offersClimateOff: Boolean get() =
        cmd == Command.CLIMATE_ON && error != null && (report?.problem == CommandProblem.UNCONFIRMED || report?.problem == CommandProblem.CAR)

    val notStarted: Boolean get() = error != null && report?.problem == CommandProblem.NOT_STARTED

    /** How many steps are confirmed. */
    val reached: Int get() = if (finished) CommandStep.entries.size else step.ordinal

    /**
     * What the card draws for a step while it catches up: [at] steps are green, and the next one only
     * starts once the line to it is [full]. Two confirmations at once then still show one after the other.
     */
    fun drawn(of: CommandStep, at: Int, full: Boolean): StepState = when {
        of.ordinal < at -> StepState.OK
        of.ordinal > at || !full -> StepState.NEXT
        at < reached -> StepState.ACTIVE
        else -> state(of)
    }

    fun state(of: CommandStep): StepState = when {
        finished || of < step -> StepState.OK
        of > step -> StepState.NEXT
        // The car has reported, but not yet what was asked for: that step is still open.
        error != null -> if (unconfirmed) { if (of == CommandStep.DONE) StepState.NEXT else StepState.WAITING } else StepState.FAILED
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
