package app.plumen.export

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableString
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.core.content.ContextCompat
import app.plumen.R
import app.plumen.data.Units
import app.plumen.db.TripCategory
import app.plumen.domain.Stats
import app.plumen.domain.TripGroup
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import java.io.OutputStream

/** The trip list on A4 pages, landscape: key figures, a bar for each day and the trips by week. */
internal class TripsPdf(
    private val ctx: Context, private val r: TripsReport, private val car: String, private val madeAt: Long,
    /** Start and end of a trip; null = without addresses. */
    private val addresses: ((TripGroup) -> Pair<String?, String?>)?,
) {
    /** One column; [cell] gives the text of a trip. */
    private class Column(val title: String, val right: Boolean, val bold: Boolean = false, val pale: Boolean = false, val cell: (TripsReport.Row) -> String) { var x = 0f; var width = 0f }

    private val pages = mutableListOf<MutableList<(Canvas) -> Unit>>()
    private var y = 0f

    fun write(out: OutputStream) {
        layout()
        val doc = PdfDocument()
        try {
            pages.indices.forEach { i ->
                val page = doc.startPage(PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, i + 1).create())
                draw(page.canvas, i)
                doc.finishPage(page)
            }
            doc.writeTo(out)
        } finally { doc.close() }
    }

    /** The number of pages. */
    fun layout(): Int {
        if (pages.isNotEmpty()) return pages.size
        pages += mutableListOf<(Canvas) -> Unit>()
        y = MARGIN
        banner()
        cards()
        bars()
        table()
        return pages.size
    }

    fun draw(c: Canvas, page: Int) {
        pages[page].forEach { it(c) }
        val base = HEIGHT - MARGIN + 4
        c.drawText(ctx.getString(R.string.pdf_not_official) + if (r.estimated) " · " + ctx.getString(R.string.est_footnote) else "", MARGIN, base, small)
        if (addresses != null) c.drawText(OSM, WIDTH / 2f + 60, base, small)
        c.drawTextRight(ctx.getString(R.string.pdf_page, page + 1, pages.size), WIDTH - MARGIN, base, small)
    }

    private fun op(f: (Canvas) -> Unit) { pages.last() += f }

    // ---------------- first page ----------------

    private fun banner() {
        val top = y
        val box = RectF(MARGIN, top, WIDTH - MARGIN, top + 62)
        val white = text(18f, Color.WHITE, bold = true)
        val whiteRight = text(14f, Color.WHITE, bold = true)
        val sub = text(9.5f, Color.WHITE)
        val logo = ContextCompat.getDrawable(ctx, R.drawable.logo_mark)?.mutate()?.apply {
            setTint(Color.WHITE)
            val h = 34; val w = if (intrinsicHeight > 0) h * intrinsicWidth / intrinsicHeight else h
            setBounds(0, 0, w, h)
        }
        val period = when (r.span) {
            ExportSpan.MONTH, ExportSpan.LAST_MONTH -> Fmt.month(r.from.year, r.from.monthValue).replaceFirstChar { it.uppercase() }
            ExportSpan.YEAR -> r.from.year.toString()
            ExportSpan.ALL -> Fmt.date(r.from) + " – " + Fmt.date(r.to)
        }
        val title = ctx.getString(R.string.tab_trips) + (r.category?.let { " · " + ctx.getString(label(it)) } ?: "")
        val made = ctx.getString(R.string.pdf_made, Fmt.dateTime(madeAt))
        op { c ->
            c.drawRoundRect(box, 12f, 12f, fill(BLUE))
            var x = MARGIN + 16
            logo?.let { c.save(); c.translate(x, top + 14); it.draw(c); c.restore(); x += it.bounds.width() + 14 }
            c.drawText(title, x, top + 30, white)
            c.drawText(car, x, top + 46, sub)
            c.drawTextRight(period, WIDTH - MARGIN - 16, top + 29, whiteRight)
            c.drawTextRight(made, WIDTH - MARGIN - 16, top + 46, sub)
        }
        y += 62 + 10
    }

    private class Figure(val icon: ImageVector, val label: String, val value: String, val unit: String)

    private fun cards() {
        val s = r.stats
        val list = buildList {
            add(Figure(Ic.trips, ctx.getString(R.string.tab_trips), Fmt.n(s.trips.toDouble()), ""))
            add(Figure(Ic.map, ctx.getString(R.string.distance), Fmt.dist(s.distanceKm), Units.distance.short))
            if (r.hasKwh) {
                add(Figure(Ic.bolt, ctx.getString(R.string.energy), Fmt.approx(s.kwhEstimated, Fmt.n(s.kwh)), "kWh"))
                add(Figure(Ic.gauge, ctx.getString(R.string.avg_consumption), Fmt.approx(s.kwhEstimated, Fmt.use(s.kwhPer100)), Units.distance.useLong))
            }
            if (r.hasFuel) {
                add(Figure(Ic.fuel, ctx.getString(R.string.fuel), Fmt.n(s.fuelL, 1), "L"))
                add(Figure(Ic.gauge, ctx.getString(R.string.avg_consumption), Fmt.n(s.lPer100, 1), "L/100 km"))
            }
            if (s.hasCost) Fmt.moneyParts(s.cost).let { (v, u) -> add(Figure(Ic.coins, ctx.getString(R.string.cost), Fmt.approx(s.kwhEstimated, v), u.orEmpty())) }
            r.charged?.let { add(Figure(Ic.plug, ctx.getString(R.string.pdf_charged), Fmt.n(it.kwh), "kWh" + (it.cost?.let { m -> " · " + Fmt.money(m) } ?: ""))) }
        }
        val gap = 8f
        val w = (INNER - gap * (list.size - 1)) / list.size
        val top = y
        val name = text(9.5f, INK, bold = true); val big = text(15f, INK, bold = true); val unit = text(9.5f, SOFT)
        list.forEachIndexed { i, f ->
            val x = MARGIN + i * (w + gap)
            op { c ->
                val box = RectF(x, top, x + w, top + 44)
                // The blue edge: a blue card, over it a white one that starts a little lower.
                c.drawRoundRect(box, 9f, 9f, fill(BLUE))
                c.drawRoundRect(RectF(x, top + 2.2f, x + w, top + 44), 9f, 9f, fill(Color.WHITE))
                c.save(); c.clipRect(x - 1, top + 9, x + w + 1, top + 45); c.drawRoundRect(box, 9f, 9f, line(FRAME, 1f)); c.restore()
                icon(c, f.icon, x + 9, top + 8, 11f)
                c.drawText(fitted(f.label, name, w - 34), x + 24, top + 17.5f, name)
                val room = w - 18
                val both = big.measureText(f.value) + if (f.unit.isEmpty()) 0f else 3 + unit.measureText(f.unit)
                val scale = (room / both).coerceAtMost(1f)
                c.save(); c.translate(x + 9, top + 36); c.scale(scale, scale)
                c.drawText(f.value, 0f, 0f, big)
                c.drawText(f.unit, big.measureText(f.value) + 3, 0f, unit)
                c.restore()
            }
        }
        y += 44 + 18
        val n = r.stats.withoutUse
        if (n > 0) {
            val note = if (n == 1) ctx.getString(R.string.no_use_one) else ctx.getString(R.string.no_use_n, n)
            val base = y - 5
            op { c -> c.drawText(note, MARGIN, base, small) }
            y += 10
        }
    }

    private fun bars() {
        val head = text(9.5f, INK, bold = true); val rest = text(9.5f, SOFT)
        val number = text(8f, INK, bold = true); val tick = text(8f, SOFT)
        val title = ctx.getString(if (r.daily) R.string.pdf_km_day else R.string.pdf_km_month, ctx.getString(if (Units.miles) R.string.pdf_miles else R.string.pdf_kilometres))
        val of = if (r.daily) " · " + ctx.getString(R.string.pdf_days, Fmt.monthName(r.from.monthValue).replaceFirstChar { it.uppercase() }, r.bars.size) else ""
        val titleY = y
        op { c -> c.drawText(title, MARGIN, titleY, head); c.drawText(of, MARGIN + head.measureText(title), titleY, rest) }
        val top = y + 18; val full = 52f; val base = top + full
        val max = r.bars.maxOf { it.km }
        val step = INNER / r.bars.size
        val w = (step * 0.82f).coerceAtMost(46f)
        // Every n-th name when many months do not fit.
        val names = r.bars.map { b -> if (r.daily) b.day.dayOfMonth.toString() else Fmt.monthShort(b.day) }
        val nth = Math.ceil(((names.maxOf { tick.measureText(it) } + 4) / step).toDouble()).toInt().coerceAtLeast(1)
        r.bars.forEachIndexed { i, b ->
            val mid = MARGIN + step * (i + 0.5f)
            op { c ->
                if (b.km > 0) {
                    val h = (b.km / max * full).toFloat()
                    val radius = minOf(3f, h)
                    c.save(); c.clipRect(mid - w / 2, base - h, mid + w / 2, base)
                    c.drawRoundRect(RectF(mid - w / 2, base - h, mid + w / 2, base + radius), radius, radius, fill(BLUE))
                    c.restore()
                    val km = Fmt.dist(b.km)
                    if (number.measureText(km) <= step + 1) c.drawText(km, mid - number.measureText(km) / 2, base - h - 3, number)
                }
                if (i % nth == 0) c.drawText(names[i], mid - tick.measureText(names[i]) / 2, base + 10, tick)
            }
        }
        op { c -> c.drawLine(MARGIN, base, WIDTH - MARGIN, base, line(INK, 1f)) }
        y = base + 32
    }

    // ---------------- trips ----------------

    private val head = text(9.5f, INK, bold = true)
    private val body = text(9.5f, INK)
    private val strong = text(9.5f, INK, bold = true)
    private val pale = text(9.5f, SOFT)
    private val small = text(9.5f, SOFT)

    private fun columns(): List<Column> {
        fun s(id: Int) = ctx.getString(id)
        val list = buildList {
            add(Column(s(R.string.pdf_date), false) { Fmt.listDay(Stats.date(it.group.startTs)) })
            add(Column(s(R.string.pdf_time), false) { Fmt.time(it.group.startTs) + "–" + Fmt.time(it.group.endTs) })
            if (r.category == null) add(Column(s(R.string.category), false) { ctx.getString(label(it.group.category)) })
            add(Column(s(R.string.trip_driving), false) { Fmt.duration(it.group.drivingSec) })
            add(Column(Units.distance.short, true, bold = true) { Fmt.dist(it.group.distanceKm, 1) })
            if (r.hasOdometer) add(Column(s(R.string.row_odometer), true, pale = true) { v(it.group.trips.last().endOdo) { o -> Fmt.dist(o) } })
            if (r.hasBattery) add(Column(s(R.string.battery), true) { battery(it.group) })
            if (r.hasKwh) {
                add(Column("kWh", true) { v(it.group.kwh) { k -> Fmt.approx(it.group.kwhEstimated, Fmt.n(k, 1)) } })
                add(Column(Units.distance.use, true) { v(it.group.kwhPer100) { k -> Fmt.approx(it.group.kwhEstimated, Fmt.use(k)) } })
            }
            if (r.hasFuel) {
                add(Column("L", true) { v(it.group.fuelL) { l -> Fmt.n(l, 1) } })
                add(Column(Fmt.fuelUse, true) { v(it.group.lPer100) { l -> Fmt.n(l, 1) } })
            }
            if (r.hasTemp) add(Column(s(R.string.pdf_temp), true) { v(it.group.temp) { t -> Fmt.n(t).replace("-0", "0") + "°" } })
            if (r.stats.hasCost) add(Column(s(R.string.cost), true) { v(it.cost) { m -> Fmt.approx(it.group.kwhEstimated, Fmt.money(m)) } })
        }
        val rows = r.weeks.flatMap { it.rows }
        list.forEach { c -> c.width = maxOf(head.measureText(c.title), rows.maxOfOrNull { paint(c).measureText(c.cell(it)) } ?: 0f) }
        // Without addresses the columns share the whole width, with them they stand as close as they can.
        val free = INNER - 2 * PAD - list.sumOf { it.width.toDouble() }.toFloat()
        val gap = if (addresses == null) (free / (list.size - 1)).coerceAtLeast(4f) else ((free - ADDRESS_MIN) / list.size).coerceIn(5f, 11f)
        var x = MARGIN + PAD
        list.forEach { it.x = x; x += it.width + gap }
        addressX = x
        return list
    }
    private var addressX = 0f

    private fun paint(c: Column) = if (c.bold) strong else if (c.pale) pale else body

    private fun table() {
        if (r.weeks.isEmpty()) return
        val cols = columns()
        header(cols)
        r.weeks.forEach { w ->
            val heights = w.rows.map { row -> address(row.group)?.let { maxOf(ROW, it.height + 6f) } ?: ROW }
            // A week never stands alone at the foot of a page.
            if (y + WEEK + heights.first() > BOTTOM) nextPage(cols)
            week(w)
            w.rows.forEachIndexed { i, row ->
                if (y + heights[i] > BOTTOM) { nextPage(cols); week(w, again = true) }
                trip(cols, row, heights[i], shaded = i % 2 == 1)
            }
        }
    }

    private fun nextPage(cols: List<Column>) { pages += mutableListOf<(Canvas) -> Unit>(); y = MARGIN + 8; header(cols) }

    private fun header(cols: List<Column>) {
        val at = y
        op { c ->
            cols.forEach { if (it.right) c.drawTextRight(it.title, it.x + it.width, at, head) else c.drawText(it.title, it.x, at, head) }
            if (addresses != null) c.drawText(ctx.getString(R.string.pdf_from_to), addressX, at, head)
            c.drawLine(MARGIN, at + 6, WIDTH - MARGIN, at + 6, line(INK, 1.4f))
        }
        y += 6.7f
    }

    /** [again]: at the top of a page, for a week that began on the one before. */
    private fun week(w: TripsReport.Week, again: Boolean = false) {
        val top = y; val base = top + 13.5f
        val name = ctx.getString(R.string.week_label) + " " + w.number
        val blue = text(9.5f, DARK_BLUE, bold = true)
        val s = w.stats
        val trips = if (s.trips == 1) ctx.getString(R.string.one_trip) else ctx.getString(R.string.n_trips, s.trips)
        val use = listOfNotNull(
            s.kwhPer100?.let { Fmt.approx(s.kwhEstimated, Fmt.use(it)) + " " + Units.distance.useLong }, s.lPer100?.let { Fmt.n(it, 1) + " L/100 km" },
        ).joinToString("") { " · $it" }
        val km = Fmt.km(s.distanceKm)
        val days = Fmt.day(w.from) + " – " + Fmt.day(w.to) + if (again) " · " + ctx.getString(R.string.pdf_continued) else ""
        op { c ->
            c.drawRect(MARGIN, top, WIDTH - MARGIN, top + WEEK, fill(TINT))
            c.drawLine(MARGIN, top, WIDTH - MARGIN, top, line(BLUE, 1.2f))
            c.drawText(name, MARGIN + PAD, base, blue)
            c.drawText(days, MARGIN + PAD + blue.measureText(name) + 8, base, body)
            if (again) return@op
            var x = WIDTH - MARGIN - PAD - body.measureText(use)
            c.drawText(use, x, base, body)
            x -= strong.measureText(km); c.drawText(km, x, base, strong)
            c.drawTextRight("$trips · ", x, base, body)
        }
        y += WEEK
    }

    private fun trip(cols: List<Column>, row: TripsReport.Row, height: Float, shaded: Boolean) {
        val top = y; val base = top + height / 2 + 3.4f
        val place = address(row.group)
        op { c ->
            if (shaded) c.drawRect(MARGIN, top, WIDTH - MARGIN, top + height, fill(STRIPE))
            c.drawLine(MARGIN, top + height, WIDTH - MARGIN, top + height, line(RULE, 0.7f))
            cols.forEach { val t = it.cell(row); if (it.right) c.drawTextRight(t, it.x + it.width, base, paint(it)) else c.drawText(t, it.x, base, paint(it)) }
            place?.let { c.save(); c.translate(addressX, top + (height - it.height) / 2); it.draw(c); c.restore() }
        }
        y += height
    }

    private fun address(g: TripGroup): StaticLayout? {
        val (a, b) = addresses?.invoke(g) ?: return null
        val from = a ?: "–"
        val s = SpannableString("$from  →  ${b ?: "–"}")
        s.setSpan(ForegroundColorSpan(BLUE), from.length, from.length + 5, 0)
        val width = (WIDTH - MARGIN - PAD - addressX).toInt().coerceAtLeast(60)
        return StaticLayout.Builder.obtain(s, 0, s.length, TextPaint(body), width).setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()
    }

    private fun battery(g: TripGroup): String =
        if (g.startSoc == null && g.endSoc == null) "" else Fmt.n(g.startSoc) + " → " + Fmt.pct(g.endSoc)

    private fun v(x: Double?, f: (Double) -> String): String = x?.let(f).orEmpty()

    // ---------------- drawing ----------------

    private fun text(size: Float, color: Int, bold: Boolean = false) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color; typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT }
    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private fun line(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.STROKE; strokeWidth = width }
    private fun Canvas.drawTextRight(t: String, right: Float, y: Float, p: Paint) = drawText(t, right - p.measureText(t), y, p)
    private fun fitted(t: String, p: TextPaint, width: Float) = android.text.TextUtils.ellipsize(t, p, width, android.text.TextUtils.TruncateAt.END).toString()

    /** One of the app's own line icons. */
    private fun icon(c: Canvas, v: ImageVector, x: Float, y: Float, size: Float) {
        c.save(); c.translate(x, y); c.scale(size / v.viewportWidth, size / v.viewportHeight)
        v.root.forEach { n ->
            if (n is VectorPath) c.drawPath(n.pathData.toPath().asAndroidPath(), line(BLUE, n.strokeLineWidth).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND })
        }
        c.restore()
    }

    companion object {
        /** A4 in points, landscape. */
        const val WIDTH = 842
        const val HEIGHT = 595
        private const val MARGIN = 26f
        private const val INNER = WIDTH - 2 * MARGIN
        private const val BOTTOM = HEIGHT - MARGIN - 12
        private const val PAD = 5f
        private const val ROW = 18f
        private const val WEEK = 20f
        /** So much stays free for start and end, if the other columns allow it. */
        private const val ADDRESS_MIN = 230f
        private const val OSM = "Addresses © OpenStreetMap contributors"
        private val BLUE = Color.rgb(0x2f, 0x7b, 0xf5)
        private val DARK_BLUE = Color.rgb(0x1f, 0x62, 0xd0)
        private val INK = Color.rgb(0x14, 0x17, 0x1c)
        private val SOFT = Color.rgb(0x3a, 0x3f, 0x48)
        private val FRAME = Color.rgb(0xc9, 0xce, 0xd5)
        private val RULE = Color.rgb(0xdf, 0xe2, 0xe6)
        private val STRIPE = Color.rgb(0xf5, 0xf6, 0xf8)
        private val TINT = Color.rgb(0xe3, 0xed, 0xfd)

        fun label(c: TripCategory) = when (c) {
            TripCategory.PRIVATE -> R.string.cat_private
            TripCategory.TAX -> R.string.cat_tax
            TripCategory.BUSINESS -> R.string.cat_business
        }
    }
}
