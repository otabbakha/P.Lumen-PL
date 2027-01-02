package app.plumen.navi

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.car.app.CarContext
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.CarText
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.model.Distance
import androidx.car.app.navigation.model.Destination
import androidx.car.app.navigation.model.LaneDirection
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.TravelEstimate
import androidx.car.app.navigation.model.Trip
import androidx.core.graphics.drawable.IconCompat
import app.plumen.R
import app.plumen.car.level
import app.plumen.data.Units
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import androidx.car.app.navigation.model.Lane as CarLane
import androidx.car.app.navigation.model.Step as CarStep

/** The way ahead in the form the car display wants it: turns, lanes, arrival. The signs themselves are drawn here. */
internal object Signs {
    /** All that can be read of [s]; the same again needs no new page. */
    fun what(s: NaviState): Any {
        val p = s.progress
        return listOf(
            s.goal, s.route, s.asking, s.failed, s.arrived, s.spot?.km == null, p?.next, p?.then, p?.goal,
            p?.let { NaviText.way(it.toNext) }, p?.let { NaviText.way(it.goalKm) }, p?.let { NaviText.eta(it.goalMin).let { t -> t.hour * 60 + t.minute } },
            s.arrival?.let { Math.round(it) },
        )
    }

    /** Rounded like the text on the phone. */
    fun distance(km: Double): Distance {
        val near = km.coerceAtLeast(0.0)
        if (Units.miles) {
            val mi = Units.dist(near)
            return when {
                mi < 0.19 -> Distance.create((Math.round(near * 1093.6 / 10) * 10).toDouble(), Distance.UNIT_YARDS)
                mi < 9.95 -> Distance.create(Math.round(mi * 10) / 10.0, Distance.UNIT_MILES_P1)
                else -> Distance.create(Math.round(mi).toDouble(), Distance.UNIT_MILES)
            }
        }
        val m = near * 1000
        return when {
            m < 950 -> Distance.create((if (m < 100) Math.round(m / 10) * 10 else Math.round(m / 50) * 50).toDouble(), Distance.UNIT_METERS)
            near < 9.95 -> Distance.create(Math.round(near * 10) / 10.0, Distance.UNIT_KILOMETERS_P1)
            else -> Distance.create(Math.round(near).toDouble(), Distance.UNIT_KILOMETERS)
        }
    }

    fun step(c: CarContext, s: Step, r: NaviRoute, stop: NaviStop?, lanes: Boolean): CarStep {
        val name = NaviText.into(c, s, r, stop)
        val b = CarStep.Builder(name.ifEmpty { " " }).setManeuver(maneuver(s))
        // Only when it is known for every lane, and only when it helps to choose.
        if (lanes && s.lanes.size in 2..8 && s.lanes.all { it.ways.isNotEmpty() } && s.lanes.any { it.good } && s.lanes.any { !it.good }) {
            s.lanes.forEach { l ->
                // Of a good lane only the arrow along the route is the recommended one.
                val along = along(l, s.turn)
                b.addLane(CarLane.Builder().apply { l.ways.distinct().forEach { addDirection(LaneDirection.create(shape(it), it == along)) } }.build())
            }
            b.setLanesImage(icon(lanes(s.lanes, s.turn)))
        }
        return b.build()
    }

    /** The arrow on a good lane that leads along the route. */
    private fun along(l: Lane, t: Turn) = if (l.good) l.ways.minByOrNull { abs(angle(it) - angle(t)) } else null

    fun estimate(c: CarContext, s: NaviState): TravelEstimate? {
        val p = s.progress ?: return null
        val b = TravelEstimate.Builder(distance(p.goalKm), DateTimeWithZone.create(NaviText.eta(p.goalMin))).setRemainingTimeSeconds(Math.round(p.goalMin * 60))
        if (c.level >= 5) NaviText.arrival(c, s)?.let { b.setTripText(CarText.create(it)) }
        return b.build()
    }

    /** For the display behind the steering wheel. */
    fun trip(c: CarContext, s: NaviState): Trip? {
        val p = s.progress ?: return null
        val r = s.route ?: return null
        val e = estimate(c, s) ?: return null
        val b = Trip.Builder()
        p.next?.let { n ->
            val at = DateTimeWithZone.create(NaviText.eta((p.restMin - r.minutes(n.km) - r.stops.filter { it.km > n.km }.sumOf { it.chargeMin }).coerceIn(0.0, p.goalMin.coerceAtLeast(0.0))))
            b.addStep(step(c, n, r, p.goal, lanes = true), TravelEstimate.Builder(distance(p.toNext), at).build())
        }
        b.addDestination(Destination.Builder().setName(p.goal?.name?.ifEmpty { null } ?: r.name.ifEmpty { c.getString(R.string.navi_goal) }).build(), e)
        return b.build()
    }

    private fun maneuver(s: Step): Maneuver {
        val b = Maneuver.Builder(
            when (s.turn) {
                Turn.LEFT -> Maneuver.TYPE_TURN_NORMAL_LEFT; Turn.RIGHT -> Maneuver.TYPE_TURN_NORMAL_RIGHT
                Turn.SLIGHT_LEFT -> Maneuver.TYPE_TURN_SLIGHT_LEFT; Turn.SLIGHT_RIGHT -> Maneuver.TYPE_TURN_SLIGHT_RIGHT
                Turn.SHARP_LEFT -> Maneuver.TYPE_TURN_SHARP_LEFT; Turn.SHARP_RIGHT -> Maneuver.TYPE_TURN_SHARP_RIGHT
                Turn.STRAIGHT -> Maneuver.TYPE_STRAIGHT; Turn.U_TURN -> Maneuver.TYPE_U_TURN_LEFT
                Turn.ROUNDABOUT -> if (s.exit != null) Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW else Maneuver.TYPE_ROUNDABOUT_ENTER_CCW
                Turn.RAMP_LEFT -> Maneuver.TYPE_OFF_RAMP_SLIGHT_LEFT; Turn.RAMP_RIGHT -> Maneuver.TYPE_OFF_RAMP_SLIGHT_RIGHT
                Turn.KEEP_LEFT -> Maneuver.TYPE_KEEP_LEFT; Turn.KEEP_RIGHT -> Maneuver.TYPE_KEEP_RIGHT
                Turn.MERGE -> Maneuver.TYPE_MERGE_SIDE_UNSPECIFIED
                Turn.STOP, Turn.ARRIVE -> Maneuver.TYPE_DESTINATION
            },
        )
        if (s.turn == Turn.ROUNDABOUT && s.exit != null) b.setRoundaboutExitNumber(s.exit)
        return b.setIcon(icon(sign(s.turn, s.exit))).build()
    }

    private fun shape(t: Turn) = when (t) {
        Turn.LEFT -> LaneDirection.SHAPE_NORMAL_LEFT; Turn.RIGHT -> LaneDirection.SHAPE_NORMAL_RIGHT
        Turn.SLIGHT_LEFT, Turn.KEEP_LEFT, Turn.RAMP_LEFT -> LaneDirection.SHAPE_SLIGHT_LEFT
        Turn.SLIGHT_RIGHT, Turn.KEEP_RIGHT, Turn.RAMP_RIGHT -> LaneDirection.SHAPE_SLIGHT_RIGHT
        Turn.SHARP_LEFT -> LaneDirection.SHAPE_SHARP_LEFT; Turn.SHARP_RIGHT -> LaneDirection.SHAPE_SHARP_RIGHT
        Turn.U_TURN -> LaneDirection.SHAPE_U_TURN_LEFT
        else -> LaneDirection.SHAPE_STRAIGHT
    }

    /** The car display colours it to match its card. */
    private fun icon(b: Bitmap) = CarIcon.Builder(IconCompat.createWithBitmap(b)).setTint(CarColor.DEFAULT).build()

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val solid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    /** Degrees to the right of straight on. */
    private fun angle(t: Turn) = when (t) {
        Turn.LEFT -> -90; Turn.RIGHT -> 90; Turn.SLIGHT_LEFT, Turn.KEEP_LEFT, Turn.RAMP_LEFT -> -45; Turn.SLIGHT_RIGHT, Turn.KEEP_RIGHT, Turn.RAMP_RIGHT -> 45
        Turn.SHARP_LEFT -> -135; Turn.SHARP_RIGHT -> 135; Turn.U_TURN -> -180; else -> 0
    }

    /** An arrow in a square of [size] at [x]: from below up and then off at [degrees]. [lane]: all arrows of a lane start at the same place. */
    private fun arrow(c: Canvas, x: Float, size: Float, degrees: Int, lane: Boolean = false) {
        val u = size / 24f
        line.strokeWidth = 2.6f * u
        val path = Path()
        val head: FloatArray
        if (degrees == -180) {
            val right = if (lane) 12f else 17f; val left = right - if (lane) 8f else 10f
            path.moveTo(x + right * u, 21 * u); path.lineTo(x + right * u, 9 * u)
            path.arcTo(x + left * u, 4 * u, x + right * u, 14 * u, 0f, -180f, false); path.lineTo(x + left * u, 14 * u)
            head = floatArrayOf(x + left * u, 15 * u, 180f)
        } else {
            val a = degrees * PI / 180
            val sharp = abs(degrees) > 90
            // A turn to the side needs its room there.
            val from = x + (12 - (if (lane) 0 else 4) * sin(a).toFloat()) * u
            val bend = if (sharp) 6.5f else 12f
            val long = if (degrees == 0) 7f else if (lane) 6f else if (sharp) 10f else 8.5f
            val tx = from + (sin(a) * long * u).toFloat(); val ty = (bend - cos(a) * long).toFloat() * u
            path.moveTo(from, 21 * u)
            if (degrees == 0) path.lineTo(tx, ty) else { path.lineTo(from, (bend + 3.5f) * u); path.quadTo(from, bend * u, from + (sin(a) * 3 * u).toFloat(), (bend - cos(a) * 3).toFloat() * u); path.lineTo(tx, ty) }
            head = floatArrayOf(tx, ty, degrees.toFloat())
        }
        c.drawPath(path, line)
        c.save(); c.translate(head[0], head[1]); c.rotate(head[2])
        c.drawPath(Path().apply { moveTo(0f, -5 * u); lineTo(4.6f * u, 1.6f * u); lineTo(-4.6f * u, 1.6f * u); close() }, solid)
        c.restore()
    }

    fun sign(t: Turn, exit: Int?): Bitmap {
        val n = 144
        val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val u = n / 24f
        line.alpha = 255; solid.alpha = 255; line.strokeWidth = 2.6f * u
        when (t) {
            Turn.ROUNDABOUT -> {
                c.drawCircle(12 * u, 11 * u, 6.5f * u, line); c.drawLine(12 * u, 17.5f * u, 12 * u, 22.5f * u, line)
                solid.textSize = 8 * u; solid.textAlign = Paint.Align.CENTER; solid.isFakeBoldText = true
                if (exit != null) c.drawText("$exit", 12 * u, 13.8f * u, solid)
            }
            Turn.ARRIVE -> {
                c.drawLine(7 * u, 3 * u, 7 * u, 21 * u, line)
                c.drawPath(Path().apply { moveTo(7 * u, 3 * u); lineTo(19 * u, 7.5f * u); lineTo(7 * u, 12 * u); close() }, solid)
            }
            Turn.STOP -> c.drawPath(Path().apply { moveTo(13.5f * u, 2 * u); lineTo(5 * u, 13.5f * u); lineTo(11 * u, 13.5f * u); lineTo(10 * u, 22 * u); lineTo(19 * u, 9.5f * u); lineTo(13 * u, 9.5f * u); close() }, solid)
            else -> arrow(c, 0f, n.toFloat(), angle(t))
        }
        return b
    }

    /** At most 500 × 74 dp, drawn in twice the size: bright where the car should be, pale what leads elsewhere. */
    fun lanes(l: List<Lane>, turn: Turn): Bitmap {
        val h = 104; val wide = 110
        val b = Bitmap.createBitmap(wide * l.size, 148, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        line.alpha = 255; solid.alpha = 255
        l.forEachIndexed { i, lane ->
            val along = along(lane, turn)
            c.save(); c.translate((i * wide).toFloat(), 22f)
            // In one layer, so that what lies on top of each other is as pale as the rest.
            c.saveLayerAlpha(0f, -22f, wide.toFloat(), 126f, 90)
            lane.ways.distinct().filter { it != along }.forEach { arrow(c, (wide - h) / 2f, h.toFloat(), angle(it), lane = true) }
            c.restore()
            if (along != null) arrow(c, (wide - h) / 2f, h.toFloat(), angle(along), lane = true)
            c.restore()
            if (i > 0) { line.alpha = 70; line.strokeWidth = 3f; c.drawLine((i * wide).toFloat(), 26f, (i * wide).toFloat(), 122f, line); line.alpha = 255 }
        }
        return b
    }
}
