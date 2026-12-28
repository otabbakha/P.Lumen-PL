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
        // How far it still is and the level there, each as far as it is known.
        val next = listOfNotNull(d.route?.restKm?.let { Fmt.km(it) }, d.arrival?.let { Fmt.pct(it) }).takeIf { it.isNotEmpty() }?.let {
            Part(if (d.route != null && d.route.target < d.route.stops.size) R.drawable.ic_q_bolt else R.drawable.ic_a_flag, "\u2248 " + it.joinToString(" · "), CarColor.GREEN)
        }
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

    /** Average speed of the drive under way, for the picture. In whole numbers, so that it is only drawn again for a new one. */
    fun speed(t: AutoTrip?): String? = t?.kmh?.let { "\u00d8 " + Fmt.approx(t.about, Fmt.speed(it)) }

    fun charging(ctx: Context, d: AutoHome): List<List<Part>> = listOf(
        listOf(Part(R.drawable.ic_a_plug, d.kw?.let { Fmt.aboutKw(it) } ?: "–", CarColor.GREEN)),
        listOf(Part(R.drawable.ic_a_clock, d.fullAt?.let { ctx.getString(R.string.aa_at, (d.limit.takeIf { l -> l > 0 } ?: 100).toString() + " %", Fmt.time(it)) } ?: "–", CarColor.GREEN)),
    )

    fun chargingTrip(t: AutoTrip?): List<List<Part>> = listOf(listOf(Part(R.drawable.ic_a_road, Fmt.km(t?.km, 1)), cost(t)))

    /**
     * The lines of all rows of a page; the bars between two values stand below each other.
     * The car offers no columns, so blanks of different widths fill up the space. [px]: height of the letters.
     */
    fun lines(ctx: Context, rows: List<List<List<Part>>>, px: Float = size(ctx)): List<List<CharSequence>> {
        val pairs = rows.flatten().filter { it.size > 1 }.map { it[0].text }.distinct()
        val before = pairs.zip(fills(pairs.map { width(it, px) }, BLANKS.map { it to width(it, px) })).toMap()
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
     * How wide a text is, in pixels. Not known: whether the car puts every letter on a whole pixel
     * ([whole]) or not ([exact]). Many narrow blanks add up to a clear difference, so it has to fit both.
     */
    data class Width(val exact: Float, val whole: Float) {
        operator fun plus(o: Width) = Width(exact + o.exact, whole + o.whole)
        operator fun times(n: Int) = Width(exact * n, whole * n)
        fun off(o: Width) = maxOf(kotlin.math.abs(exact - o.exact), kotlin.math.abs(whole - o.whole))
    }

    /**
     * The blanks behind texts of these [widths], so that all end at the same place; [blanks] with
     * their widths. All may end a little later than the longest text, where the blanks fit better.
     */
    fun fills(widths: List<Width>, blanks: List<Pair<String, Width>>): List<String> {
        val widest = widths.maxByOrNull { it.exact } ?: return emptyList()
        val sorted = blanks.filter { it.second.exact > 0 }.sortedByDescending { it.second.exact }.ifEmpty { return widths.map { "" } }
        // The wide blank as often as needed, a handful of the narrow ones.
        val wide = sorted.first()
        val narrow = sorted.drop(1).fold(listOf("" to Width(0f, 0f))) { all, b -> all.flatMap { (t, w) -> (0..4).map { n -> t + b.first.repeat(n) to w + b.second * n } } }
        fun best(from: Width, to: Width) = narrow.map { (t, w) ->
            val n = Math.round((to.exact - from.exact - w.exact) / wide.second.exact).coerceAtLeast(0)
            (wide.first.repeat(n) + t) to from + w + wide.second * n
        }.minWith(compareBy({ Math.round(it.second.off(to) * 10) }, { it.first.length }))
        fun spread(all: List<Float>) = all.max() - all.min()
        var found: List<Pair<String, Width>> = emptyList(); var rest = Float.MAX_VALUE
        for ((_, extra) in (narrow + narrow.map { it.first to it.second + wide.second }).sortedBy { it.second.exact }) {
            val all = widths.map { best(it, widest + extra) }
            val off = maxOf(spread(all.map { it.second.exact }), spread(all.map { it.second.whole }))
            if (off < rest) { rest = off; found = all }
            if (rest <= FINE) break
        }
        return found.map { it.first }
    }

    fun width(text: String, px: Float): Width = Width(EXACT.measureText(text) * px / EXACT.textSize, Paint(WHOLE).apply { textSize = px }.measureText(text))

    /** Letters of the values in the car: 24 sp, measured there. */
    private fun size(ctx: Context) = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 24f, ctx.resources.displayMetrics)

    /** Digit, normal, thin and hair space. */
    private val BLANKS = listOf("\u2007", "\u00a0", "\u2009", "\u200a")
    private const val GAP = "\u2007"
    /** Good enough: nobody sees half a pixel. */
    private const val FINE = 0.5f

    private val file = java.io.File("/system/fonts/Roboto-Regular.ttf")
    private val roboto: Typeface? = runCatching { file.takeIf { it.canRead() }?.let(Typeface::createFromFile) }.getOrNull()
    /** For the problem report: whether the letters of the car could be measured, or only those of the phone. */
    val font: String get() = if (roboto != null) "Roboto" else "phone font"
    /** The car writes in Roboto, whatever font the phone is set to. */
    private val WHOLE = Paint(0).apply { typeface = roboto ?: Typeface.DEFAULT }
    /** Large, because the width of a text always comes in whole pixels. */
    private val EXACT = Paint(Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply { textSize = 1000f; typeface = roboto ?: Typeface.DEFAULT }

    private fun SpannableStringBuilder.span(text: String, what: Any) {
        val from = length
        append(text)
        setSpan(what, from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}
