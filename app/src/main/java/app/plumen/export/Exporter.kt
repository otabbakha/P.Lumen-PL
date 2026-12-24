package app.plumen.export

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import app.plumen.R
import app.plumen.data.Units
import app.plumen.db.TripCategory
import app.plumen.domain.Stats
import app.plumen.domain.TripGroup
import java.io.File
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Exports the trip log as CSV or a simple A4 PDF and opens the share sheet. */
object Exporter {
    private val dt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun csv(ctx: Context, groups: List<TripGroup>) {
        val f = file(ctx, "trips.csv")
        f.bufferedWriter().use { w ->
            w.write("start;end;distance_km;kwh;kwh_per_100km;fuel_l;start_odometer;end_odometer;category;merged_trips;estimated\n")
            groups.sortedBy { it.startTs }.forEach { g ->
                w.write(listOf(ts(g.startTs), ts(g.endTs), n(g.distanceKm), n(g.kwh), n(g.kwhPer100), n(g.fuelL),
                    n(g.trips.first().startOdo), n(g.trips.last().endOdo), g.category.name.lowercase(), g.count.toString(), if (g.kwhEstimated) "yes" else "no").joinToString(";") + "\n")
            }
        }
        share(ctx, f, "text/csv")
    }

    fun pdf(ctx: Context, groups: List<TripGroup>) {
        val doc = PdfDocument()
        val title = Paint().apply { textSize = 16f; isFakeBoldText = true }
        val text = Paint().apply { textSize = 9.5f }
        val rows = groups.sortedBy { it.startTs }
        var page = 1; var y = 0f
        var p: PdfDocument.Page? = null
        fun newPage() {
            p?.let { doc.finishPage(it) }
            p = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, page++).create())
            p!!.canvas.drawText(ctx.getString(R.string.export_title), 40f, 50f, title)
            row(p!!.canvas, listOf(ctx.getString(R.string.start), ctx.getString(R.string.end), Units.distance.short, "kWh", Units.distance.use, ctx.getString(R.string.row_odometer), ctx.getString(R.string.category)), 75f, text)
            y = 95f
        }
        newPage()
        rows.forEach { g ->
            if (y > 800) newPage()
            val cols = listOf(ts(g.startTs), ts(g.endTs).takeLast(5), n(Units.dist(g.distanceKm)), est(g, n(g.kwh)), est(g, n(g.kwhPer100?.let { Units.use(it) })), n(g.trips.first().startOdo?.let { Units.dist(it) }), ctx.getString(label(g.category)))
            row(p!!.canvas, cols, y, text)
            y += 14f
        }
        if (rows.any { it.kwhEstimated }) {
            if (y > 800) newPage()
            p!!.canvas.drawText(ctx.getString(R.string.est_footnote), 40f, y + 10f, text)
        }
        p?.let { doc.finishPage(it) }
        val f = file(ctx, "trips.pdf")
        f.outputStream().use { doc.writeTo(it) }
        doc.close()
        share(ctx, f, "application/pdf")
    }

    /** One line of the table; the heading uses the same columns as the trips. */
    private fun row(c: Canvas, cols: List<String>, y: Float, paint: Paint) {
        var x = 40f
        COLUMNS.forEachIndexed { i, width -> c.drawText(cols[i], x, y, paint); x += width }
    }

    private val COLUMNS = listOf(95f, 45f, 45f, 45f, 55f, 80f, 80f)

    private fun label(c: TripCategory) = when (c) {
        TripCategory.PRIVATE -> R.string.cat_private
        TripCategory.TAX -> R.string.cat_tax
        TripCategory.BUSINESS -> R.string.cat_business
    }

    /** "≈ " in front of a PDF value that contains an estimate (never for empty cells). */
    private fun est(g: TripGroup, v: String) = if (g.kwhEstimated && v.isNotEmpty()) "\u2248 $v" else v

    internal fun file(ctx: Context, name: String) = File(ctx.cacheDir, "exports").apply { mkdirs() }.let { File(it, name) }
    private fun ts(t: Long) = Instant.ofEpochSecond(t).atZone(Stats.zone).format(dt)
    private fun n(v: Double?) = v?.let { String.format(Locale.US, "%.1f", it) } ?: ""

    internal fun share(ctx: Context, f: File, mime: String) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        val i = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(i, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
