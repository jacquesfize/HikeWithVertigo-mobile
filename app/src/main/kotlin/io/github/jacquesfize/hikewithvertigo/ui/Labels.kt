package io.github.jacquesfize.hikewithvertigo.ui

import kotlin.math.hypot

/*
 * Private copy of web/src/components/labels.ts, until :core has its own. Units: dp.
 * Places the labels of the sections over the 3D map, so that none hides another.
 */

internal data class LabelSize(val width: Float, val height: Float)
internal data class LabelBox(val x: Float, val y: Float, val width: Float, val height: Float, val compact: Boolean = false)
internal data class Place(val x: Float, val y: Float)

/** [taken]: corner of the area covered by the map buttons. */
internal data class LabelArea(val left: Float, val top: Float, val right: Float, val bottom: Float, val taken: LabelBox? = null)

/** [full] is null when only the short label may be shown. [pinned]: always shown in full. */
internal data class LabelItem(val id: String, val x: Float, val y: Float, val full: LabelSize?, val short: LabelSize, val pinned: Boolean)

/** One section as seen on screen; [n] is its number, from 1. */
internal data class Mark(
    val id: String, val n: Int, val x: Float, val y: Float, val level: Int, val score: Double, val selected: Boolean, val full: LabelSize,
)

/** Sections following each other that share one label; most often a single one. */
internal class Group(val marks: List<Mark>) {
    // The hardest section speaks for the group: it must never look easier than it is
    private val worst = marks.maxBy { it.score }
    val id = marks.joinToString("+") { it.id }
    val x = worst.x
    val y = worst.y
    val level = marks.maxOf { it.level }
    val score = worst.score
    val selected = worst.selected
}

internal class Label(val group: Group, val box: LabelBox)

/** Free space between two labels, and between a label and its place. */
private const val AIR = 4f
private const val STEM = 22f
/** Sections closer than this on screen share one label. */
private const val NEAR = 44f

private fun overlap(a: LabelBox, b: LabelBox) =
    a.x < b.x + b.width + AIR && b.x < a.x + a.width + AIR && a.y < b.y + b.height + AIR && b.y < a.y + a.height + AIR

private fun LabelBox.holds(px: Float, py: Float) = px > x && px < x + width && py > y && py < y + height

/** Like JavaScript's Math.max(low, Math.min(v, high)): never fails when the room is too small. */
private fun clamp(v: Float, low: Float, high: Float) = maxOf(low, minOf(v, high))

/** True when the line from a place to its label runs behind another label: it would seem to belong to that one. */
private fun crosses(from: LabelItem, to: LabelBox, other: LabelBox): Boolean {
    // A place already hidden by that label has no other way out
    if (other.holds(from.x, from.y)) return false
    val endX = clamp(from.x, to.x, to.x + to.width)
    val endY = clamp(from.y, to.y, to.y + to.height)
    return (0..12).any { k -> other.holds(from.x + (endX - from.x) * k / 12, from.y + (endY - from.y) * k / 12) }
}

/** Size on screen of two groups put together; infinite when they must stay apart. */
private fun joinedSize(a: Group?, b: Group?): Float {
    // Never the chosen section, nor across a missing number: "4 to 8" must really stand for all five
    if (a == null || b == null || a.marks[0].selected || b.marks[0].selected || b.marks[0].n != a.marks.last().n + 1) return Float.POSITIVE_INFINITY
    val all = a.marks + b.marks
    return hypot(all.maxOf { it.x } - all.minOf { it.x }, all.maxOf { it.y } - all.minOf { it.y })
}

/** Joins sections that follow each other and are close on screen, the closest first. */
internal fun groupMarks(marks: List<Mark>): MutableList<Group> {
    val groups = marks.sortedBy { it.n }.mapTo(mutableListOf()) { Group(listOf(it)) }
    while (true) {
        val sizes = groups.indices.map { joinedSize(groups[it], groups.getOrNull(it + 1)) }
        val i = sizes.indices.minByOrNull { sizes[it] } ?: return groups
        if (sizes[i] > NEAR) return groups
        groups.join(i)
    }
}

private fun MutableList<Group>.join(i: Int) {
    this[i] = Group(this[i].marks + this[i + 1].marks)
    removeAt(i + 1)
}

/**
 * Labels for all sections. One that finds no place joins its closest neighbour, so that no section is
 * lost in a crowd. Only the [details] hardest are written in full.
 */
internal fun layoutLabels(
    marks: List<Mark>, area: LabelArea, trail: List<Place>, details: Int, shortSize: (Group) -> LabelSize,
): List<Label> {
    // In the order of the trail. Places under a panel are not in view: their labels would point at nothing
    val groups = groupMarks(marks.filter { it.selected || (it.x in area.left..area.right && it.y in area.top..area.bottom) })
    // Joining does not always help: the layout that shows the most sections is kept
    var best = emptyList<Label>()
    var most = -1
    while (true) {
        val ranked = groups.sortedWith(compareByDescending<Group> { it.selected }.thenByDescending { it.score })
        var left = details
        val placed = placeLabels(ranked.map { g ->
            LabelItem(g.id, g.x, g.y, if (g.selected || (g.marks.size == 1 && left-- > 0)) g.marks[0].full else null, shortSize(g), g.selected)
        }, area, trail)
        val shown = ranked.mapNotNull { g -> placed[g.id]?.let { Label(g, it) } }
        val count = shown.sumOf { it.group.marks.size }
        if (count > most) {
            best = shown
            most = count
        }
        // Pairs to join: those with a group left out, the closest first
        val sizes = groups.mapIndexed { i, g ->
            val next = groups.getOrNull(i + 1)
            if (next != null && !(g.id in placed && next.id in placed)) joinedSize(g, next) else Float.POSITIVE_INFINITY
        }
        val i = sizes.indices.minByOrNull { sizes[it] } ?: return best
        if (sizes[i].isInfinite()) return best
        groups.join(i)
    }
}

/**
 * Items come most important first. Each takes the free place that hides the least of the trail, given as
 * points. Without room a label takes its short form, then disappears.
 */
internal fun placeLabels(items: List<LabelItem>, area: LabelArea, trail: List<Place> = emptyList()): Map<String, LabelBox> {
    val placed = LinkedHashMap<String, LabelBox>()
    for (item in items) {
        val boxes = buildList {
            item.full?.let { addAll(places(item, it, compact = false)) }
            if (!item.pinned) addAll(places(item, item.short, compact = true))
        }
        // The first of equal places wins, full labels first
        val best = boxes.filter { b ->
            b.x >= area.left && b.y >= area.top && b.x + b.width <= area.right && b.y + b.height <= area.bottom &&
                !(area.taken != null && overlap(area.taken, b)) && placed.values.none { overlap(it, b) || crosses(item, b, it) }
        }.minByOrNull { b -> trail.count { b.holds(it.x, it.y) } }
        if (best != null) placed[item.id] = best
        else if (item.pinned && item.full != null) placed[item.id] = keepInside(places(item, item.full, compact = false).first(), area)
    }
    return placed
}

/** Pushes a box back inside the area. */
private fun keepInside(b: LabelBox, area: LabelArea) =
    b.copy(x = clamp(b.x, area.left, area.right - b.width), y = clamp(b.y, area.top, area.bottom - b.height))

/** Above first, where a label hides sky or the slope behind rather than the void below. */
private fun places(at: LabelItem, size: LabelSize, compact: Boolean): List<LabelBox> {
    val (width, height) = size
    val x = at.x
    val middle = at.y - height / 2
    return listOf(STEM, STEM * 3, STEM * 5).flatMap { stem ->
        val up = at.y - stem - height
        val down = at.y + stem
        listOf(
            x - width / 2 to up, x + STEM / 2 to up, x - STEM / 2 - width to up,
            x + stem to middle, x - stem - width to middle,
            x - width / 2 to down, x + STEM / 2 to down, x - STEM / 2 - width to down,
        )
    }.map { (left, top) -> LabelBox(left, top, width, height, compact) }
}
