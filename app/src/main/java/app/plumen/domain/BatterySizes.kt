package app.plumen.domain

/**
 * The battery sizes (kWh) the energy of a trip can be worked out with. A better size that becomes
 * known never changes the trips from before: they keep the kind of size they were estimated with.
 * [own]: typed in by the user, then only this one counts. [charges]: see [Capacity], known since
 * [chargesFrom]. [readings]: see [ChargeCalc.Usable], used since [readingsFrom].
 */
data class BatterySizes(
    val own: Double?, val charges: Double?, val readings: Double?, val nominal: Double?,
    val readingsFrom: Long = 0, val chargesFrom: Long = 0,
) {
    val now: Double? get() = own ?: charges ?: before
    /** As long as [charges] is not known. */
    val before: Double? get() = own ?: readings ?: nominal

    /** For a trip, or an entry of battery levels, that started at [ts] and is worked out again. */
    fun at(ts: Long): Double? = when {
        ts < readingsFrom -> own ?: nominal
        ts < chargesFrom -> before
        else -> now
    }
}
