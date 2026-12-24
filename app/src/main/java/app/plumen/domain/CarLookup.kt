package app.plumen.domain

/**
 * How the last question for the cars of the account went: how many there are ([found]), or why it failed
 * ([error]: the HTTP code or the kind of error, never a text of the server). Kept, so that after a restart
 * the app still knows why it has no car.
 */
data class CarLookup(val at: Long, val found: Int?, val error: String? = null) {
    fun encode() = "$at;${found ?: ""};${error.orEmpty()}"

    companion object {
        const val KEY = "car_lookup"
        const val FAILED_SEC = 15 * 60L
        const val NONE_SEC = 6 * 3600L

        fun decode(s: String?): CarLookup? {
            val p = s?.split(";", limit = 3)?.takeIf { it.size == 3 } ?: return null
            return CarLookup(p[0].toLongOrNull() ?: return null, p[1].toIntOrNull(), p[2].ifEmpty { null })
        }

        /**
         * Without a known car: whether to ask again. Always when the user [asked], otherwise not at once after
         * a failure and only now and then when the account had none.
         */
        fun due(last: CarLookup?, now: Long, asked: Boolean): Boolean = when {
            asked || last == null || last.at > now -> true
            last.found == null -> now - last.at >= FAILED_SEC
            last.found == 0 -> now - last.at >= NONE_SEC
            else -> true
        }
    }
}
