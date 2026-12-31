package io.github.jacquesfize.hikewithvertigo.exports

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

/** Something that is never cut between two pages. All sizes in pixels. */
internal class Block(
    val height: Float,
    /** Space above, dropped at the top of a page. */
    val before: Float = 0f,
    /** A title must not end a page. */
    val keepWithNext: Boolean = false,
    /** Drawn again above this block when it starts a page: the head of a table. */
    val header: Block? = null,
    val draw: DrawScope.() -> Unit = {},
)

internal class Placed(val block: Block, val top: Float)

/** Shares blocks between pages of a given height. */
internal fun paginate(blocks: List<Block>, room: Float): List<List<Placed>> {
    val pages = mutableListOf(mutableListOf<Placed>())
    var y = 0f
    blocks.forEachIndexed { i, block ->
        var needed = block.height
        var last = i
        while (blocks[last].keepWithNext && last < blocks.lastIndex) {
            last++
            needed += blocks[last].before + blocks[last].height
        }
        if (pages.last().isEmpty()) Unit
        else if (y + block.before + needed <= room) y += block.before
        else {
            pages += mutableListOf<Placed>()
            y = 0f
            block.header?.let {
                pages.last() += Placed(it, 0f)
                y = it.height
            }
        }
        pages.last() += Placed(block, y)
        y += block.height
    }
    return pages
}

internal fun drawBlocks(blocks: List<Placed>, canvas: android.graphics.Canvas, density: Density, size: Size) =
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(canvas), size) {
        for (b in blocks) translate(0f, b.top) { b.block.draw(this) }
    }
