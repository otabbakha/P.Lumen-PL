package app.plumen.domain

import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Opening hours as OpenStreetMap writes them ("Mo-Fr 08:00-18:00; Sa 09:00-14:00"). Only the common form is read.
 * Anything else, such as months, weeks, the position of the sun or remarks, gives null: no hours are better than wrong ones.
 */
class OpeningHours private constructor(private val days: Map<DayOfWeek, List<Span>>) {
    /** [to] is before [from], or the same, when it ends on the next day. 24:00 is the end of the day. */
    data class Span(val from: LocalTime, val to: LocalTime) {
        val overnight get() = to <= from && to != LocalTime.MIDNIGHT
        private val end get() = to.toSecondOfDay() / 60 + if (to <= from) 24 * 60 else 0
        internal fun meets(o: Span) = from.toSecondOfDay() / 60 < o.end && o.from.toSecondOfDay() / 60 < end
        override fun toString() = "$from–" + if (to == LocalTime.MIDNIGHT) "24:00" else "$to"
    }

    fun on(day: DayOfWeek): List<Span> = days[day].orEmpty()

    val always: Boolean get() = DayOfWeek.entries.all { on(it) == listOf(DAY) }

    /** Still open from yesterday at [now]: until when. */
    fun until(now: LocalDateTime): LocalTime? = on(now.dayOfWeek.minus(1)).filter { it.overnight && now.toLocalTime() < it.to }.maxOfOrNull { it.to }

    /** The week from Monday, with days beside each other that are the same. */
    fun week(): List<Pair<List<DayOfWeek>, List<Span>>> = DayOfWeek.entries.fold(emptyList()) { l, d ->
        val last = l.lastOrNull()
        if (last != null && last.second == on(d)) l.dropLast(1) + (last.first + d to last.second) else l + (listOf(d) to on(d))
    }

    companion object {
        private val DAY = Span(LocalTime.MIDNIGHT, LocalTime.MIDNIGHT)
        private val NAMES = listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su")
        private const val ONE = "(?:Mo|Tu|We|Th|Fr|Sa|Su|PH)"
        private const val TIME = "\\d{1,2}:\\d{2}-\\d{1,2}:\\d{2}"
        private val RULE = Regex("(?:($ONE(?:-$ONE)?(?:,$ONE(?:-$ONE)?)*) ?)?($TIME(?:,$TIME)*|off|closed)", RegexOption.IGNORE_CASE)
        /** A comma before the next days starts a rule that adds to the ones before; after a semicolon it takes their place. */
        private val NEXT = Regex("(?<=\\d),(?=$ONE)")

        fun parse(text: String): OpeningHours? {
            val clean = text.trim().replace('–', '-').replace(Regex("\\s*([,;-])\\s*"), "$1").replace(Regex("\\s+"), " ").replace(Regex("(?<=[a-z]):? (?=\\d)"), " ")
            if (clean == "24/7") return OpeningHours(DayOfWeek.entries.associateWith { listOf(DAY) })
            val out = mutableMapOf<DayOfWeek, List<Span>>()
            var some = false
            for ((rule, adds) in clean.split(";").filter { it.isNotBlank() }.flatMap { it.split(NEXT).mapIndexed { i, r -> r to (i > 0) } }) {
                val (who, times) = (RULE.matchEntire(rule.trim()) ?: return null).destructured
                val spans = if (times.lowercase() in setOf("off", "closed")) emptyList() else times.split(",").map { span(it) ?: return null }.sortedBy { it.from }
                // Holidays are not known here: a rule for them alone says nothing about the week.
                val on = if (who.isEmpty()) DayOfWeek.entries.toSet() else who.split(",").filter { !it.equals("PH", true) }.flatMap { range(it) ?: return null }.toSet()
                on.forEach { d ->
                    val before = out[d].orEmpty()
                    // Closed, or other hours on top of these: what is meant is not sure.
                    if (adds && before.isNotEmpty() && (spans.isEmpty() || before.any { b -> spans.any { it.meets(b) } })) return null
                    out[d] = if (adds) (before + spans).sortedBy { it.from } else spans
                }
                some = some || on.isNotEmpty()
            }
            return if (some && out.values.any { it.isNotEmpty() }) OpeningHours(out) else null
        }

        private fun day(s: String) = NAMES.indexOfFirst { it.equals(s, true) }.takeIf { it >= 0 }

        private fun range(s: String): List<DayOfWeek>? {
            val (a, b) = s.split("-").map { day(it) ?: return null }.let { it.first() to it.last() }
            return (0..(b - a).mod(7)).map { DayOfWeek.of((a + it) % 7 + 1) }
        }

        private fun span(s: String): Span? {
            val (a, b) = s.split("-").map { t ->
                val (h, m) = t.split(":").map { it.toInt() }
                // "18:00-26:00" means until two in the night.
                if (h > 47 || m > 59) return null
                h * 60 + m
            }
            if (a >= 24 * 60 || b > a + 24 * 60) return null
            return Span(LocalTime.of(a / 60, a % 60), LocalTime.of(b / 60 % 24, b % 60))
        }
    }
}
