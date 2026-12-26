package app.plumen.car

import android.content.Context
import android.graphics.Paint
import android.text.SpannableStringBuilder
import android.text.Spanned
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.CarIconSpan
import androidx.car.app.model.ForegroundCarColorSpan
import androidx.core.graphics.drawable.IconCompat
import app.plumen.R
import app.plumen.data.Currency
import app.plumen.data.Units
import app.plumen.ui.DarkPalette
import app.plumen.ui.Fmt
import app.plumen.ui.LightPalette
import androidx.compose.ui.graphics.toArgb

/** Gold at night, blue by day, as in the app. */
internal val ACCENT: CarColor = CarColor.createCustom(LightPalette.gold.toArgb(), DarkPalette.gold.toArgb())

internal fun carIcon(ctx: Context, res: Int, tint: CarColor = CarColor.DEFAULT): CarIcon =
    CarIcon.Builder(IconCompat.createWithResource(ctx, res)).setTint(tint).build()

/** One value with its symbol. */
internal data class Part(val icon: Int, val text: String, val color: CarColor? = null)

/** The second lines of the rows in the car. Titles and their number never change there: that would count as a new page. */
internal object CarText {
    private val moneyIcon get() = if (Units.currency == Currency.GBP) R.drawable.ic_a_pound else R.drawable.ic_a_euro

    fun range(d: AutoHome, picture: Boolean): List<List<Part>> {
        val next = d.arrival?.let { Part(if (d.route != null && d.route.target < d.route.stops.size) R.drawable.ic_q_bolt else R.drawable.ic_a_flag, "\u2248 " + Fmt.pct(it), CarColor.GREEN) }
        val range = Part(R.drawable.ic_a_gauge, Fmt.km(d.rangeKm), CarColor.GREEN)
        val first = listOfNotNull(range, next)
        // Without the picture its battery level would be missing.
        return if (picture) listOf(first) else listOf(first, listOf(Part(R.drawable.ic_q_bolt, Fmt.pct(d.level), CarColor.GREEN)))
    }

    private fun cost(t: AutoTrip?) = Part(moneyIcon, Fmt.approx(t?.about == true && t.cost != null, Fmt.money(t?.cost)))

    fun trip(ctx: Context, t: AutoTrip?, dark: Boolean): List<List<Part>> {
        val km = Part(R.drawable.ic_a_road, Fmt.km(t?.km, 1))
        val use = Part(R.drawable.ic_a_average, when {
            t?.use == null -> "–"
            t.fuel -> Fmt.n(t.use, 1) + " " + Fmt.fuelUse
            // Room for the unit in full.
            else -> Fmt.approx(t.about, if (Units.miles) Fmt.useUnit(t.use) else Fmt.use(t.use) + " kWh/100 km")
        })
        val vs = t?.vs?.let { v ->
            val pct = Fmt.pct(kotlin.math.abs(v.pct))
            if (v.less) Part(R.drawable.ic_a_down, ctx.getString(R.string.aa_less, pct), CarColor.GREEN)
            else Part(R.drawable.ic_a_up, ctx.getString(R.string.aa_more, pct), if (dark) CarColor.YELLOW else CarColor.BLUE)
        }
        return listOf(listOf(km, cost(t)), listOfNotNull(vs, use))
    }

    fun charging(ctx: Context, d: AutoHome): List<List<Part>> = listOf(
        listOf(Part(R.drawable.ic_a_plug, d.kw?.let { Fmt.aboutKw(it) } ?: "–", CarColor.GREEN)),
        listOf(Part(R.drawable.ic_a_clock, d.fullAt?.let { ctx.getString(R.string.aa_at, (d.limit.takeIf { l -> l > 0 } ?: 100).toString() + " %", Fmt.time(it)) } ?: "–", CarColor.GREEN)),
    )

    fun chargingTrip(t: AutoTrip?): List<List<Part>> = listOf(listOf(Part(R.drawable.ic_a_road, Fmt.km(t?.km, 1))), listOf(cost(t)))

    /** The lines of one row; where several have two values, the bars between them stand below each other. */
    fun lines(ctx: Context, rows: List<List<Part>>): List<CharSequence> {
        val paint = Paint().apply { textSize = 100f }
        val wide = rows.filter { it.size > 1 }.maxOfOrNull { paint.measureText(it[0].text) } ?: 0f
        return rows.map { parts ->
            SpannableStringBuilder().apply {
                parts.forEachIndexed { i, p ->
                    if (i > 0) {
                        append(fill(wide - paint.measureText(parts[0].text), paint.measureText("\u2007"), paint.measureText("\u200a")))
                        append("\u2007"); span("|", ForegroundCarColorSpan.create(CarColor.SECONDARY)); append("\u2007")
                    }
                    span(" ", CarIconSpan.create(carIcon(ctx, p.icon, ACCENT), CarIconSpan.ALIGN_CENTER))
                    append("\u2007")
                    if (p.color == null) append(p.text) else span(p.text, ForegroundCarColorSpan.create(p.color))
                }
            }
        }
    }

    /** Blank space of about [width]: wide blanks first, the rest in hair spaces. The car collapses neither. */
    fun fill(width: Float, figure: Float, hair: Float): String {
        if (width <= 0 || figure <= 0) return ""
        val n = (width / figure).toInt()
        return "\u2007".repeat(n) + if (hair <= 0) "" else "\u200a".repeat(Math.round((width - n * figure) / hair).coerceAtMost(8))
    }

    private fun SpannableStringBuilder.span(text: String, what: Any) {
        val from = length
        append(text)
        setSpan(what, from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}
