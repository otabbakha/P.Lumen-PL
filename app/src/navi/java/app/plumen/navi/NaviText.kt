package app.plumen.navi

import android.content.Context
import app.plumen.R
import app.plumen.data.Units
import app.plumen.ui.Fmt
import java.time.ZonedDateTime

/** What stands in words about the way. */
internal object NaviText {
    /** "180 m", "1.2 km"; short ways in steps the eye can follow. */
    fun way(km: Double): String {
        if (Units.miles) {
            val mi = Units.dist(km)
            return if (mi < 0.19) "${Math.round(km * 1093.6 / 10) * 10} yd" else Fmt.km(km, if (mi < 9.95) 1 else 0)
        }
        val m = km * 1000
        return if (m >= 950) Fmt.km(km, if (km < 9.95) 1 else 0) else "${if (m < 100) Math.round(m / 10) * 10 else Math.round(m / 50) * 50} m"
    }

    /** The road after a turn: what the signs say first, as that is what the driver looks for on a fast road. */
    fun into(c: Context, s: Step, r: NaviRoute, stop: NaviStop?): String = when (s.turn) {
        Turn.ARRIVE -> r.name.ifEmpty { c.getString(R.string.navi_goal) }
        Turn.STOP -> c.getString(R.string.navi_stop_at, stop?.name?.ifEmpty { null } ?: c.getString(R.string.charger_unnamed))
        else -> listOfNotNull(
            s.exit?.takeIf { s.turn == Turn.ROUNDABOUT }?.let { c.getString(R.string.navi_exit, it) },
            s.toward?.takeIf { s.turn == Turn.RAMP_LEFT || s.turn == Turn.RAMP_RIGHT || s.road == null && s.street == null } ?: listOfNotNull(s.road?.substringBefore(';'), s.street).joinToString(" ").ifEmpty { null },
        ).joinToString(" · ")
    }

    /** The level on arrival at the next stop or the destination and what the trip costs, as far as it is known. */
    fun arrival(c: Context, s: NaviState): String? {
        val cost = s.goal?.cost?.let { Fmt.approx(true, Fmt.money(it, if (it >= 10) 0 else 2)) }
        val a = s.arrival ?: return cost
        val stop = s.progress?.goal
        if (a <= 0) return c.getString(R.string.navi_lasts_not)
        return listOfNotNull(
            if (stop == null) c.getString(R.string.navi_arrive_with, Fmt.pct(a)) else c.getString(R.string.navi_arrive_stop, stop.name.ifEmpty { c.getString(R.string.charger_unnamed) }, Fmt.pct(a)), cost,
        ).joinToString(" · ")
    }

    fun eta(min: Double): ZonedDateTime = ZonedDateTime.now().plusSeconds((min * 60).toLong())

    /** Everything in two lines, for the phone. */
    fun line(c: Context, s: NaviState): String {
        val p = s.progress; val r = s.route
        return when {
            s.arrived -> c.getString(R.string.navi_arrived)
            s.goal != null && r == null -> c.getString(if (s.asking) R.string.navi_planning else R.string.navi_failed)
            p == null || r == null -> c.getString(R.string.navi_where)
            s.spot?.km == null -> c.getString(R.string.navi_again)
            else -> way(p.toNext) + (p.next?.let { " · " + arrow(it.turn) + " " + into(c, it, r, p.goal) } ?: "") +
                "\n" + listOfNotNull(Fmt.time(eta(p.goalMin).toEpochSecond()), way(p.goalKm), arrival(c, s)).joinToString(" · ")
        }
    }

    private fun arrow(t: Turn) = when (t) {
        Turn.LEFT, Turn.SHARP_LEFT -> "←"; Turn.RIGHT, Turn.SHARP_RIGHT -> "→"
        Turn.SLIGHT_LEFT, Turn.KEEP_LEFT, Turn.RAMP_LEFT -> "↖"; Turn.SLIGHT_RIGHT, Turn.KEEP_RIGHT, Turn.RAMP_RIGHT -> "↗"
        Turn.U_TURN -> "↶"; Turn.ROUNDABOUT -> "↻"; Turn.STRAIGHT, Turn.MERGE -> "↑"; Turn.STOP -> "ϟ"; Turn.ARRIVE -> "⚑"
    }
}
