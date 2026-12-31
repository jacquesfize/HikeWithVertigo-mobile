package io.github.jacquesfize.hikewithvertigo.core

import kotlinx.serialization.Serializable
import kotlin.math.max

/** What is needed to follow a hike without the rest of the app. */
@Serializable
data class HikePlan(val name: String?, val origin: LonLat, val samples: List<TrackSample>, val sections: List<Section>)

/** A position from the phone. Times are milliseconds of a clock that never jumps, not the time of day. */
class Fix(val lon: Double, val lat: Double, /** 68 % radius, metres. */ val accuracy: Double, val time: Long)

/** The person on the map, local frame. Only ever kept in memory. */
data class Here(val x: Double, val y: Double, val accuracy: Double, /** False once the position is old. */ val fresh: Boolean = true)

enum class Signal { SEARCHING, GOOD, IMPRECISE, LOST }

data class HikeStatus(
    val signal: Signal = Signal.SEARCHING,
    val here: Here? = null,
    /** Null off the trail, and before the first usable position. The last known one while the signal is bad. */
    val place: TrailPlace? = null,
    /** Metres from the trail, when not on it. */
    val away: Double? = null,
    val inside: Section? = null,
    val next: Section? = null,
    /** Metres along the trail before [next]. */
    val gap: Double = 0.0,
)

sealed interface HikeEvent {
    /** Nearest first; several when they follow each other closely. */
    data class Ahead(val sections: List<Section>, val gap: Double, val direction: Int) : HikeEvent
    /** The hike or the signal started inside a section that was never announced. [left]: metres before its end. */
    data class Inside(val section: Section, val left: Double, val direction: Int) : HikeEvent
    data class SignalBad(val signal: Signal) : HikeEvent
    data object SignalBack : HikeEvent
    data class OffTrail(val away: Double) : HikeEvent
    data object BackOnTrail : HikeEvent
}

/**
 * Follows someone along a trail and tells what they should know, once. Give it every position, and call [tick] now and
 * then: silence is also news. No event never means no danger.
 */
class HikeFollower(private val plan: HikePlan, private var lead: Double = Following.ALERT_DISTANCE, start: Long) {
    private val smoother = Smoother()
    private val locator = Locator(plan.samples)
    private var sections = plan.sections
    /** Sections already announced, with the direction walked then. */
    private val told = mutableMapOf<String, Int>()

    private var newest = Long.MIN_VALUE
    private var usable = start
    private var vague = Long.MIN_VALUE
    private var inRow = 0
    private var off = false
    private var changing = 0

    var status = HikeStatus()
        private set

    /** The settings changed on the way: what was announced stays so, although the sections may start elsewhere. */
    fun setSections(next: List<Section>) {
        val before = sections.filter { it.id in told }.map { it to told.getValue(it.id) }
        told.clear()
        for (s in next) before.find { (old) -> old.startDist <= s.endDist && s.startDist <= old.endDist }?.let { told[s.id] = it.second }
        sections = next
        status = around(status)
    }

    fun setLead(metres: Double) { lead = metres }

    fun onFix(fix: Fix, now: Long): List<HikeEvent> {
        if (fix.time <= newest || now - fix.time > Following.MAX_AGE) return tick(now)
        newest = fix.time
        val raw = toLocal(fix.lon, fix.lat, plan.origin)
        if (!(fix.accuracy <= Following.MAX_ACCURACY)) {
            vague = fix.time
            // Shown with its wide circle, but never used to find the place on the trail
            if (fix.accuracy.isFinite()) status = status.copy(here = Here(raw.x, raw.y, fix.accuracy))
            return tick(now)
        }
        val p = smoother.add(raw, fix.accuracy, fix.time) ?: return tick(now)
        val events = mutableListOf<HikeEvent>()
        inRow = if (fix.time - usable > Following.MAX_AGE) 1 else inRow + 1
        usable = fix.time
        status = status.copy(here = Here(p.x, p.y, fix.accuracy))
        when (status.signal) {
            Signal.SEARCHING -> status = status.copy(signal = Signal.GOOD)
            Signal.GOOD -> Unit
            else -> if (inRow >= Following.FIXES_BACK) {
                status = status.copy(signal = Signal.GOOD)
                events += HikeEvent.SignalBack
            }
        }
        place(p, fix, events)
        return events
    }

    /** Location was switched off: no need to wait to know that nothing will come. */
    fun onSwitchedOff(): List<HikeEvent> = bad(Signal.LOST)

    /** To call every few seconds, positions or not. */
    fun tick(now: Long): List<HikeEvent> {
        val here = status.here
        if (here != null && here.fresh && now - newest > Following.MAX_AGE) status = status.copy(here = here.copy(fresh = false))
        val patience = if (status.signal == Signal.SEARCHING) Following.FIRST_SILENCE else Following.SILENCE
        if (now - usable <= patience) return emptyList()
        return bad(if (vague != Long.MIN_VALUE && now - vague <= Following.MAX_AGE) Signal.IMPRECISE else Signal.LOST)
    }

    /** From lost to imprecise is no news: alerts are impossible either way. */
    private fun bad(signal: Signal): List<HikeEvent> {
        val known = status.signal == Signal.LOST || status.signal == Signal.IMPRECISE
        status = status.copy(signal = signal)
        inRow = 0
        return if (known) emptyList() else listOf(HikeEvent.SignalBad(signal))
    }

    private fun place(p: Point, fix: Fix, events: MutableList<HikeEvent>) {
        val found = locator.locate(p, fix.accuracy, fix.time)
        val away = locator.away
        if (off) {
            changing = if (away <= Following.ON_TRAIL + fix.accuracy) changing + 1 else 0
            if (changing < 2) {
                status = status.copy(away = away)
                return
            }
            off = false
            changing = 0
            events += HikeEvent.BackOnTrail
        } else if (found == null) {
            // Someone who has not reached the trail yet has not left it either
            if (status.place == null) {
                status = status.copy(away = away)
                return
            }
            if (++changing < Following.FIXES_OFF) return
            off = true
            changing = 0
            status = status.copy(place = null, away = away, inside = null, next = null)
            events += HikeEvent.OffTrail(away)
            return
        } else changing = 0
        status = around(status.copy(place = found, away = null))
        if (found != null) announce(found, events)
    }

    private fun Section.before(place: TrailPlace) = startDist - place.dist
    private fun Section.after(place: TrailPlace) = place.dist - endDist
    private fun Section.holds(place: TrailPlace) = before(place) <= 0 && after(place) <= 0

    /** Metres to a section in front, null for any other. While the direction is unknown, both sides are in front. */
    private fun Section.ahead(place: TrailPlace, direction: Int): Double? = when {
        direction >= 0 && before(place) > 0 -> before(place)
        direction <= 0 && after(place) > 0 -> after(place)
        else -> null
    }

    private fun around(status: HikeStatus): HikeStatus {
        val place = status.place ?: return status.copy(inside = null, next = null)
        val next = sections.mapNotNull { s -> s.ahead(place, if (place.direction < 0) -1 else 1)?.let { s to it } }.minByOrNull { it.second }
        return status.copy(inside = sections.find { it.holds(place) }, next = next?.first, gap = next?.second ?: 0.0)
    }

    private fun announce(place: TrailPlace, events: MutableList<HikeEvent>) {
        val direction = place.direction
        val fresh = mutableListOf<Pair<Section, Double>>()
        for (s in sections) {
            if (max(s.before(place), s.after(place)) > lead + Following.REARM) told.remove(s.id)
            val then = told[s.id]
            if (then == 0 && direction != 0) told[s.id] = direction
            if (s.holds(place)) {
                if (then != null) continue
                told[s.id] = direction
                events += HikeEvent.Inside(s, if (direction < 0) place.dist - s.startDist else s.endDist - place.dist, direction)
                continue
            }
            val gap = s.ahead(place, direction) ?: continue
            // Coming back through a section, from its other end, is another approach
            if (gap <= lead && (then == null || then * direction < 0)) {
                told[s.id] = direction
                fresh += s to gap
            }
        }
        if (fresh.isEmpty()) return
        fresh.sortBy { it.second }
        events += HikeEvent.Ahead(fresh.map { it.first }, fresh.first().second, direction)
    }
}

/** Level to announce for sections that come together: the hardest one. */
fun List<Section>.hardest(): Int = maxOf { it.level }
