package app.plumen.route

/**
 * The energy (kWh) from the start to each point of the route: [kwh] at the distances [km], straight lines
 * in between. It may fall on the way down a hill.
 */
@kotlinx.serialization.Serializable
class RouteEnergy(private val km: DoubleArray, private val kwh: DoubleArray) {
    init { require(km.size == kwh.size && km.size >= 2) }

    val end: Double get() = km.last()

    private fun at(x: Double): Double {
        if (x <= km.first()) return kwh.first()
        val i = km.indexOfFirst { it >= x }
        // Beyond the last point it goes on as before.
        val hi = if (i < 0) km.lastIndex else i
        val span = km[hi] - km[hi - 1]
        if (span <= 0) return kwh[hi]
        return kwh[hi - 1] + (kwh[hi] - kwh[hi - 1]) * (x - km[hi - 1]) / span
    }

    fun between(from: Double, to: Double): Double = at(to) - at(from)

    /** What has to be in the battery at [from] to get to [to]: more than [between] when a hill lies in the way. */
    fun needed(from: Double, to: Double): Double {
        var top = at(to)
        // Plain loop: the route planner asks this for every station again and again.
        for (i in km.indices) {
            if (km[i] >= to) break
            if (km[i] > from && kwh[i] > top) top = kwh[i]
        }
        return (top - at(from)).coerceAtLeast(0.0)
    }

    /** The point (km from the start of the route) where [budget] kWh from [from] on are used up; past [end] when it lasts longer. */
    fun reach(from: Double, budget: Double): Double {
        val limit = at(from) + budget
        if (budget < 0) return from
        var x = from
        for (i in km.indices) {
            if (km[i] <= from) continue
            if (kwh[i] > limit) {
                val e = at(x)
                return x + (km[i] - x) * (limit - e) / (kwh[i] - e)
            }
            x = km[i]
        }
        return maxOf(x, end) + 1
    }

    companion object {
        /** The same consumption (kWh/100 km) all the way. */
        fun even(km: Double, per100: Double): RouteEnergy {
            val len = km.coerceAtLeast(0.001)
            return RouteEnergy(doubleArrayOf(0.0, len), doubleArrayOf(0.0, len * per100 / 100))
        }
    }
}
