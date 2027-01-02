package app.plumen.remote

import androidx.annotation.StringRes
import app.plumen.R
import app.plumen.ui.label
import kotlinx.serialization.Serializable

/** What happened to a command, step by step. [failed] steps are shown in red. */
enum class ReportStep(@StringRes val text: Int, val failed: Boolean = false) {
    ACTIVATED(R.string.rep_activated),
    WAKING(R.string.rep_waking), FORWARDED(R.string.rep_forwarded), IN_PROGRESS(R.string.rep_in_progress),
    STARTED(R.string.rep_started), SENT(R.string.rep_sent), RETRY(R.string.rep_retry), ACCEPTED(R.string.rep_accepted),
    NO_CONNECTION(R.string.rep_no_connection, true), LOST(R.string.rep_lost, true), NO_ANSWER(R.string.rep_no_answer, true),
    CAR_ERROR(R.string.cmd_err_car, true), REFUSED(R.string.rep_refused, true), LIMIT(R.string.rep_limit, true),
    UNCONFIRMED(R.string.rep_unconfirmed, true),
    ;

    companion object {
        val TAKEN = setOf(ACCEPTED, WAKING, FORWARDED, IN_PROGRESS)

        /** The step behind an interim answer ([Answers.INTERIM]). */
        fun of(code: String): ReportStep = when (code) {
            "900" -> ACCEPTED
            "901" -> WAKING
            "903" -> FORWARDED
            else -> IN_PROGRESS
        }
    }
}

/** [detail]: technical reason (step, code or exception class), never personal data. */
@Serializable
data class StepAt(val step: ReportStep, val atMs: Long, val detail: String? = null)

/** Why a command failed: the sentence on the card and the paragraph in the details. */
enum class CommandProblem(@StringRes val text: Int, @StringRes val explain: Int) {
    OFFLINE(R.string.cmd_err_connection, R.string.why_offline),
    CONNECTION(R.string.cmd_err_connection, R.string.why_connection),
    SIGN_IN(R.string.cmd_err_sign_in, R.string.why_sign_in),
    CAR(R.string.cmd_no_answer, R.string.why_car),
    CAR_ERROR(R.string.cmd_err_car, R.string.why_car_error),
    REFUSED(R.string.cmd_err_refused, R.string.why_refused),
    SETUP(R.string.cmd_err_refused, R.string.why_setup),
    LIMIT(R.string.cmd_err_limit, R.string.why_limit),
    UNCONFIRMED(R.string.cmd_not_confirmed, R.string.why_unconfirmed),
    PRIVACY(R.string.cmd_err_privacy, R.string.why_privacy),
    BATTERY(R.string.cmd_err_battery, R.string.why_battery),
    QUOTA(R.string.cmd_err_quota, R.string.why_quota),
    RUNNING(R.string.cmd_err_running, R.string.why_running),
    TOO_OFTEN(R.string.cmd_err_too_often, R.string.why_too_often),
    /** The car reported afterwards, and the climate control is off. */
    NOT_STARTED(R.string.climate_not_started, R.string.climate_check),
    /** The text says where to look; it takes the name of the brand. */
    SERVICES(R.string.cmd_err_refused, R.string.sms_no_remote),
    ;

    /** False where trying again right away cannot help. */
    val canRetry: Boolean get() = this !in setOf(LIMIT, BATTERY, QUOTA, RUNNING, TOO_OFTEN)

    companion object {
        /** Null when it worked, or when there was nothing to send with (not set up, no vehicle). */
        fun of(r: CommandResult): CommandProblem? = when {
            r.ok -> null
            r.error == "not_ready" || r.error == "no_vehicle" -> null
            r.error == "limit" -> LIMIT
            r.noServices -> SERVICES
            r.underway -> UNCONFIRMED
            r.error == "rejected" -> SETUP
            r.error == "no_answer" -> CAR
            r.error == "vehicle_error" -> CAR_ERROR
            r.code != null -> byCode(r.code)
            r.detail?.contains("UnknownHostException") == true -> OFFLINE
            isSignInRefused(r.detail) -> SIGN_IN
            else -> CONNECTION
        }

        /** Answers whose meaning is known; not seen from the real server yet. Any other code is a plain refusal. */
        private fun byCode(code: String): CommandProblem = when (code) {
            "422" -> PRIVACY
            "423" -> BATTERY
            "501" -> QUOTA
            "502" -> RUNNING
            "503", "504", "505" -> TOO_OFTEN // horn, lights, wake-up
            else -> REFUSED
        }

        /** The broker answered and refused: 2 = client id, 4 = user name or password, 5 = not authorised. */
        private val SIGN_IN_REFUSED = Regex("^MQTT connect: code [245](?!\\d)")

        fun isSignInRefused(detail: String?): Boolean = detail != null && SIGN_IN_REFUSED.containsMatchIn(detail)

        /** Connected, but the server does not let the app listen for the answers. */
        fun isListeningRefused(detail: String?): Boolean = detail != null && LISTENING_REFUSED.containsMatchIn(detail)
        private val LISTENING_REFUSED = Regex("^MQTT subscribe: code 128(?!\\d)")

        /** The last line of the report for [r]. */
        fun lastStep(r: CommandResult): ReportStep? = when (of(r)) {
            null -> if (r.ok) ReportStep.ACCEPTED else null
            OFFLINE, CONNECTION -> ReportStep.NO_CONNECTION
            CAR -> if (r.detail != null) ReportStep.LOST else ReportStep.NO_ANSWER
            CAR_ERROR -> ReportStep.CAR_ERROR
            REFUSED, SETUP, SIGN_IN, PRIVACY, BATTERY, QUOTA, RUNNING, TOO_OFTEN, SERVICES -> ReportStep.REFUSED
            LIMIT -> ReportStep.LIMIT
            UNCONFIRMED, NOT_STARTED -> ReportStep.UNCONFIRMED
        }
    }
}

/**
 * A failed command, for its details. The last one is stored until a command works again.
 * [command] null: the connection check after the set-up, which sends nothing to the car.
 */
@Serializable
data class CommandReport(val command: Command?, val atMs: Long, val problem: CommandProblem, val steps: List<StepAt>, val brand: String = "",
    /** Why the climate control did not start, as the car said; and the level below which its battery can be the reason. */
    val climate: ClimateStart.Reason? = null, val lowLevel: Int? = null,
) {
    /** A later report shows the climate control on: it started after all, and this is no longer true. */
    fun overtaken(s: app.plumen.domain.VehicleStatus?): Boolean = command == Command.CLIMATE_ON && (problem == CommandProblem.NOT_STARTED || problem == CommandProblem.UNCONFIRMED) &&
        s != null && s.preconditioning && (s.updatedAt ?: 0) * 1000 > atMs

    /** Kept by an older version, which took an interim answer for a refusal. Nothing failed there. */
    val onlyInterim: Boolean get() = steps.lastOrNull()?.detail?.removePrefix("code ") in Answers.INTERIM

    /** Kept by an older version, which took the refusal of this one command for a refused access and switched remote control off. */
    val onlyThisCommand: Boolean get() = command != null && problem == CommandProblem.SETUP && steps.lastOrNull()?.detail == "code 400"

    /** Setting up again can help. For everything else it would only cost an SMS and one of the six codes of the day. */
    val setupAtFault: Boolean get() = command == null && problem != CommandProblem.SERVICES || problem == CommandProblem.SIGN_IN || problem == CommandProblem.SETUP

    /** Remote control itself does not work; otherwise only this one command failed. */
    val remoteDown: Boolean get() = setupAtFault || problem == CommandProblem.CONNECTION || problem == CommandProblem.SERVICES

    @get:StringRes val title: Int get() = command?.label ?: R.string.setup_check

    /** Goes into [explain] where the text has a place for it. */
    val explainArg: String get() = if (problem == CommandProblem.NOT_STARTED) lowLevel?.toString().orEmpty() else brand

    @get:StringRes val explain: Int get() = when {
        problem == CommandProblem.NOT_STARTED -> climate?.text ?: if (lowLevel != null) R.string.climate_check_level else R.string.climate_check
        command != null || problem == CommandProblem.LIMIT || problem == CommandProblem.SERVICES -> problem.explain
        problem == CommandProblem.SIGN_IN || problem == CommandProblem.SETUP -> R.string.why_check_refused
        else -> R.string.why_check_connection
    }

    /** The line under "Activate" when the set-up went through but the check did not. */
    @get:StringRes val afterSetup: Int get() = when (problem) {
        CommandProblem.SIGN_IN, CommandProblem.SETUP -> R.string.setup_refused
        CommandProblem.LIMIT -> R.string.setup_limit
        CommandProblem.SERVICES -> problem.explain
        else -> R.string.setup_no_connection
    }
}
