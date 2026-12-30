package io.github.jacquesfize.hikewithvertigo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max

/*
 * Before any hike is open: a trail drawn as results will be, up to a ledge like the one in the logo.
 * Same drawing as web/src/components/EmptyTrail.vue, on a grid of 1200 x 420.
 */

private val CURVES = listOf(
    doubleArrayOf(0.0, 330.0, 120.0, 325.0, 200.0, 302.0, 300.0, 296.0), doubleArrayOf(300.0, 296.0, 400.0, 290.0, 460.0, 250.0, 540.0, 236.0),
    doubleArrayOf(540.0, 236.0, 620.0, 222.0, 660.0, 170.0, 730.0, 160.0), doubleArrayOf(730.0, 160.0, 753.0, 157.0, 777.0, 153.0, 800.0, 150.0),
    doubleArrayOf(800.0, 150.0, 850.0, 140.0, 880.0, 96.0, 950.0, 84.0), doubleArrayOf(950.0, 84.0, 987.0, 81.0, 1023.0, 79.0, 1060.0, 76.0),
)
private const val CLIFF = "L1074 236L1092 300C1120 330 1160 338 1200 342"
private val TRAIL = "M0 330" + CURVES.joinToString("") { "C" + it.drop(2).joinToString(" ") }

/**
 * [from] and [length] in hundredths of the trail, width as on the map: wider is harder. The slope below follows:
 * [x] is its middle, [steep] how much the ground drops there, [tall] how far down.
 */
private class Hard(val level: Int, val from: Float, val length: Float, val width: Float, val x: Double, val steep: Double, val tall: Double)
private val MARKS = listOf(
    Hard(1, 31f, 7f, 7f, 378.0, 0.4, 30.0), Hard(2, 57f, 6f, 9f, 644.0, 1.1, 34.0),
    Hard(3, 77f, 6f, 11f, 850.0, 2.1, 38.0), Hard(4, 92f, 7f, 13f, 1025.0, 3.6, 46.0),
)

private fun bezier(t: Double, a: Double, b: Double, c: Double, d: Double): Double {
    val u = 1 - t
    return u * u * u * a + 3 * u * u * t * b + 3 * u * t * t * c + t * t * t * d
}

/** Finds where a rising function reaches a value. */
private inline fun solve(value: Double, from: Double, to: Double, rising: (Double) -> Double): Double {
    var low = from
    var high = to
    repeat(15) {
        val middle = (low + high) / 2
        if (rising(middle) < value) low = middle else high = middle
    }
    return (low + high) / 2
}

private fun trailY(x: Double): Double {
    val c = CURVES.find { x <= it[6] } ?: CURVES.last()
    val t = solve(x, 0.0, 1.0) { bezier(it, c[0], c[2], c[4], c[6]) }
    return bezier(t, c[1], c[3], c[5], c[7])
}

/** Smooth random values from -1 to 1, always the same ones: [seed] picks another set. */
private fun noise(x: Double, y: Double, seed: Int): Double {
    fun corner(i: Int, j: Int): Double {
        var n = i * 374761393 + j * 668265263 + seed * 1274126177
        n = (n xor (n ushr 13)) * 1103515245
        return (n xor (n ushr 16)).toUInt().toDouble() / 2147483648.0 - 1
    }
    fun ease(t: Double) = t * t * (3 - 2 * t)
    val i = floor(x).toInt()
    val j = floor(y).toInt()
    val u = ease(x - i)
    val v = ease(y - j)
    val above = corner(i, j) * (1 - u) + corner(i + 1, j) * u
    val under = corner(i, j + 1) * (1 - u) + corner(i + 1, j + 1) * u
    return above * (1 - v) + under * v
}

/** Uneven ground: long gullies running down the slope, then smaller and smaller bumps. */
private fun bumps(x: Double, y: Double) = 13 * noise(x / 58, y / 170, 1) + 6 * noise(x / 24, y / 85, 2) + 2.2 * noise(x / 10, y / 34, 3)

private class Contour(val path: Path, val width: Float)

/** Contour lines, one for each 10 units of height: as on a map, the closer they are, the steeper the ground. */
private val contours by lazy {
    // The trail height above each column of the drawing, a little wider than what shows
    val columns = List(158) { (it * 8 - 30.0).let { x -> Triple(x, trailY(x), MARKS.map { m -> exp(-((x - m.x) / 72).let { d -> d * d }) }) } }
    List(42) { i ->
        val height = 82.0 + i * 10
        val path = Path()
        columns.forEachIndexed { k, (x, top, near) ->
            val below = solve(height - top, -400.0, 900.0) { at ->
                // How far the ground has dropped: fast under a hard section, slowly elsewhere
                var drop = 0.5 * at
                MARKS.forEachIndexed { m, hard -> drop += near[m] * hard.steep * if (at > 0) hard.tall * (1 - exp(-at / hard.tall)) else at }
                drop + bumps(x, top + at)
            }
            val y = top + below
            // Shifted sideways too, so that spurs lean and no two look alike
            val px = (x + 16 * noise(x / 110, y / 75, 4)).toFloat()
            val py = (y + 7 * noise(x / 90, y / 60, 5)).toFloat()
            if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        // As on a printed map, every fifth line is thicker
        Contour(path, if (i % 5 == 2) 1.8f else 0.9f)
    }
}

private fun parse(path: String) = PathParser().parsePathString(path).toPath()
private val hill by lazy { parse("$TRAIL${CLIFF}V420H0Z") }
private val trail by lazy { parse(TRAIL) }
private val cliff by lazy { parse("M1060 76$CLIFF") }
private val hardParts by lazy {
    val measure = PathMeasure().apply { setPath(trail, false) }
    MARKS.map { m ->
        m to Path().also { measure.getSegment(measure.length * m.from / 100, measure.length * (m.from + m.length) / 100, it) }
    }
}

@Composable
internal fun EmptyTrail(modifier: Modifier = Modifier) {
    // Some work, once: the page must not wait for it
    val lines by produceState(emptyList<Contour>()) { value = withContext(Dispatchers.Default) { contours } }
    Canvas(modifier.clipToBounds()) {
        // A thin strip would only show meaningless lines
        if (size.height < 80.dp.toPx()) return@Canvas
        // Fills the room from the bottom right corner, where the ledge is
        val scale = max(size.width / 1200, size.height / 420)
        withTransform({
            translate(size.width - 1200 * scale, size.height - 420 * scale)
            scale(scale, scale, Offset.Zero)
        }) {
            drawPath(hill, Palette.Ground)
            clipPath(hill) { for (c in lines) drawPath(c.path, lerp(Palette.Ground, Palette.Ink, 0.32f), style = Stroke(c.width, join = StrokeJoin.Round)) }
            drawPath(cliff, Palette.Line, style = Stroke(3f, join = StrokeJoin.Round))
            drawPath(trail, Palette.Ink, style = Stroke(4f, join = StrokeJoin.Round))
            for ((mark, part) in hardParts) {
                drawPath(part, Palette.Ink, style = Stroke(mark.width + 4, cap = StrokeCap.Round))
                drawPath(part, Palette.level(mark.level), style = Stroke(mark.width, cap = StrokeCap.Round))
            }
        }
    }
}
