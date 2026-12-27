package app.plumen.weather

import app.plumen.domain.MyPlaces
import app.plumen.export.PlaceAnswer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The town the phone is in, for the weather on the open vehicle page. Only kept in memory: the name is never stored,
 * logged or part of a report. [saved] finds a name that is already on the phone, [ask] asks for one with the rounded place.
 */
class HereTown(private val saved: suspend (Double, Double) -> String?, private val ask: suspend (Double, Double) -> PlaceAnswer) {
    /** Where the last answer is for, also when the place has no name. */
    private var at: Pair<Double, Double>? = null
    private val _name = MutableStateFlow<String?>(null)
    val name: StateFlow<String?> = _name.asStateFlow()

    /** Without [mayAsk] (new terms not read yet) only what is on the phone. A failed question is asked again the next time. */
    suspend fun update(lat: Double, lon: Double, mayAsk: Boolean) {
        if (at?.let { MyPlaces.distanceM(it.first, it.second, lat, lon) < AGAIN_M } == true) return
        clear()
        val answer = saved(lat, lon)?.let { PlaceAnswer.Name(it) } ?: if (mayAsk) ask(lat, lon) else return
        when (answer) {
            is PlaceAnswer.Name -> _name.value = answer.name
            PlaceAnswer.Nothing -> Unit
            PlaceAnswer.Refused, PlaceAnswer.Unreachable -> return
        }
        at = lat to lon
    }

    fun clear() { at = null; _name.value = null }

    companion object {
        /** Closer to the last question the name stays: the service does not want to be asked regularly. */
        const val AGAIN_M = 2000.0
    }
}
