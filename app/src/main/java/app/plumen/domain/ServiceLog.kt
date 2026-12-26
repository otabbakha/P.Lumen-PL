package app.plumen.domain

import androidx.annotation.StringRes
import app.plumen.R
import app.plumen.core.AppJson
import app.plumen.data.Currency
import app.plumen.db.Trip
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.time.LocalDate

/** What can be done on a car, in the order it is offered. Saved by name. */
enum class ServiceWork(@StringRes val label: Int) {
    REGULAR(R.string.svc_regular), BRAKES(R.string.svc_brakes), TYRES(R.string.svc_tyres), BATTERY_12V(R.string.battery_12v), AIR_CON(R.string.svc_air),
    INSPECTION(R.string.svc_inspection), BRAKE_FLUID(R.string.svc_brake_fluid), OIL(R.string.svc_oil), OTHER(R.string.svc_other)
}

/**
 * One entry of the user's own service log. Stays on the phone and in the backup; workshop and note
 * never go into a report or the app log. The cost counts nowhere else.
 */
@Serializable
data class ServiceEntry(
    val id: String,
    /** "2026-12-19" */
    val date: String,
    /** Always kilometres; null when not filled in. */
    val km: Double? = null,
    /** Names of [ServiceWork]; one from a newer version stays saved, but is not shown. */
    val work: List<String> = emptyList(),
    val workshop: String = "",
    val cost: Double? = null,
    /** Name of the [Currency] when the cost was entered; never converted. */
    val currency: String? = null,
    val note: String = "",
    /** Remind this many years after [date]; 0 = off. */
    val remindYears: Int = 0,
    /** The due day the reminder was already shown for. */
    val reminded: String? = null,
    /** When it was last saved (seconds): of two versions the newer one counts. */
    val changed: Long = 0,
) {
    val day: LocalDate? get() = runCatching { LocalDate.parse(date) }.getOrNull()
    val works: List<ServiceWork> get() = ServiceWork.entries.filter { it.name in work }
    val due: LocalDate? get() = if (remindYears > 0) day?.plusYears(remindYears.toLong()) else null
    val money: Currency? get() = Currency.entries.firstOrNull { it.name == currency }
}

object ServiceLog {
    /** kv key, followed by the vehicle; kv rows go into the backup. */
    const val KEY = "service_log:"
    const val REMIND_DAYS = 30L
    val YEARS = listOf(0, 1, 2, 3, 4)

    fun decode(json: String?): List<ServiceEntry> = read(json).orEmpty()

    /** Null when [json] cannot be read; then it must not be written over. */
    private fun read(json: String?): List<ServiceEntry>? =
        if (json.isNullOrEmpty()) emptyList() else runCatching { AppJson.decodeFromString(ListSerializer(ServiceEntry.serializer()), json) }.getOrNull()

    fun readable(json: String?): Boolean = read(json) != null

    /** "189", "189,50", "1.234,56": the last mark with one or two digits behind it is the decimal one. Null when it is no amount. */
    fun amount(text: String): Double? {
        val t = text.trim()
        val at = t.indexOfLast { it == ',' || it == '.' }
        val decimal = at >= 0 && t.length - at - 1 in 0..2
        val whole = (if (decimal) t.take(at) else t).filter(Char::isDigit)
        val rest = if (decimal) t.drop(at + 1) else ""
        return "${whole.ifEmpty { "0" }}.${rest.ifEmpty { "0" }}".toDoubleOrNull().takeIf { t.any(Char::isDigit) }
    }

    fun encode(list: List<ServiceEntry>): String = AppJson.encodeToString(ListSerializer(ServiceEntry.serializer()), list)

    /** Newest first. */
    fun sorted(list: List<ServiceEntry>): List<ServiceEntry> = list.sortedWith(compareByDescending<ServiceEntry> { it.date }.thenByDescending { it.changed })

    fun put(list: List<ServiceEntry>, e: ServiceEntry): List<ServiceEntry> = sorted(list.filterNot { it.id == e.id } + e)

    fun remove(list: List<ServiceEntry>, id: String): List<ServiceEntry> = list.filterNot { it.id == id }

    /** Both logs in one, for restoring a backup: nothing is lost, and of the same entry the version saved last counts. */
    fun merge(here: String?, backup: String): String {
        val mine = read(here) ?: return backup
        val other = read(backup) ?: return here ?: backup
        return encode(sorted((mine + other).groupBy { it.id }.values.map { same -> same.maxBy { it.changed } }))
    }

    /** What of [e] is still to be done again: not what a newer entry has. "Other" can be anything, so it stays. */
    fun open(e: ServiceEntry, all: List<ServiceEntry>): List<ServiceWork> {
        if (e.due == null) return emptyList()
        val newer = sorted(all).takeWhile { it.id != e.id }.flatMap { it.works }
        return e.works.filter { it == ServiceWork.OTHER || it !in newer }
    }

    /** The entries to remind of now, each once for its due day. */
    fun toRemind(all: List<ServiceEntry>, today: LocalDate): List<ServiceEntry> = all.filter { e ->
        val due = e.due ?: return@filter false
        e.reminded != due.toString() && !today.isBefore(due.minusDays(REMIND_DAYS)) && open(e, all).isNotEmpty()
    }

    /** The mileage on [day]: what the car reports now for today, else the end of the last trip up to that day (only about right). */
    fun mileageOn(day: LocalDate, today: LocalDate, now: Double?, trips: List<Trip>): Mileage? {
        if (day >= today) return now?.let { Mileage(it, about = false) }
        return trips.filter { it.endOdo != null && Stats.date(it.endTs) <= day }.maxByOrNull { it.endTs }?.endOdo?.let { Mileage(it, about = true) }
    }

    data class Mileage(val km: Double, val about: Boolean)
}

/** The car's own service counter was set back: noticed when the way and the time to the next service jump up. */
object ServiceReset {
    /** kv key, followed by the vehicle. A "raw:" entry: not in backups. "seen" waits for a second reading, "done" was answered. */
    const val KEY = "raw:service_reset:"
    /** Rises that a new estimate of the car does not reach. */
    const val MIN_KM = 5_000.0
    const val MIN_DAYS = 120.0

    @Serializable
    data class Found(val date: String, val km: Double?, val confirmed: Boolean = false, val answered: Boolean = false)

    fun decode(json: String?): Found? = json?.let { runCatching { AppJson.decodeFromString(Found.serializer(), it) }.getOrNull() }
    fun encode(f: Found): String = AppJson.encodeToString(Found.serializer(), f)

    /** Both values must jump when the car reports both. One reading of nothing but zeros is not a counter. */
    fun jumped(oldKm: Double?, oldDays: Double?, newKm: Double?, newDays: Double?): Boolean {
        if ((oldKm ?: 0.0) == 0.0 && (oldDays ?: 0.0) == 0.0) return false
        val km = if (oldKm != null && newKm != null) newKm - oldKm >= MIN_KM else null
        val days = if (oldDays != null && newDays != null) newDays - oldDays >= MIN_DAYS else null
        return listOfNotNull(km, days).let { it.isNotEmpty() && it.all { up -> up } }
    }

    /** [before] after a new reading: a jump counts once the next reading does not fall back again. */
    fun next(before: Found?, oldKm: Double?, oldDays: Double?, newKm: Double?, newDays: Double?, today: LocalDate, odometer: Double?): Found? = when {
        // An answer without values says nothing.
        newKm == null && newDays == null -> before
        jumped(oldKm, oldDays, newKm, newDays) -> Found(today.toString(), odometer)
        before == null || before.confirmed || before.answered -> before
        jumped(newKm, newDays, oldKm, oldDays) -> null
        else -> before.copy(confirmed = true)
    }

    /** To ask about: not answered yet, and the log has no regular service from around then. */
    fun open(f: Found?, log: List<ServiceEntry>): Found? {
        val day = f?.takeIf { it.confirmed && !it.answered }?.let { runCatching { LocalDate.parse(it.date) }.getOrNull() } ?: return null
        return f.takeIf { log.none { e -> ServiceWork.REGULAR in e.works && e.day?.let { it >= day.minusDays(30) } == true } }
    }
}
