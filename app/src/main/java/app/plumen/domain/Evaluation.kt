package app.plumen.domain

import app.plumen.data.AppSettings
import app.plumen.db.Charge
import app.plumen.db.Trip

/**
 * What the trips of a car say about it, worked out in one place: battery size, trips to compare, own consumption, range
 * and costs. Every page, the widgets, Android Auto and the route planner ask here, so that all of them show the same
 * numbers. The formulas are those of [Stats]. [capacityKwh]: see Repository.capacityKwh; [fixed]: see [Stats.fullKwh].
 */
data class Evaluation(val trips: List<Trip>, val energy: TripEnergy, val capacityKwh: Double?, val fixed: Boolean = false) {
    /** [trips] for comparisons and forecasts: their energy worked out with the same battery size. */
    val comparable: List<Trip> by lazy { energy.comparable(trips) }

    /** 100 % of the battery in kWh, on the scale of the measured trips. */
    fun fullKwh(now: Long): Double? = Stats.fullKwh(trips, now, capacityKwh, fixed)

    /** What the measured trips say for 100 %, null while there are too few; also when it does not count ([fixed]). */
    fun measuredKwh(now: Long): Double? = Stats.packNow(trips, now, capacityKwh)

    /** The own consumption at [temp], and the battery size that fits it. */
    fun use(temp: Double?, now: Long): Stats.OwnUse? = Stats.ownUse(comparable, capacityKwh, temp, now + 1)

    fun rangeKm(soc: Double?, temp: Double?, now: Long): Double? = Stats.ownRange(comparable, soc, capacityKwh, temp, now)?.first

    companion object {
        val NONE = Evaluation(emptyList(), TripEnergy(null, 0), null)

        /** [trips], counted as [count], with what they cost by the prices of the charges before them and the [settings]. */
        fun summary(trips: List<Trip>, count: Int, charges: List<Charge>, settings: AppSettings): PeriodStats =
            Stats.summary(trips, count, charges, Pricing.typical(settings), settings.fuelPrice)
    }
}
