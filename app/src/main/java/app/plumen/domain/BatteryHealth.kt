package app.plumen.domain

/**
 * The battery health (SOH) in % as the car reported it, and when. Nothing here is calculated.
 * [byResistance]: the health by the battery's resistance; the one by capacity counts more.
 */
data class BatteryHealth(val pct: Double, val at: Long, val byResistance: Boolean = false) {
    fun encode() = "$pct;$at" + if (byResistance) ";$RESISTANCE" else ""

    /** The value to keep after [next]: one by capacity, which some cars send only while charging, is not replaced by one by resistance. */
    fun then(next: BatteryHealth): BatteryHealth = if (next.byResistance && !byResistance) this else next

    companion object {
        private const val RESISTANCE = "r"

        /** Other values are mistakes of the car or the cloud. */
        val VALID = 50.0..110.0

        fun decode(s: String?): BatteryHealth? {
            val p = s.orEmpty().split(';')
            return BatteryHealth(p[0].toDoubleOrNull()?.takeIf { it in VALID } ?: return null, p.getOrNull(1)?.toLongOrNull() ?: return null, p.getOrNull(2) == RESISTANCE)
        }

        /** The newest valid value in the battery readings and the stored answers of the car, by capacity if there is one. */
        fun last(log: List<SocPoint>, answers: List<RawAnswer>): BatteryHealth? =
            (log.mapNotNull { p -> p.load?.healthPct?.let { BatteryHealth(it, p.ts) } } +
                answers.mapNotNull { a -> a.json?.let { StatusParser.health(StatusParser.battery(it)) }?.let { (pct, r) -> BatteryHealth(pct, a.at, r) } })
                .filter { it.pct in VALID }.maxWithOrNull(compareBy({ !it.byResistance }, { it.at }))
    }
}
