package app.plumen.domain

import app.plumen.db.Trip

/**
 * Temperatures for trips from before the app kept them beside the battery level: the raw answers of the
 * last days still have what the car reported on the way. Only for trips without one, and only after a preview.
 */
object TripTemps {
    /** kv key, with the car: the trips that got their temperature this way. */
    const val KEY = "temps_added"

    /** So long the added ones can be taken back. */
    const val UNDO_SEC = 14 * 86400L

    /** The [changes], each trip as it is and with its temperature, newest first; [missing]: so many have too few values. */
    data class Plan(val changes: List<Pair<Trip, Trip>>, val missing: Int)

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

    /**
     * For the [trips] without a temperature. Two readings on the way at least, see [SocLog.temperature]. On a day
     * with very many [answers] the later ones are only kept with their time: those trips count as missing.
     */
    fun plan(trips: List<Trip>, answers: List<RawAnswer>): Plan {
        val first = answers.firstOrNull()?.at ?: return Plan(emptyList(), 0)
        val open = trips.filter { it.temp == null && it.startTs >= first }.sortedByDescending { it.startTs }
        val readings = readings(answers, open)
        val changes = open.mapNotNull { t -> SocLog.temperature(readings, t)?.let { t to t.copy(temp = it) } }
        return Plan(changes, open.size - changes.size)
    }

    /** When it was done, and the temperature by trip: "time|id=temp;id=temp". */
    fun encode(at: Long, added: Map<Long, Double>): String = "$at|" + added.entries.joinToString(";") { "${it.key}=${it.value}" }
    fun decode(text: String?): Pair<Long, Map<Long, Double>> = (text.orEmpty().substringBefore('|').toLongOrNull() ?: 0L) to
        text.orEmpty().substringAfter('|', "").split(';').mapNotNull { p ->
            (p.substringBefore('=').toLongOrNull() ?: return@mapNotNull null) to (p.substringAfter('=', "").toDoubleOrNull() ?: return@mapNotNull null)
        }.toMap()
}
