package app.plumen.car

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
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
        val km = Part(R.drawable.ic_a_road, Fmt.approx(t?.live == true, Fmt.km(t?.km, if (t?.live == true && t.km >= 10) 0 else 1)))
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

    fun chargingTrip(t: AutoTrip?): List<List<Part>> = listOf(listOf(Part(R.drawable.ic_a_road, Fmt.km(t?.km, 1)), cost(t)))

    /**
     * The lines of all rows of a page; the bars between two values stand exactly below each other.
     * The car offers no columns, so blanks of different widths fill up the space.
     */
    fun lines(ctx: Context, rows: List<List<List<Part>>>, paint: Paint = PAINT): List<List<CharSequence>> {
        val pairs = rows.flatten().filter { it.size > 1 }
        val fill = fills(pairs.map { paint.measureText(it[0].text) }, BLANKS.map { it to paint.measureText(it) }, paint.textSize)
        val before = pairs.zip(fill).associate { it.first[0].text to it.second }
        return rows.map { lines ->
            lines.map { parts ->
                SpannableStringBuilder().apply {
                    parts.forEachIndexed { i, p ->
                        if (i > 0) { append(before.getValue(parts[0].text)); append(GAP); span("|", ForegroundCarColorSpan.create(CarColor.SECONDARY)); append(GAP) }
                        span(" ", CarIconSpan.create(carIcon(ctx, p.icon, ACCENT), CarIconSpan.ALIGN_CENTER))
                        append(GAP)
                        if (p.color == null) append(p.text) else span(p.text, ForegroundCarColorSpan.create(p.color))
                    }
                }
            }
        }
    }

    /**
     * The blanks behind texts of these [widths], so that all end at the same place. [blanks] with their
     * widths; [size] is that of the letters. A few pixels can not be filled, so all may end a little later.
     */
    fun fills(widths: List<Float>, blanks: List<Pair<String, Float>>, size: Float): List<String> {
        val usable = blanks.filter { it.second > 0 }.ifEmpty { return widths.map { "" } }
        val widest = widths.maxOrNull() ?: return emptyList()
        // Every length up to the longest gap with a few blanks: one kind of the wide ones, a handful of the narrow.
        val (wide, narrow) = usable.sortedByDescending { it.second }.let { it.first() to it.drop(1) }
        val small = narrow.fold(listOf("" to 0f)) { all, b -> all.flatMap { (t, w) -> (0..4).map { n -> t + b.first.repeat(n) to w + n * b.second } } }
        fun best(gap: Float): Pair<String, Float> = small.map { (t, w) ->
            val n = Math.round((gap - w) / wide.second).coerceAtLeast(0)
            wide.first.repeat(n) + t to kotlin.math.abs(gap - w - n * wide.second)
        }.minWith(compareBy({ Math.round(it.second / size * 400) }, { it.first.length }))
        val ends = (0..150).asSequence().map { step -> widths.map { best(widest + step * size / 200 - it) } }
        fun rest(all: List<Pair<String, Float>>) = all.maxOf { it.second }
        return (ends.firstOrNull { rest(it) < size / 250 } ?: ends.minBy(::rest)).map { it.first }
    }

    /** Digit, normal, thin and hair space. None of them allows a line break except the thin ones, which stand behind. */
    private val BLANKS = listOf("\u2007", "\u00a0", "\u2009", "\u200a")
    private const val GAP = "\u2007"

    private val file = java.io.File("/system/fonts/Roboto-Regular.ttf")
    private val roboto: Typeface? = runCatching { file.takeIf { it.canRead() }?.let(Typeface::createFromFile) }.getOrNull()
    /** For the problem report: whether the letters of the car could be measured, or only those of the phone. */
    val font: String get() = if (roboto != null) "Roboto" else "phone font"
    /** The car writes in Roboto, whatever font the phone is set to. Large, because a width always comes in whole pixels. */
    val PAINT = Paint(Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply { textSize = 1000f; typeface = roboto ?: Typeface.DEFAULT }

    private fun SpannableStringBuilder.span(text: String, what: Any) {
        val from = length
        append(text)
        setSpan(what, from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}
