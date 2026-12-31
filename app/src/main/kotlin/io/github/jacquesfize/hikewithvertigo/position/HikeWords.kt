package io.github.jacquesfize.hikewithvertigo.position

import android.content.res.Resources
import io.github.jacquesfize.hikewithvertigo.R
import io.github.jacquesfize.hikewithvertigo.core.FactorKey
import io.github.jacquesfize.hikewithvertigo.core.HikeEvent
import io.github.jacquesfize.hikewithvertigo.core.HikeStatus
import io.github.jacquesfize.hikewithvertigo.core.Section
import io.github.jacquesfize.hikewithvertigo.core.Signal
import io.github.jacquesfize.hikewithvertigo.core.hardest
import io.github.jacquesfize.hikewithvertigo.ui.Formats
import io.github.jacquesfize.hikewithvertigo.ui.capitalised
import kotlin.math.max
import kotlin.math.roundToInt

/** Steps that a person can feel, and that do not change the notification at each position. */
internal fun roundDistance(metres: Double): Double {
    val step = if (metres < 200) 10 else if (metres < 1000) 50 else 100
    return max(1, (metres / step).roundToInt()) * step.toDouble()
}

/** The sentences of a hike under way, for the notifications and the screen. They never say that a place is safe. */
internal class HikeWords(private val resources: Resources, private val formats: Formats) {
    private fun text(id: Int, vararg values: Any) = resources.getString(id, *values)
    private fun about(metres: Double) = formats.length(roundDistance(metres))
    private fun section(level: Int) = text(SECTIONS[level - 1])

    /** One line. [off]: location is switched off for the whole phone. */
    fun state(s: HikeStatus, off: Boolean): String {
        val away = s.away
        val inside = s.inside
        val next = s.next
        return when {
            off -> text(R.string.hike_switched_off)
            s.signal == Signal.SEARCHING -> text(R.string.hike_searching)
            s.signal == Signal.LOST -> text(R.string.hike_lost)
            s.signal == Signal.IMPRECISE -> text(R.string.hike_imprecise)
            away != null -> text(R.string.hike_away, about(away))
            inside != null -> text(R.string.hike_inside, section(inside.level))
            next != null -> text(R.string.hike_next, section(next.level).capitalised(), about(s.gap))
            else -> text(R.string.hike_no_next)
        }
    }

    /** Title and text. */
    fun alert(e: HikeEvent, s: HikeStatus, off: Boolean): Pair<String, String> = when (e) {
        is HikeEvent.Ahead -> {
            val first = e.sections.first()
            val others = e.sections.drop(1)
            val more = if (others.isEmpty()) "" else " " + resources.getQuantityString(R.plurals.hike_more, others.size, others.size, section(others.hardest()))
            text(R.string.hike_ahead, about(e.gap), section(first.level)) to text(R.string.hike_length, about(first.length)) + why(first, e.direction) + "." + more
        }
        is HikeEvent.Inside -> text(R.string.hike_inside, section(e.section.level)) to text(R.string.hike_left, about(e.left)) + why(e.section, e.direction) + "."
        is HikeEvent.SignalBad -> state(s, off) to text(if (off) R.string.hike_switched_off_text else R.string.hike_lost_text)
        is HikeEvent.OffTrail -> text(R.string.hike_away, about(e.away)) to text(R.string.hike_away_text)
        // The one may be over and the other not
        HikeEvent.SignalBack -> text(R.string.hike_signal_back) to text(if (s.place == null) R.string.hike_away_text else R.string.hike_resumed)
        HikeEvent.BackOnTrail -> text(R.string.hike_back_on_trail) to text(R.string.hike_resumed)
    }

    /** Without left and right, which would be wrong for someone walking the trail backwards. */
    private fun why(s: Section, direction: Int): String {
        // Going up is another matter than going down
        val reason = s.reasons.firstOrNull { direction >= 0 || it.factor != FactorKey.DESCENT } ?: return ""
        return ", " + formats.criterion(reason)
    }

    private companion object {
        val SECTIONS = listOf(R.string.hike_section_1, R.string.hike_section_2, R.string.hike_section_3, R.string.hike_section_4)
    }
}
