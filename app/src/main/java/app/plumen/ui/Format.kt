package app.plumen.ui

import android.text.format.DateUtils
import app.plumen.core.wordLocale
import app.plumen.data.Units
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
    /** For days and months, see [wordLocale]. */
    private val words: Locale get() = wordLocale()

    fun n(v: Double?, digits: Int = 0): String = v?.let { String.format(loc, "%,.${digits}f", it) } ?: "–"
    /** Charging power worked out from the battery level: "≈ 2.8 kW", from 20 kW on without a decimal. Never broken in two. */
    fun aboutKw(kw: Double) = "\u2248\u00a0" + n(kw, if (kw < 19.95) 1 else 0) + "\u00a0kW"
    /** A battery size worked out from the charges: "\u2248 38 kWh", only whole ones. Never broken in two. */
    fun aboutKwh(kwh: Double) = "\u2248\u00a0" + n(kwh) + "\u00a0kWh"
    /** Kilometres in the chosen unit: "12.4 km", "7.7 mi"; [dist] is the number alone. */
    fun km(v: Double?, digits: Int = 0) = if (v == null) "–" else dist(v, digits) + " " + Units.distance.short
    fun dist(km: Double?, digits: Int = 0) = n(km?.let { Units.dist(it) }, digits)
    fun speed(kmh: Double?) = if (kmh == null) "–" else dist(kmh) + " " + Units.distance.speed
    /** Consumption from kWh/100 km: "16.8", "3.7" with miles; [useUnit] adds the short unit. */
    fun use(per100: Double?) = n(per100?.let { Units.use(it) }, 1)
    fun useUnit(per100: Double?) = use(per100) + " " + Units.distance.use
    /** Fuel stays per 100 km, also with miles; there the unit says so in full. */
    val fuelUse get() = if (Units.miles) "L/100 km" else "L/100"
    /** Coordinates as maps show them: "48.1374, 11.5755" (always with a point). */
    fun coords(lat: Double, lon: Double) = String.format(Locale.US, "%.4f, %.4f", lat, lon)
    fun pct(v: Double?) = if (v == null) "–" else n(v) + " %"
    fun kwh(v: Double?, digits: Int = 1) = if (v == null) "–" else n(v, digits) + " kWh"
    fun litres(v: Double?, digits: Int = 1) = if (v == null) "–" else n(v, digits) + " L"
    /** An amount in the chosen currency: "23.90 €", "£23.90". */
    fun money(v: Double?, digits: Int = 2, c: app.plumen.data.Currency = Units.currency): String {
        if (v == null) return "–"
        return if (!c.inFront) n(v, digits) + " " + c.symbol else (if (v < 0) "−" else "") + c.symbol + n(abs(v), digits)
    }
    /** An amount to type on in a field: "189", "189,5", without marks between the thousands. */
    fun plain(v: Double): String = if (v % 1.0 == 0.0) "%.0f".format(Locale.ROOT, v) else String.format(loc, "%.2f", v)
    /** An amount whose unit stands small behind it; null when the symbol is already in front. */
    fun moneyParts(v: Double?): Pair<String, String?> =
        if (v == null) "–" to null else if (Units.currency.inFront) money(v) to null else n(v, 2) to Units.currency.symbol
    /** A price: "0.25 €/kWh", "£0.25/kWh". */
    fun price(v: Double?, per: String = "kWh") = if (v == null) "–" else money(v) + "/" + per
    /** On a small button, without the kWh: "0.39 €", and "0.385 €" where the third digit counts. */
    fun shortPrice(v: Double) = money(v, if (abs(v * 100 - Math.round(v * 100)) < 0.05) 2 else 3)
    /** Its unit alone: "€/kWh". */
    fun priceUnit(per: String = "kWh") = Units.currency.symbol + "/" + per
    /** The price of a kWh in hundredths: "24.5 ct/kWh", "24.5 p/kWh". */
    fun cents(v: Double?) = if (v == null) "–" else n(v * 100, 1) + " " + Units.currency.cent + "/kWh"
    fun signedPct(v: Double?) = if (v == null) "–" else (if (v >= 0) "+" else "−") + n(abs(v)) + " %"

    fun time(ts: Long?): String = ts?.let {
        Instant.ofEpochSecond(it).atZone(Stats.zone).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(loc))
    } ?: "–"

    /** [time], with the day of the week when it is not today: "14:30", "Sat 02:10". */
    fun clock(ts: Long, now: Long = System.currentTimeMillis() / 1000): String {
        fun day(t: Long) = Instant.ofEpochSecond(t).atZone(Stats.zone).toLocalDate()
        return if (day(ts) == day(now)) time(ts) else day(ts).format(DateTimeFormatter.ofPattern("EEE", words)).trimEnd('.') + "\u00a0" + time(ts)
    }
    fun clock(c: app.plumen.domain.ChargeAt): String = (if (c.about) "\u2248\u00a0" else "") + clock(c.at)
    /** "80 % at 14:30", or "full at 15:10". */
    fun chargeAt(ctx: android.content.Context, c: app.plumen.domain.ChargeAt): String =
        if (c.level < 100) ctx.getString(app.plumen.R.string.limit_reached_at, c.level, clock(c)) else ctx.getString(app.plumen.R.string.full_at_short, clock(c))

    fun date(d: LocalDate): String = d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(words))
    fun shortDate(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern(when (words.language) { "de" -> "d.M."; "fr", "pt" -> "d MMM"; else -> "MMM d" }, words))
    /** One day, with the year only when it is another one: "24 Dec", "24. Dez.", "24 déc.". */
    fun day(d: LocalDate, today: LocalDate = LocalDate.now(Stats.zone)): String =
        d.format(DateTimeFormatter.ofPattern((if (words.language == "de") "d. MMM" else "d MMM") + if (d.year == today.year) "" else " yyyy", words))
    /** Size of stored data: "489 KB", "3.1 MB". */
    fun size(bytes: Long): String {
        val (k, m) = if (words.language == "fr") "Ko" to "Mo" else "KB" to "MB"
        return if (bytes < 999_500) n((bytes / 1000.0).coerceAtLeast(if (bytes > 0) 1.0 else 0.0)) + "\u00a0" + k else n(bytes / 1e6, 1) + "\u00a0" + m
    }
    /** Days of one month: "21–27 Dec", "21.–27.12."; a single one like "21 Dec". */
    fun days(from: LocalDate, to: LocalDate): String {
        val de = words.language == "de"
        val end = to.format(DateTimeFormatter.ofPattern(if (de) "d.M." else "d MMM", words))
        return if (from == to) end else "" + from.dayOfMonth + (if (de) "." else "") + "–" + end
    }
    /** A day as a title: "Thursday 17 Dec", "Donnerstag, 17. Dez.". */
    fun dayTitle(d: LocalDate): String =
        d.format(DateTimeFormatter.ofPattern(if (words.language == "de") "EEEE, d. MMM" else "EEEE d MMM", words)).replaceFirstChar { it.titlecase(words) }
    fun dateTime(ts: Long?): String = ts?.let {
        val at = Instant.ofEpochSecond(it).atZone(Stats.zone)
        if (words != loc) date(at.toLocalDate()) + ", " + time(it)
        else at.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(loc))
    } ?: "–"
    fun weekday(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("EEE", words))
    /** A day in a narrow column: "Tue 1 Dec", "Di 01.12.", "mar. 1 déc.". */
    fun listDay(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern(if (words.language == "de") "EE dd.MM." else "EEE d MMM", words))
    /** A day of any year: "19 Dec 2026", "19. Dez. 2026". */
    fun fullDay(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern(if (words.language == "de") "d. MMM yyyy" else "d MMM yyyy", words))
    /** "Jun 2028" */
    fun monthYear(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("MMM yyyy", words))
    /** A month below a bar: "Dec 26". */
    fun monthShort(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("LLL yy", words))
    fun monthName(month: Int): String = LocalDate.of(2000, month, 1).format(DateTimeFormatter.ofPattern("LLLL", words))
    fun month(year: Int, month: Int): String = LocalDate.of(year, month, 1).format(DateTimeFormatter.ofPattern("LLLL yyyy", words))

    /** "3 minutes ago"; [justNow] in the first minute. */
    fun ago(ts: Long?, justNow: String, now: Long = System.currentTimeMillis()): String = ts?.let {
        if (now - it * 1000 < DateUtils.MINUTE_IN_MILLIS) justNow
        else if (words != loc) agoInEnglish(it, now / 1000)
        else DateUtils.getRelativeTimeSpanString(it * 1000, now, DateUtils.MINUTE_IN_MILLIS).toString()
    } ?: "–"

    /** How old the car's last report is: "updated 9 hours ago", so that it is not taken for the time it has been parked. Null without a report. */
    fun updated(ts: Long?, justNow: String, now: Long = System.currentTimeMillis(), pattern: (String) -> String): String? {
        if (ts == null) return null
        if (now - ts * 1000 < DateUtils.MINUTE_IN_MILLIS) return justNow
        // "Vor 9 Stunden", "Yesterday": here it stands inside a line. After a week it is a date.
        val text = ago(ts, justNow, now)
        return pattern(if (now - ts * 1000 < 7 * DateUtils.DAY_IN_MILLIS) text.replaceFirstChar { it.lowercase(words) } else text)
    }

    /** Android writes "2 hours ago" only in the language of the phone. */
    private fun agoInEnglish(ts: Long, now: Long): String {
        fun day(t: Long) = Instant.ofEpochSecond(t).atZone(Stats.zone).toLocalDate()
        fun text(n: Long, unit: String) = "$n $unit" + (if (n == 1L) "" else "s") + " ago"
        val sec = now - ts
        return when {
            sec < 3600 -> text(sec / 60, "minute")
            sec < 86400 -> text(sec / 3600, "hour")
            sec < 7 * 86400 -> (day(now).toEpochDay() - day(ts).toEpochDay()).coerceAtLeast(1).let { if (it == 1L) "Yesterday" else text(it, "day") }
            else -> date(day(ts))
        }
    }

    fun duration(sec: Long): String {
        val m = (sec / 60.0).roundToInt()
        return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
    }

    /** Rounded to [minutes], for times that are only known roughly: "1 h", "1 h 20 min". */
    fun about(sec: Long, minutes: Int): String {
        val m = (sec / 60.0 / minutes).roundToInt().coerceAtLeast(1) * minutes
        return if (m >= 60) "${m / 60}\u00a0h" + (if (m % 60 > 0) "\u00a0${m % 60}\u00a0min" else "") else "$m\u00a0min"
    }

    /** For narrow tiles: "1 h 48" instead of "1 h 48 min", "9 h 09" instead of "9 h 9 min". */
    fun durationShort(sec: Long): String {
        val m = (sec / 60.0).roundToInt()
        return if (m >= 60) "${m / 60} h ${"%02d".format(Locale.ROOT, m % 60)}" else "$m min"
    }
}
