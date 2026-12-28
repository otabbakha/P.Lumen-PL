package app.plumen.domain

import app.plumen.core.isoDurationSeconds
import kotlinx.serialization.Serializable

/**
 * Whether the car can be believed when it says "plugged in" and does not charge. Some cars say it
 * now and then without a cable. The charging status is no help: "Disconnected" also comes with the
 * cable in, before charging starts. So it is learned: after [MAX_WRONG] times in a row that
 * ended without charging, "plugged in" alone no longer counts ([VehicleStatus.cable]), until the car
 * announced [RIGHT_AGAIN] charges in a row with it.
 *
 * Only for what the app shows and records. The charge limit goes by [VehicleStatus.plugged].
 */
@Serializable
data class CableTrust(
    /** So many times in a row the car said "plugged in", and nothing was charged. */
    val wrong: Int = 0,
    /** "Plugged in" alone is not believed. */
    val off: Boolean = false,
    /** Since the car says "plugged in"; null while it does not. */
    val session: Session? = null,
    /** While [off]: so many times in a row the car said "plugged in" and then charged. */
    val right: Int = 0,
) {
    @Serializable
    data class Session(
        val since: Long,
        val odometerKm: Double? = null,
        val soc: Double? = null,
        /** The car said "plugged in" before it charged. */
        val waited: Boolean = false,
        val charged: Boolean = false,
        /** There was a reason not to charge, or the state may be left over from before a drive: proves nothing. */
        val excused: Boolean = false,
        /** Began on the road: for a while, the state can be the one from before the drive. */
        val late: Boolean = false,
    )

    /** What the car said about its cable: null when it said nothing. [at]: when, if it told. */
    data class Said(val plugged: Boolean?, val status: String?, val at: Long?)

    /** The "plugged in" of now is not believed. A session that has charged is real to its end. */
    val doubt: Boolean get() = off && session?.charged != true

    /** For the problem report. */
    fun summary(): String = "\"plugged in\" alone counts: ${if (off) "no" else "yes"} · without charging, in a row: $wrong" + (if (off) " · then charged, in a row: $right" else "") +
        (session?.let { " · now: ${if (it.charged) "charged" else if (it.excused) "a reason not to charge" else if (it.late) "just driven" else "not charged"}" } ?: "")

    /** After the reading [new]. [excused]: there is a reason why it would not charge with the cable in. */
    fun next(new: VehicleStatus, said: Said, excused: Boolean): CableTrust {
        val on = new.charging || said.plugged == true
        // Both reported at the same moment: no cable is in while the car moves. A later "plugged in"
        // proves nothing, the car can have arrived since.
        if (on && !new.charging && new.moving && said.at != null && new.movingAt != null && said.at - new.movingAt in 0..SAME_REPORT)
            return CableTrust(maxOf(wrong, MAX_WRONG), true, begin(new, said, excused))
        val s = session ?: return if (on) copy(session = begin(new, said, excused)) else this
        // A mileage from before the cable went in is only the drive that brought the car there.
        val lateKm = new.odometerAt != null && new.odometerAt <= s.since
        // The same for "moving": it stays for a while after the arrival.
        val moved = new.moving && (new.movingAt == null || new.movingAt > s.since)
        val driven = moved || !lateKm && s.odometerKm != null && new.odometerKm != null && new.odometerKm - s.odometerKm >= ChargeGuard.DRIVEN_KM
        if (driven || said.plugged == false && !new.charging) {
            val ended = end(s)
            if (!on) return ended
            // The mileage can be newer than what the car says about its cable.
            val old = said.at == null || said.at <= (listOfNotNull(new.odometerAt, new.movingAt).maxOrNull() ?: Long.MAX_VALUE)
            return ended.copy(session = begin(new, said, excused).copy(late = old))
        }
        // No answer about the cable is not a "no".
        if (!on) return this
        val charged = s.charged || new.charging || s.soc != null && new.soc != null && new.soc - s.soc >= RISE
        val now = s.copy(
            soc = s.soc ?: new.soc, odometerKm = if (lateKm) new.odometerKm else s.odometerKm ?: new.odometerKm,
            charged = charged, excused = s.excused || excused || reason(said),
            late = s.late && new.fetchedAt - s.since < LATE_FOR,
        )
        // Announced by "plugged in" and then charged: that is what the word is worth.
        if (!charged || s.charged || !s.waited || s.late) return copy(session = now)
        // A car that was wrong before has to be right several times, and then gets one chance less.
        return if (!off) CableTrust(0, session = now)
            else if (right + 1 < RIGHT_AGAIN) copy(session = now, right = right + 1)
            else CableTrust(MAX_WRONG - 1, session = now)
    }

    private fun begin(new: VehicleStatus, said: Said, excused: Boolean) =
        Session(new.fetchedAt, new.odometerKm, new.soc, waited = !new.charging, charged = new.charging, excused = excused || reason(said))

    private fun end(s: Session): CableTrust =
        if (s.charged || s.excused || s.late) copy(session = null)
        else CableTrust(wrong + 1, off || wrong + 1 >= MAX_WRONG)

    /** "Stopped", "Finished" or "Failure" need a cable. */
    private fun reason(said: Said) = said.status != null && said.status != "Disconnected" && said.status != "InProgress"

    companion object {
        /** kv key, followed by the vehicle. A "raw:" entry: not in backups, a new phone learns it anew. */
        const val KEY = "raw:cable:"
        const val MAX_WRONG = 2
        /** One charge says little: a car that is wrong several times a day would be believed again after each of them. */
        const val RIGHT_AGAIN = 3
        /** So many % more can only come from charging, not from a battery that gets warmer. */
        private const val RISE = 3.0
        /** Seconds between two parts of the same report. */
        private const val SAME_REPORT = 60L
        private const val LATE_FOR = 3600L
        /** From here on (%) a car may not charge although it is plugged in. */
        private const val NEARLY_FULL = 95.0

        /** Whether the car may be plugged in on purpose without charging, as far as its own report and the [limit] (0 = none) tell. */
        fun mayWait(s: VehicleStatus, limit: Int): Boolean =
            (s.soc ?: 0.0) >= (if (limit in 1..99) minOf(limit - 1.0, NEARLY_FULL) else NEARLY_FULL) || (isoDurationSeconds(s.nextDelayedTime) ?: 0L) > 0L
    }
}
