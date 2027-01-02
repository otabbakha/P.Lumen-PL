package app.plumen.navi

/**
 * What the car shows of the way ahead at one moment. [next] comes in [toNext] km, [then] right behind it. [goal] is the next charging stop,
 * null for the destination; [goalKm] and [goalMin] lead there, [restKm] and [restMin] to the destination with the charging on the way.
 */
internal data class Progress(
    val next: Step?, val toNext: Double, val then: Step?,
    val goal: NaviStop?, val goalKm: Double, val goalMin: Double, val restKm: Double, val restMin: Double, val arrived: Boolean,
)

/** From [km] along the road; the first [done] charging stops are behind the car. */
internal fun NaviRoute.progress(km: Double, done: Int = stops.count { it.km <= km }): Progress {
    val open = stops.drop(done)
    val goal = open.firstOrNull()
    // Who stands at a charging stop is still there until driving on.
    val here = goal?.takeIf { it.km <= km + HERE }?.let { g -> steps.firstOrNull { it.turn == Turn.STOP && it.km >= g.km - HERE } }
    val ahead = listOfNotNull(here) + steps.filter { it !== here && it.km > km + HERE && (here == null || it.km >= here.km) }
    val next = ahead.firstOrNull()
    // Lanes without a turn are only worth a word right before them.
    val now = if (next != null && next.turn == Turn.STRAIGHT && next.km - km > LANES_KM) ahead.firstOrNull { it.turn != Turn.STRAIGHT } ?: next else next
    val then = now?.let { n -> ahead.firstOrNull { it.km > n.km && it.turn != Turn.STRAIGHT } }?.takeIf { it.km - now.km <= THEN_KM }
    val end = goal?.km ?: this.km
    return Progress(
        now, now?.let { (it.km - km).coerceAtLeast(0.0) } ?: (this.km - km), then, goal, (end - km).coerceAtLeast(0.0), minutes(km, end),
        (this.km - km).coerceAtLeast(0.0), minutes(km) + open.sumOf { it.chargeMin }, done == stops.size && this.km - km <= ARRIVED_KM,
    )
}

/** A turn this close (km) is being driven. */
private const val HERE = 0.008
private const val LANES_KM = 0.6
private const val THEN_KM = 0.2
private const val ARRIVED_KM = 0.04

/**
 * The level (%) on arrival. The car tells its level only now and then: [soc] belongs to the place [seenKm], and what the way from there takes
 * is worked out. Null when nobody knows, 0 when it does not last.
 */
internal fun levelAt(soc: Double?, seenKm: Double, toKm: Double, capacityKwh: Double?, kwhPer100: Double?): Double? {
    if (soc == null || capacityKwh == null || capacityKwh <= 0 || kwhPer100 == null || kwhPer100 <= 0) return null
    return (soc - (toKm - seenKm).coerceAtLeast(0.0) * kwhPer100 / capacityKwh).coerceIn(0.0, 100.0)
}
