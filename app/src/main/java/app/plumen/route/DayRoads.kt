package app.plumen.route

import android.content.Context
import app.plumen.api.Http
import app.plumen.domain.DayPlan
import app.plumen.domain.MyPlaces
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Roads for the trips of a day. The car only reports where a trip starts and ends, so the way
 * between is a calculated one, and only shown when its length fits the driven kilometres.
 */
object DayRoads {
    /** One suggested way: its length and its points as the service sent them (polyline6). */
    data class Way(val km: Double, val line: String)

    /** The difference to the driven kilometres is at most a tenth, or 1 km on short trips. */
    fun fits(roadKm: Double, drivenKm: Double): Boolean = kotlin.math.abs(roadKm - drivenKm) <= maxOf(1.0, drivenKm * 0.1)

    /** The first way that fits; the service sends the best one first and then its alternatives. */
    fun choose(ways: List<Way>, drivenKm: Double): Way? = ways.firstOrNull { fits(it.km, drivenKm) }

    /**
     * The answers, kept on this phone: one small file for each leg, its positions in the name. An
     * empty one says that the service knows no road there. [ask] gives null when nothing was answered.
     */
    class Store(private val dir: File, private val ask: suspend (from: DayPlan.Point, to: DayPlan.Point) -> List<Way>?) {
        private class Entry(val from: DayPlan.Point, val to: DayPlan.Point, val file: File)
        private var entries: MutableList<Entry>? = null
        private val lock = Mutex()

        private fun all(): MutableList<Entry> = entries ?: dir.listFiles().orEmpty().mapNotNull { f ->
            val n = f.name.removeSuffix(END).split("_").mapNotNull { it.toDoubleOrNull() }
            if (f.name.endsWith(END) && n.size == 4) Entry(DayPlan.Point(n[0], n[1]), DayPlan.Point(n[2], n[3]), f) else null
        }.toMutableList().also { entries = it }

        private fun near(a: DayPlan.Point, b: DayPlan.Point) = MyPlaces.distanceM(a.lat, a.lon, b.lat, b.lon) <= NEAR_M

        private fun saved(leg: DayPlan.Leg): List<Way>? {
            val e = all().firstOrNull { near(it.from, leg.from) && near(it.to, leg.to) } ?: return null
            return runCatching {
                e.file.readLines().filter { it.isNotBlank() }.map { Way(it.substringBefore(' ').toDouble(), it.substringAfter(' ')) }
            }.getOrNull()
        }

        /** What is already known about [leg]; null when it was never asked. */
        suspend fun known(leg: DayPlan.Leg): List<Way>? = withContext(Dispatchers.IO) { lock.withLock { saved(leg) } }

        /** As [known], otherwise asked once and kept. Null: no answer now, to be asked again another time. */
        suspend fun ways(leg: DayPlan.Leg): List<Way>? = withContext(Dispatchers.IO) {
            lock.withLock {
                saved(leg) ?: ask(leg.from, leg.to)?.also { ways ->
                    runCatching {
                        dir.mkdirs()
                        val name = String.format(Locale.US, "%.5f_%.5f_%.5f_%.5f", leg.from.lat, leg.from.lon, leg.to.lat, leg.to.lon) + END
                        val part = File(dir, "$name.part")
                        part.writeText(ways.joinToString("\n") { "${it.km} ${it.line}" })
                        val file = File(dir, name)
                        if (part.renameTo(file)) all().run { removeAll { it.file == file }; add(Entry(leg.from, leg.to, file)) }
                    }
                }
            }
        }

        private companion object {
            const val END = ".road"
            /** The car parks a little differently every day; the same leg need not be asked again for that. */
            const val NEAR_M = 60.0
        }
    }

    private var store: Store? = null
    private var last = 0L

    /** At most one request per second, as the service asks for. */
    fun store(ctx: Context): Store = store ?: Store(File(ctx.applicationContext.filesDir, "roads")) { from, to ->
        val wait = 1100 - (System.currentTimeMillis() - last)
        if (wait > 0) delay(wait)
        last = System.currentTimeMillis()
        Routing.ways(from, to)
    }.also { store = it }
}
