package app.plumen.domain

import app.plumen.db.Trip

/**
 * Temperatures for trips from before the app kept them beside the battery level: the raw answers of the
 * last days still have what the car reported on the way. Only for trips without one.
 */
object TripTemps {
    /** kv key, with the car: ids of the trips the answers were already searched for. */
    const val TRIED = "temps_tried"

    /** An answer can be fetched so much later than the car's time in it. */
    private const val FETCHED_SEC = 3600L

    /**
     * The temperatures outside in the status [answers] from the time of the [trips], each at the car's own time.
     * One after another and not through [RawAnswer.json], which would keep a whole week of them in memory.
     */
    fun readings(answers: List<RawAnswer>, trips: List<Trip>): List<SocPoint> = answers.asSequence()
        .filter { a -> a.changed && trips.any { a.at in it.startTs..it.endTs + FETCHED_SEC } }.mapNotNull { a ->
        val s = a.text?.let { runCatching { StatusParser.parse(app.plumen.core.AppJson.parseToJsonElement(it), a.at, app.plumen.data.KwhCorrection.OFF, null) }.getOrNull() } ?: return@mapNotNull null
        SocPoint(s.updatedAt ?: return@mapNotNull null, 0.0, temp = s.outsideTemp ?: return@mapNotNull null)
    }.distinctBy { it.ts }.sortedBy { it.ts }.toList()

    /** The temperature by trip id, for the [trips] without one. Two readings on the way at least, see [SocLog.temperature]. */
    fun find(trips: List<Trip>, answers: List<RawAnswer>): Map<Long, Double> {
        val open = trips.filter { it.temp == null }
        val readings = readings(answers, open)
        return open.mapNotNull { t -> SocLog.temperature(readings, t)?.let { t.id to it } }.toMap()
    }
}
