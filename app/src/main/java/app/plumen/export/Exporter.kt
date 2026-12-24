package app.plumen.export

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import app.plumen.domain.Stats
import app.plumen.domain.TripGroup
import java.io.File
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Exports the trip list as CSV or PDF and opens the share sheet. */
object Exporter {
    private val dt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    /** The file as text; [addresses] adds two columns at the end, so that sheets made for the file before still fit. */
    internal fun csv(groups: List<TripGroup>, addresses: ((TripGroup) -> Pair<String?, String?>)? = null): String = buildString {
        // Excel only reads umlauts right with this mark in front; without addresses there are none.
        if (addresses != null) append('\uFEFF')
        append("start;end;distance_km;kwh;kwh_per_100km;fuel_l;start_odometer;end_odometer;category;merged_trips;estimated")
        append(if (addresses != null) ";start_address;end_address\n" else "\n")
        groups.sortedBy { it.startTs }.forEach { g ->
            val cells = listOf(ts(g.startTs), ts(g.endTs), n(g.distanceKm), n(g.kwh), n(g.kwhPer100), n(g.fuelL),
                n(g.trips.first().startOdo), n(g.trips.last().endOdo), g.category.name.lowercase(), g.count.toString(), if (g.kwhEstimated) "yes" else "no")
            val places = addresses?.invoke(g)?.let { (a, b) -> listOf(quoted(a), quoted(b)) }.orEmpty()
            append((cells + places).joinToString(";")).append('\n')
        }
    }

    /** Text from outside in quotes, and never as a formula. */
    internal fun quoted(s: String?): String {
        if (s.isNullOrEmpty()) return ""
        val safe = if (s.trimStart().firstOrNull() in listOf('=', '+', '-', '@') || s[0] == '\t' || s[0] == '\r') "'$s" else s
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }

    internal fun file(ctx: Context, name: String) = File(ctx.cacheDir, "exports").apply { mkdirs() }.let { File(it, name) }
    private fun ts(t: Long) = Instant.ofEpochSecond(t).atZone(Stats.zone).format(dt)
    private fun n(v: Double?) = v?.let { String.format(Locale.US, "%.1f", it) } ?: ""

    internal fun share(ctx: Context, f: File, mime: String) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        val i = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(i, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
