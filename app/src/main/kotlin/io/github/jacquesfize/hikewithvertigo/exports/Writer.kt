package io.github.jacquesfize.hikewithvertigo.exports

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import io.github.jacquesfize.hikewithvertigo.R
import io.github.jacquesfize.hikewithvertigo.core.MapLayer
import io.github.jacquesfize.hikewithvertigo.core.ScoredTrek
import io.github.jacquesfize.hikewithvertigo.core.TerrainSource
import io.github.jacquesfize.hikewithvertigo.core.VertigoSettings
import io.github.jacquesfize.hikewithvertigo.state.OpenTrek
import io.github.jacquesfize.hikewithvertigo.ui.Formats
import io.github.jacquesfize.hikewithvertigo.ui.Palette
import io.github.jacquesfize.hikewithvertigo.ui.Type
import io.github.jacquesfize.hikewithvertigo.ui.equipmentIcon
import io.github.jacquesfize.hikewithvertigo.ui.levelMark
import io.github.jacquesfize.hikewithvertigo.ui.printedProfile
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** The hike as it stood on screen when the person asked for an export. */
internal class Subject(
    val trek: OpenTrek, val scored: ScoredTrek, val settings: VertigoSettings, val layer: MapLayer,
    /** Metres, and share of the trail. */
    val exposed: Double, val share: Double,
)

/**
 * Turns the content of an export into blocks [width] pixels wide. [u] pixels make one unit of the design, a point on paper.
 * Uses the text and drawing tools of the screens, but no view: any thread will do.
 */
internal class Writer(private val context: Context, val width: Float, val u: Float) {
    private val resources = context.resources
    val formats = Formats(resources)
    /** The size of texts chosen for the phone does not apply to paper. */
    val density = Density(u, 1f)
    private val measurer = measurer(density)
    private fun measurer(density: Density) =
        TextMeasurer(createFontFamilyResolver(context), LocaleList(formats.numbers.locale.toLanguageTag()), density, LayoutDirection.Ltr)

    /** Without special figures nor joined letters: PDF readers could neither copy them, search them nor read them aloud. */
    val body = Type.Body.copy(fontSize = 10.sp, fontFeatureSettings = "'liga' 0, 'clig' 0, 'dlig' 0")
    val bold = body.copy(fontWeight = FontWeight.Bold)
    val small = body.copy(fontSize = 8.5.sp, color = Palette.InkSoft)
    private val hero = body.copy(fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
    private val title = body.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold)

    fun text(id: Int, vararg values: Any): String = resources.getString(id, *values)
    fun pair(name: String, value: String) = text(R.string.exports_pair, name, value)

    private fun lay(text: String, style: TextStyle, room: Float = width, lines: Int = Int.MAX_VALUE) = measurer.measure(
        text, style, TextOverflow.Ellipsis, maxLines = lines, constraints = Constraints(maxWidth = max(1, ceil(room).toInt())),
    )

    fun paragraph(text: String, style: TextStyle = body, before: Float = 4f, keep: Boolean = false, lines: Int = Int.MAX_VALUE): Block {
        val words = lay(text, style, lines = lines)
        return Block(words.size.height.toFloat(), before * u, keep) { drawText(words) }
    }
    // Three lines at most: the name of the hike comes from the file and may be of any length
    fun hero(text: String) = paragraph(text, hero, lines = 3)
    fun title(text: String) = paragraph(text, title, before = 16f, keep = true, lines = 3)
    fun space(height: Float) = Block(height * u)

    /** Things side by side, going to the next line when there is no more room. */
    private fun flow(items: List<Pair<Size, DrawScope.() -> Unit>>, gap: Float, line: Float, before: Float, column: Float = 0f): Block {
        val places = mutableListOf<Offset>()
        var x = 0f
        var y = 0f
        var tallest = 0f
        for ((size, _) in items) {
            if (x > 0 && x + size.width > width + 0.5f) {
                x = 0f
                y += tallest + line * u
                tallest = 0f
            }
            places += Offset(x, y)
            x += max(size.width, column) + gap * u
            tallest = max(tallest, size.height)
        }
        return Block(y + tallest, before * u) {
            items.forEachIndexed { i, (_, draw) -> translate(places[i].x, places[i].y) { draw() } }
        }
    }

    /** The route in figures. */
    fun facts(subject: Subject): Block {
        val s = subject.trek.analysis.stats
        return flow(
            listOf(
                R.string.stats_distance to formats.length(s.length), R.string.stats_ascent to formats.metres(s.ascent),
                R.string.stats_descent to formats.metres(s.descent),
                R.string.stats_altitude to text(R.string.stats_range, formats.metres(s.minEle), formats.metres(s.maxEle)),
                R.string.report_exposed to if (subject.exposed > 0) "${formats.length(subject.exposed)} (${formats.percent(subject.share)})" else text(R.string.report_none),
            ).map { (name, value) ->
                val top = lay(text(name), small)
                val under = lay(value, bold)
                Size(max(top.size.width, under.size.width).toFloat(), (top.size.height + under.size.height).toFloat()) to {
                    drawText(top)
                    drawText(under, topLeft = Offset(0f, top.size.height.toFloat()))
                }
            },
            gap = 22f, line = 6f, before = 10f,
        )
    }

    /** What the analysis had to do without. */
    fun warnings(subject: Subject): List<Block> = listOfNotNull(
        when (subject.trek.analysis.terrain) {
            TerrainSource.IGN -> null
            TerrainSource.TERRARIUM -> R.string.stats_terrarium
            TerrainSource.MIXED -> R.string.stats_mixed
        },
        R.string.stats_osm_missing.takeIf { !subject.trek.analysis.osmAvailable },
    ).map { paragraph(text(it), bold, before = 8f) }

    fun legend(before: Float = 8f): Block = flow(
        (4 downTo 1).map { level ->
            val name = lay(formats.level(level), small)
            Size(32 * u + name.size.width, name.size.height.toFloat()) to {
                translate(0f, name.size.height / 2 - 7 * u) { levelMark(level, u) }
                drawText(name, topLeft = Offset(32 * u, 0f))
            }
        },
        gap = 12f, line = 3f, before,
    )

    /** Drawn a little smaller than on screen, as in the web report. */
    fun profile(subject: Subject): Block {
        val scale = width / 680
        val size = Size(width, 200 * scale)
        val own = Density(scale)
        val drawing = printedProfile(subject.trek, subject.scored, size, own, formats, measurer(own))
        return Block(size.height, 14 * u) { drawIntoCanvas { CanvasDrawScope().draw(own, LayoutDirection.Ltr, it, size, drawing) } }
    }

    fun picture(bitmap: Bitmap, tallest: Float, before: Float = 4f): Block {
        val scale = min(width / bitmap.width, tallest * u / bitmap.height)
        val size = IntSize((bitmap.width * scale).toInt(), (bitmap.height * scale).toInt())
        val image = bitmap.asImageBitmap()
        return Block(size.height.toFloat(), before * u, keepWithNext = true) { drawImage(image, dstSize = size, filterQuality = FilterQuality.High) }
    }

    /** The last column takes the room left; the others are as wide as their words. */
    fun table(head: List<String>, rows: List<List<String>>): List<Block> {
        val gap = 9 * u
        val pad = 4 * u
        val cells = (listOf(head.map { lay(it, bold) }) + rows.map { row -> row.mapIndexed { i, s -> lay(s, if (i == 1) bold else body) } })
        val last = head.lastIndex
        val left = FloatArray(head.size)
        for (i in 1..last) left[i] = left[i - 1] + cells.maxOf { it[i - 1].size.width } + gap
        fun row(cells: List<TextLayoutResult>, keep: Boolean, header: Block?): Block {
            val height = cells.maxOf { it.size.height } + 2 * pad
            return Block(height, keepWithNext = keep, header = header) {
                cells.forEachIndexed { i, c -> drawText(c, topLeft = Offset(left[i], pad)) }
                drawLine(Palette.Ink, Offset(0f, height), Offset(this@Writer.width, height), 0.75f * u)
            }
        }
        val first = row(cells[0], keep = true, header = null)
        return listOf(first) + rows.indices.map { r ->
            row(cells[r + 1].dropLast(1) + lay(rows[r][last], body, width - left[last]), keep = false, first)
        }
    }

    /** One block per line of two, so that a long list can go over several pages. */
    fun equipment(subject: Subject): List<Block> = subject.trek.equipment.map { e ->
        val words = lay("${formats.equipment(e.kind)}, ${formats.place(e.startDist, e.endDist)}", body, width / 2 - 24 * u)
        Size(18 * u + words.size.width, max(14 * u, words.size.height.toFloat())) to { scope: DrawScope ->
            scope.equipmentIcon(e.kind, 14 * u / 32)
            scope.drawText(words, topLeft = Offset(18 * u, 0f))
        }
    }.chunked(2).map { line -> flow(line.map { (size, draw) -> size to { draw(this) } }, gap = 12f, line = 0f, before = 4f, column = (width - 12 * u) / 2) }

    /** Who must be named on a view of the map, as Credits() does on screen. */
    fun credits(subject: Subject): String = when {
        subject.layer != MapLayer.OSM -> text(R.string.credit_ign)
        subject.trek.analysis.terrain == TerrainSource.TERRARIUM -> text(R.string.credit_osm)
        else -> "${text(R.string.credit_osm)}, ${text(R.string.credit_relief_ign)}"
    }
}
