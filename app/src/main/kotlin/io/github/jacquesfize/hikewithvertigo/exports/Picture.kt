package io.github.jacquesfize.hikewithvertigo.exports

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.ui.geometry.Size
import androidx.core.graphics.createBitmap
import io.github.jacquesfize.hikewithvertigo.R
import java.io.IOException
import java.io.OutputStream
import kotlin.math.ceil
import kotlin.math.min

/** Space around the map, in units of the design. */
private const val GAP = 14f

/** The map as shown, then the figures, the levels and the credits map licences require. [map] is recycled. */
internal fun writePicture(context: Context, subject: Subject, map: Bitmap, out: OutputStream) {
    // The same share of the picture for the texts, whether the phone is held upright or sideways
    val u = min(map.width.toFloat(), map.height * 1.3f) / 440
    val gap = GAP * u
    val w = Writer(context, map.width.toFloat(), u)
    val blocks = buildList {
        add(w.picture(map, tallest = map.height / u))
        add(w.title(subject.trek.name))
        add(w.facts(subject))
        addAll(w.warnings(subject))
        add(w.legend(before = 12f))
        add(w.paragraph(w.text(R.string.brand_caution), before = 10f))
        add(w.paragraph("HikeWithVertigo. ${w.credits(subject)}", w.small, before = 2f))
    }
    val placed = paginate(blocks, Float.MAX_VALUE).single()
    val height = placed.last().let { it.top + it.block.height }
    val picture = createBitmap(ceil(map.width + 2 * gap).toInt(), ceil(height + 2 * gap).toInt())
    try {
        val canvas = Canvas(picture)
        canvas.drawColor(Color.WHITE)
        canvas.translate(gap, gap)
        drawBlocks(placed, canvas, w.density, Size(w.width, height))
        map.recycle()
        if (!picture.compress(Bitmap.CompressFormat.PNG, 100, out)) throw IOException("picture not written")
    } finally {
        picture.recycle()
    }
}
