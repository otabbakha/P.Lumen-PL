package app.plumen.domain

/** The battery health (SOH) in % as the car reported it, and when. Nothing here is calculated. */
data class BatteryHealth(val pct: Double, val at: Long) {
    fun encode() = "$pct;$at"

    companion object {
        /** Other values are mistakes of the car or the cloud. */
        val VALID = 50.0..110.0

        fun decode(s: String?): BatteryHealth? {
            val p = s.orEmpty().split(';')
            return BatteryHealth(p[0].toDoubleOrNull()?.takeIf { it in VALID } ?: return null, p.getOrNull(1)?.toLongOrNull() ?: return null)
        }

        /** The newest valid value in the battery readings and the stored answers of the car. */
        fun last(log: List<SocPoint>, answers: List<RawAnswer>): BatteryHealth? =
            (log.mapNotNull { p -> p.load?.healthPct?.let { BatteryHealth(it, p.ts) } } +
                answers.mapNotNull { a -> a.json?.let { j -> StatusParser.batteryLoad(j)?.healthPct }?.let { BatteryHealth(it, a.at) } })
                .filter { it.pct in VALID }.maxByOrNull { it.at }
    }
}
