package io.github.jacquesfize.hikewithvertigo.core

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/*
 * Places the labels of the sections over the 3D map, so that none hides another.
 * Everything is in the caller's pixels; `density` is how many of them make one dp.
 */

data class LabelSize(val width: Double, val height: Double)
data class LabelBox(val x: Double, val y: Double, val width: Double, val height: Double)

data class LabelItem(
    val id: String,
    val x: Double,
    val y: Double,
    /** Size of the full label; null when only the short one may be shown. */
    val full: LabelSize?,
    val short: LabelSize,
    /** Always shown in full. */
    val pinned: Boolean,
)

/** [compact]: the short form is shown. */
data class PlacedLabel(val box: LabelBox, val compact: Boolean)

data class LabelArea(
    val left: Double,
    val top: Double,
    val right: Double,
    val bottom: Double,
    /** Parts of the area covered by the map buttons. */
    val taken: List<LabelBox> = emptyList(),
)

/** Free space between two labels, and between a label and its place, dp. */
private const val AIR = 4.0
private const val STEM = 22.0
/** Sections closer than this on screen share one label, dp. */
private const val NEAR = 44.0

private fun overlap(a: LabelBox, b: LabelBox, air: Double) =
    a.x < b.x + b.width + air && b.x < a.x + a.width + air && a.y < b.y + b.height + air && b.y < a.y + a.height + air

private fun clamp(v: Double, low: Double, high: Double) = max(low, min(v, high))

private fun LabelBox.holds(px: Double, py: Double) = px > x && px < x + width && py > y && py < y + height

/** True when the line from a place to its label runs behind another label: it would seem to belong to that one. */
private fun crosses(fromX: Double, fromY: Double, to: LabelBox, other: LabelBox): Boolean {
    // A place already hidden by that label has no other way out
    if (other.holds(fromX, fromY)) return false
    val endX = clamp(fromX, to.x, to.x + to.width)
    val endY = clamp(fromY, to.y, to.y + to.height)
    return (0..12).any { k -> other.holds(fromX + (endX - fromX) * (k / 12.0), fromY + (endY - fromY) * (k / 12.0)) }
}

/** One section as seen on screen. */
data class LabelMark(
    val id: String,
    /** Its number, from 1. */
    val n: Int,
    val x: Double,
    val y: Double,
    val level: Int,
    val score: Double,
    val selected: Boolean,
    val full: LabelSize,
)

/** Sections following each other that share one label; most often a single one. */
data class LabelGroup(
    val id: String, val marks: List<LabelMark>, val x: Double, val y: Double, val level: Int, val score: Double, val selected: Boolean,
)

/** Size on screen of two groups put together; Infinity when they must stay apart. */
private fun joinedSize(a: List<LabelMark>, b: List<LabelMark>?): Double {
    // Never the chosen section, nor across a missing number: "4 to 8" must really stand for all five
    if (b == null || a[0].selected || b[0].selected || b[0].n != a.last().n + 1) return Double.POSITIVE_INFINITY
    val all = a + b
    return hypot(all.maxOf { it.x } - all.minOf { it.x }, all.maxOf { it.y } - all.minOf { it.y })
}

private fun describe(marks: List<LabelMark>): LabelGroup {
    // The hardest section speaks for the group: it must never look easier than it is
    val worst = marks.maxBy { it.score }
    return LabelGroup(marks.joinToString("+") { it.id }, marks, worst.x, worst.y, marks.maxOf { it.level }, worst.score, worst.selected)
}

/** Joins sections that follow each other and are close on screen, the closest first. */
fun groupMarks(marks: List<LabelMark>, density: Double = 1.0): List<LabelGroup> {
    val lists = marks.sortedBy { it.n }.map { listOf(it) }.toMutableList()
    while (lists.isNotEmpty()) {
        val sizes = lists.indices.map { joinedSize(lists[it], lists.getOrNull(it + 1)) }
        val i = sizes.indices.minBy { sizes[it] }
        if (!(sizes[i] <= NEAR * density)) break
        lists[i] += lists.removeAt(i + 1)
    }
    return lists.map(::describe)
}

data class LabelPlace(val group: LabelGroup, val label: PlacedLabel)

/**
 * Labels for all sections. One that finds no place joins its closest neighbour, so that no section is
 * lost in a crowd. Only the [details] hardest are written in full. [trail]: points along the trail, on screen.
 */
fun layoutLabels(
    marks: List<LabelMark>, area: LabelArea, trail: List<Point>, details: Int, density: Double = 1.0, shortSize: (LabelGroup) -> LabelSize,
): List<LabelPlace> {
    // In the order of the trail. Places under a panel are not in view: their labels would point at nothing
    val visible = marks.filter { it.selected || (it.x >= area.left && it.x <= area.right && it.y >= area.top && it.y <= area.bottom) }
    val groups = groupMarks(visible, density).toMutableList()
    // Joining does not always help: the layout that shows the most sections is kept
    var best = emptyList<LabelPlace>()
    var most = -1
    while (groups.isNotEmpty()) {
        val ranked = groups.sortedWith(compareByDescending<LabelGroup> { it.selected }.thenByDescending { it.score })
        var left = details
        val placed = placeLabels(ranked.map { g ->
            val full = if (g.selected || (g.marks.size == 1 && left-- > 0)) g.marks[0].full else null
            LabelItem(g.id, g.x, g.y, full, shortSize(g), pinned = g.selected)
        }, area, trail, density)
        val shown = ranked.mapNotNull { g -> placed[g.id]?.let { LabelPlace(g, it) } }
        val count = shown.sumOf { it.group.marks.size }
        if (count > most) {
            best = shown
            most = count
        }
        // Pairs to join: those with a group left out, the closest first
        val sizes = groups.indices.map { i ->
            val next = groups.getOrNull(i + 1)
            if (next == null || (groups[i].id in placed && next.id in placed)) Double.POSITIVE_INFINITY else joinedSize(groups[i].marks, next.marks)
        }
        val i = sizes.indices.minBy { sizes[it] }
        if (!(sizes[i] < Double.POSITIVE_INFINITY)) break
        groups[i] = describe(groups[i].marks + groups.removeAt(i + 1).marks)
    }
    return best
}

/**
 * Items come most important first. Each takes the free place that hides the least of the trail, given as
 * points. Without room a label takes its short form, then disappears.
 */
fun placeLabels(items: List<LabelItem>, area: LabelArea, trail: List<Point> = emptyList(), density: Double = 1.0): Map<String, PlacedLabel> {
    val air = AIR * density
    val stem = STEM * density
    fun inside(b: LabelBox) = b.x >= area.left && b.y >= area.top && b.x + b.width <= area.right && b.y + b.height <= area.bottom &&
        area.taken.none { overlap(it, b, air) }
    val placed = LinkedHashMap<String, PlacedLabel>()
    for (item in items) {
        val sizes = buildList {
            if (item.full != null) add(item.full to false)
            if (!item.pinned) add(item.short to true)
        }
        val best = sizes
            .flatMap { (size, compact) -> spots(item, size, stem).map { PlacedLabel(it, compact) } }
            .filter { (b) -> inside(b) && placed.values.none { overlap(it.box, b, air) || crosses(item.x, item.y, b, it.box) } }
            // Between equal places the first one is kept, and full labels come first
            .minByOrNull { (b) -> trail.count { b.holds(it.x, it.y) } }
        if (best != null) placed[item.id] = best
        else if (item.pinned && item.full != null) {
            // Pushed inside, clear of the buttons when it can be: it holds buttons itself
            val pushed = spots(item, item.full, stem).map { keepInside(it, area) }
            placed[item.id] = PlacedLabel(pushed.firstOrNull(::inside) ?: pushed[0], false)
        }
    }
    return placed
}

/** Pushes a box back inside the area. */
fun keepInside(b: LabelBox, area: LabelArea) =
    b.copy(x = clamp(b.x, area.left, area.right - b.width), y = clamp(b.y, area.top, area.bottom - b.height))

/** Above first, where a label hides sky or the slope behind rather than the void below. */
private fun spots(item: LabelItem, size: LabelSize, stem: Double): List<LabelBox> {
    val (width, height) = size
    val x = item.x
    val middle = item.y - height / 2
    return listOf(stem, stem * 3, stem * 5).flatMap { away ->
        val up = item.y - away - height
        val down = item.y + away
        listOf(
            x - width / 2 to up, x + stem / 2 to up, x - stem / 2 - width to up,
            x + away to middle, x - away - width to middle,
            x - width / 2 to down, x + stem / 2 to down, x - stem / 2 - width to down,
        )
    }.map { (left, top) -> LabelBox(left, top, width, height) }
}
