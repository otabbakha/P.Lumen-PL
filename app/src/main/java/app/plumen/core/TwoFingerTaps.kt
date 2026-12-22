package app.plumen.core

/** Counts taps with two fingers: [NEEDED] of them within [WINDOW_MS] open the app log. */
class TwoFingerTaps {
    private val taps = ArrayDeque<Long>()

    /** True with the last tap needed; counting then starts again. */
    fun tap(atMs: Long): Boolean {
        taps.addLast(atMs)
        while (atMs - taps.first() > WINDOW_MS) taps.removeFirst()
        if (taps.size < NEEDED) return false
        taps.clear()
        return true
    }

    companion object {
        const val NEEDED = 5
        const val WINDOW_MS = 3_000L
        /** A touch longer than this is no tap. */
        const val TAP_MS = 400L
    }
}
