package app.plumen.domain

import app.plumen.db.Trip
import app.plumen.db.TripCategory
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs

/**
 * Older trips from the CSV file that the brand's own app exports. Its column names are in the language of the
 * phone, so the columns are found by what is in them: a date, two times, two addresses, whole kilometres, the
 * mileage at the end of the trip and the fuel per 100 km. Anything that does not fit completely is refused.
 *
 * Saved trips are never changed. A row that may already be saved is left out, and a trip that the trip history
 * delivers later takes the place of the one from the file ([replaced]).
 */
object TripFile {
    /** [Trip.source] of these trips; [Trip.fileId] says which file they came with. */
    const val SOURCE = "file"
    /** Years of trips are far smaller. */
    const val MAX_BYTES = 5_000_000

    private const val SLACK_SEC = 120L
    private const val SLACK_KM = 1.0
    /** Saved trips one after the other may miss this much between them; more is a trip of its own. */
    private const val ROUNDING_KM = 0.3
    /** So far apart in time that a phone set to another time zone cannot swap two trips. */
    private const val APART_SEC = 26 * 3600L

    enum class Problem { EMPTY, COLUMNS, UNIT, DATES, ORDER, OTHER_CAR }

    data class Row(val start: Long, val end: Long, val km: Double, val odo: Double, val per100: Double?, val from: String?, val to: String?)

    sealed interface Read
    /** The rows with kilometres, oldest first; [zero]: how many had none. */
    data class Rows(val rows: List<Row>, val zero: Int) : Read
    data class Refused(val why: Problem) : Read

    /** What would be added; [saved] and [zero] count the rows that are left out. */
    data class Plan(val fresh: List<Trip>, val saved: Int, val zero: Int, val from: Long, val to: Long)

    // ---------- reading ----------

    private val DATE = Regex("""(\d{1,4})([./-])(\d{1,2})\2(\d{1,4})""")
    private val TIME = Regex("""(\d{1,2}):(\d{2})(?::(\d{2}))?(?:\s*([AaPp])\.?[Mm]\.?)?""")
    /** Three digits after the point could be thousands. */
    private val NUMBER = Regex("""\d{1,7}([.,]\d{1,2})?""")
    private val KM = Regex("""\bkm\b""", RegexOption.IGNORE_CASE)
    private val MILES = Regex("""\b(mi|miles?)\b""", RegexOption.IGNORE_CASE)

    fun read(bytes: ByteArray, zone: ZoneId, now: Long): Read {
        val table = table(decode(bytes)).filter { row -> row.any { it.isNotBlank() } }
        val header = table.firstOrNull() ?: return Refused(Problem.EMPTY)
        val body = table.drop(1).ifEmpty { return Refused(Problem.EMPTY) }
        val width = body.maxOf { it.size }
        fun cell(row: List<String>, i: Int) = row.getOrNull(i)?.trim().orEmpty()
        fun all(i: Int, r: Regex) = body.all { r.matches(cell(it, i)) }

        val date = (0 until width).firstOrNull { all(it, DATE) } ?: return Refused(Problem.COLUMNS)
        val times = (date + 1 until width).filter { all(it, TIME) }
        if (times.size < 2) return Refused(Problem.COLUMNS)
        val (start, end) = times
        val km = (end + 1 until width - 1).firstOrNull { all(it, NUMBER) && all(it + 1, NUMBER) } ?: return Refused(Problem.COLUMNS)
        val odo = km + 1
        val units = listOf(cell(header, km), cell(header, odo))
        if (units.none { KM.containsMatchIn(it) } || units.any { MILES.containsMatchIn(it) }) return Refused(Problem.UNIT)
        val per100 = (odo + 1).takeIf { "l/100" in cell(header, it).lowercase().replace(" ", "") }
        val lasted = times.getOrNull(2)?.takeIf { it < km }
        val places = (end + 1 until km).filter { it != lasted }.takeIf { it.size == 2 }

        // Day or month first: only one of them may fit the whole file.
        val dates = body.map { DATE.matchEntire(cell(it, date))!!.destructured }
        val orders = when {
            dates.all { (a) -> a.length == 4 } -> listOf(Order.YMD)
            dates.all { (_, dot) -> dot == "." } -> listOf(Order.DMY)
            else -> listOf(Order.DMY, Order.MDY)
        }
        var valid = false
        val fits = orders.mapNotNull { order ->
            val rows = body.mapIndexed { i, r ->
                val (a, _, b, c) = dates[i]
                val day = order.date(a, b, c) ?: return@mapNotNull null
                val (from, to) = span(day, time(cell(r, start)) ?: return@mapNotNull null, time(cell(r, end)) ?: return@mapNotNull null, lasted?.let { time(cell(r, it)) }?.toSecondOfDay(), zone)
                Row(from, to, number(cell(r, km)), number(cell(r, odo)), per100?.let { c1 -> cell(r, c1).takeIf(NUMBER::matches)?.let(::number) }?.takeIf { it > 0 },
                    places?.let { text(cell(r, it[0])) }, places?.let { text(cell(r, it[1])) })
            }.distinct().sortedWith(compareBy({ it.start }, { it.odo }))
            if (rows.any { it.start > now + 86400 }) return@mapNotNull null
            valid = true
            rows.takeIf { rising(it) }
        }.distinct()
        val rows = fits.singleOrNull() ?: return Refused(if (fits.isEmpty() && valid) Problem.ORDER else Problem.DATES)
        val (driven, none) = rows.partition { it.km > 0 }
        return if (driven.isEmpty()) Refused(Problem.EMPTY) else Rows(driven, none.size)
    }

    private enum class Order {
        DMY, MDY, YMD;

        fun date(a: String, b: String, c: String): LocalDate? {
            val (y, m, d) = when (this) { DMY -> Triple(c, b, a); MDY -> Triple(c, a, b); YMD -> Triple(a, b, c) }
            val year = when (y.length) { 2 -> 2000 + y.toInt(); 4 -> y.toInt(); else -> return null }
            return runCatching { LocalDate.of(year, m.toInt(), d.toInt()) }.getOrNull()
        }
    }

    /** Both numbers are whole kilometres, so a trip may seem to start 1 km before the end of the last one. */
    private fun rising(rows: List<Row>) = rows.zipWithNext().all { (a, b) -> b.odo >= a.odo && b.odo - b.km >= a.odo - SLACK_KM }

    private fun time(s: String): LocalTime? {
        val (h, m, sec, half) = TIME.matchEntire(s)?.destructured ?: return null
        val hour = h.toInt().let { if (half.isEmpty()) it else if (it !in 1..12) return null else it % 12 + if (half.equals("p", true)) 12 else 0 }
        return runCatching { LocalTime.of(hour, m.toInt(), sec.ifEmpty { "0" }.toInt()) }.getOrNull()
    }

    /**
     * Start and end. An end before the start is on the next day. In the hour that comes twice in autumn, the
     * times that fit how long the trip [lasted] count, otherwise the shortest way from one to the other.
     */
    private fun span(day: LocalDate, start: LocalTime, end: LocalTime, lasted: Int?, zone: ZoneId): Pair<Long, Long> {
        fun both(d: LocalDate, t: LocalTime) = ZonedDateTime.of(d, t, zone).let { listOf(it.withEarlierOffsetAtOverlap().toEpochSecond(), it.withLaterOffsetAtOverlap().toEpochSecond()) }.distinct()
        val ends = both(day, end) + both(day.plusDays(1), end)
        return both(day, start).flatMap { s -> ends.filter { it >= s }.map { s to it } }.minBy { (s, e) -> if (lasted == null) e - s else abs(e - s - lasted) }
    }

    private fun number(s: String) = s.replace(',', '.').toDouble()
    private fun text(s: String) = s.replace(Regex("""\s+"""), " ").take(200).ifEmpty { null }

    private fun decode(b: ByteArray): String = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(b)).toString()
    } catch (_: CharacterCodingException) { String(b, Charset.forName("windows-1252")) }.removePrefix("\uFEFF")

    /** The cells, divided by whatever the first line uses most; quoted ones may contain it and line breaks. */
    private fun table(s: String): List<List<String>> {
        val first = s.lineSequence().firstOrNull { it.isNotBlank() } ?: return emptyList()
        val by = listOf(';', ',', '\t').maxBy { c -> first.count { it == c } }
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                quoted && c == '"' && s.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                c == '"' && (quoted || cell.isBlank()) -> { quoted = !quoted; if (quoted) cell.clear() }
                quoted -> cell.append(c)
                c == by -> { row += cell.toString(); cell.clear() }
                c == '\n' || c == '\r' -> { row += cell.toString(); cell.clear(); rows += row; row = mutableListOf() }
                else -> cell.append(c)
            }
            i++
        }
        row += cell.toString()
        return rows.apply { add(row) }
    }

    // ---------- comparing ----------

    /** The rows that [saved] (all trips of the car) does not have yet; null when the file belongs to another car. [odoNow]: its mileage, reported at [odoAt]; it only says something about trips before that. */
    fun plan(file: Rows, saved: List<Trip>, vehicleId: String, odoNow: Double?, odoAt: Long?, id: Long): Plan? {
        val rows = file.rows
        if (odoNow != null && odoAt != null && rows.any { it.end <= odoAt && it.odo > odoNow + SLACK_KM }) return null
        val known = saved.filter { it.source != SOURCE && it.startOdo != null && it.endOdo != null }
        // Earlier trips have less on the clock, later ones more.
        if (rows.any { r -> known.any { t -> (t.endTs < r.start - APART_SEC && t.endOdo!! > r.odo + SLACK_KM) || (t.startTs > r.end + APART_SEC && t.startOdo!! < r.odo - r.km - SLACK_KM) } }) return null
        val driven = ranges(saved)
        val fresh = rows.map { r ->
            Trip(
                vehicleId = vehicleId, startTs = r.start, endTs = r.end, distanceKm = r.km, startOdo = r.odo - r.km, endOdo = r.odo,
                fuelL = r.per100?.let { Math.round(it * r.km) / 100.0 }, avgSpeed = TripImporter.speed(r.km, r.end - r.start),
                source = SOURCE, startAddress = r.from, endAddress = r.to, fileId = id,
            )
        }.filterNot { isIn(it, saved, driven) }
        return Plan(fresh, rows.size - fresh.size, file.zero, rows.first().start, rows.last().end)
    }

    /** Trips from files that the others have by now, and those of the others that take over Tax or Business. */
    data class Replaced(val delete: List<Trip>, val update: List<Trip>)

    fun replaced(files: List<Trip>, others: List<Trip>): Replaced {
        if (files.isEmpty()) return Replaced(emptyList(), emptyList())
        val driven = ranges(others)
        val gone = files.filter { isIn(it, others, driven) }
        val marked = gone.filter { it.category != TripCategory.PRIVATE }
        val update = others.filter { it.category == TripCategory.PRIVATE }.mapNotNull { t ->
            marked.firstOrNull { sameTime(t, it) || sameWay(t, it) }?.let { t.copy(category = it.category) }
        }
        return Replaced(gone, update)
    }

    /** By time, or by kilometres: in what the others cover, give or take 1 km, and for the most part really in it, not only next to it. */
    private fun isIn(t: Trip, saved: List<Trip>, driven: List<Pair<Double, Double>>): Boolean {
        val a = t.startOdo; val b = t.endOdo
        return a != null && b != null && driven.any { a >= it.first - SLACK_KM && b <= it.second + SLACK_KM && minOf(b, it.second) - maxOf(a, it.first) > (b - a) / 2 } || saved.any { sameTime(it, t) }
    }

    /** At least half of the shorter one is in both, with two minutes to spare: the file only has minutes. */
    private fun sameTime(saved: Trip, t: Trip): Boolean {
        val overlap = minOf(saved.endTs + SLACK_SEC, maxOf(t.endTs, t.startTs + 1)) - maxOf(saved.startTs - SLACK_SEC, t.startTs)
        return overlap > 0 && overlap * 2 >= minOf(saved.durationSec + 2 * SLACK_SEC, t.durationSec)
    }

    /** More than half of the kilometres of [t] belong to [file]; a very short one could only seem to, as the file has whole kilometres. */
    private fun sameWay(t: Trip, file: Trip): Boolean {
        val a = t.startOdo; val b = t.endOdo; val c = file.startOdo; val d = file.endOdo
        return a != null && b != null && c != null && d != null && b - a > 2 * SLACK_KM && minOf(b, d) - maxOf(a, c) > (b - a) / 2
    }

    /** The mileage that [trips] cover together, without the small gaps of rounding. */
    private fun ranges(trips: List<Trip>): List<Pair<Double, Double>> {
        val out = mutableListOf<Pair<Double, Double>>()
        trips.mapNotNull { t -> t.startOdo?.let { a -> t.endOdo?.let { a to it } } }.sortedBy { it.first }.forEach { (a, b) ->
            val last = out.lastOrNull()
            if (last != null && a <= last.second + ROUNDING_KM) out[out.lastIndex] = last.first to maxOf(last.second, b) else out += a to b
        }
        return out
    }
}
