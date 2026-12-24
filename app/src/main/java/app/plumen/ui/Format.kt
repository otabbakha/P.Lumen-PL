package app.plumen.ui

import android.text.format.DateUtils
import app.plumen.domain.Stats
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Number/date formatting, locale-aware (decimal comma in German). */
object Fmt {
    /** "≈ " in front of a value that contains energy calculated from the battery level. */
    fun approx(estimated: Boolean, text: String): String = if (estimated) "\u2248 $text" else text

    private val loc: Locale get() = Locale.getDefault()

    fun n(v: Double?, digits: Int = 0): String = v?.let { String.format(loc, "%,.${digits}f", it) } ?: "–"
    fun km(v: Double?, digits: Int = 0) = if (v == null) "–" else n(v, digits) + " km"
    /** Coordinates as maps show them: "48.1374, 11.5755" (always with a point). */
    fun coords(lat: Double, lon: Double) = String.format(Locale.US, "%.4f, %.4f", lat, lon)
    fun pct(v: Double?) = if (v == null) "–" else n(v) + " %"
    fun kwh(v: Double?, digits: Int = 1) = if (v == null) "–" else n(v, digits) + " kWh"
    fun litres(v: Double?, digits: Int = 1) = if (v == null) "–" else n(v, digits) + " L"
    fun euro(v: Double?, digits: Int = 2) = if (v == null) "–" else n(v, digits) + " €"
    fun signedPct(v: Double?) = if (v == null) "–" else (if (v >= 0) "+" else "−") + n(abs(v)) + " %"

    fun time(ts: Long?): String = ts?.let {
        Instant.ofEpochSecond(it).atZone(Stats.zone).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(loc))
    } ?: "–"

    fun date(d: LocalDate): String = d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(loc))
    fun shortDate(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern(when (loc.language) { "de" -> "d.M."; "fr" -> "d MMM"; else -> "MMM d" }, loc))
    /** One day, with the year only when it is another one: "24 Dec", "24. Dez.", "24 déc.". */
    fun day(d: LocalDate, today: LocalDate = LocalDate.now(Stats.zone)): String =
        d.format(DateTimeFormatter.ofPattern((if (loc.language == "de") "d. MMM" else "d MMM") + if (d.year == today.year) "" else " yyyy", loc))
    /** Size of stored data: "489 KB", "3.1 MB". */
    fun size(bytes: Long): String {
        val (k, m) = if (loc.language == "fr") "Ko" to "Mo" else "KB" to "MB"
        return if (bytes < 999_500) n((bytes / 1000.0).coerceAtLeast(if (bytes > 0) 1.0 else 0.0)) + "\u00a0" + k else n(bytes / 1e6, 1) + "\u00a0" + m
    }
    /** Days of one month: "21–27 Dec", "21.–27.12."; a single one like "21 Dec". */
    fun days(from: LocalDate, to: LocalDate): String {
        val de = loc.language == "de"
        val end = to.format(DateTimeFormatter.ofPattern(if (de) "d.M." else "d MMM", loc))
        return if (from == to) end else "" + from.dayOfMonth + (if (de) "." else "") + "–" + end
    }
    /** A day as a title: "Thursday 17 Dec", "Donnerstag, 17. Dez.". */
    fun dayTitle(d: LocalDate): String =
        d.format(DateTimeFormatter.ofPattern(if (loc.language == "de") "EEEE, d. MMM" else "EEEE d MMM", loc)).replaceFirstChar { it.titlecase(loc) }
    fun dateTime(ts: Long?): String = ts?.let {
        Instant.ofEpochSecond(it).atZone(Stats.zone).format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(loc))
    } ?: "–"
    fun weekday(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("EEE", loc))
    fun monthName(month: Int): String = LocalDate.of(2000, month, 1).format(DateTimeFormatter.ofPattern("LLLL", loc))
    fun month(year: Int, month: Int): String = LocalDate.of(year, month, 1).format(DateTimeFormatter.ofPattern("LLLL yyyy", loc))

    /** "3 min ago" style, localised by the platform. */
    fun ago(ts: Long?): String = ts?.let {
        DateUtils.getRelativeTimeSpanString(it * 1000, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
    } ?: "–"

    fun duration(sec: Long): String {
        val m = (sec / 60.0).roundToInt()
        return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
    }
}
