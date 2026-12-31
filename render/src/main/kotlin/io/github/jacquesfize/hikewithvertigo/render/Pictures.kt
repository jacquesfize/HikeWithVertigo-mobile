package io.github.jacquesfize.hikewithvertigo.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import io.github.jacquesfize.hikewithvertigo.core.Equipment

/** Names of the small pictures standing on the map. They are drawn on demand, on any thread. */
internal object Pictures {
    const val START = "start"
    const val END = "end"
    const val LOOP = "loop"
    const val DOT = "dot"
    const val HERE = "here"
    const val HERE_OLD = "here-old"
    /** Blue is on no other mark nor level, and is where people look for themselves on a map. */
    const val BLUE = 0xFF1F5FE0
    const val GREY = 0xFF5F6E72
    fun equipment(kind: Equipment) = "equipment:${kind.name}"
    fun altitude(level: Int) = "altitude:$level"

    /** Width over height of an altitude. */
    const val ALTITUDE_RATIO = 132f / 48f
    const val PIN_RATIO = 96f / 120f

    fun draw(name: String): Bitmap {
        val kind = name.substringBefore(':')
        return when (kind) {
            "altitude" -> picture(132, 48) { altitude(name.substringAfter(':')) }
            "equipment" -> picture(96, 96) { sign(Equipment.valueOf(name.substringAfter(':'))) }
            DOT -> picture(96, 96) {
                drawCircle(48f, 48f, 34f, fill(WHITE))
                drawCircle(48f, 48f, 34f, stroke(INK, 16f))
            }
            HERE -> picture(96, 96) {
                drawCircle(48f, 48f, 42f, fill(WHITE))
                drawCircle(48f, 48f, 31f, fill(BLUE.toInt()))
            }
            // Hollow, not only grey: this position is no longer sure
            HERE_OLD -> picture(96, 96) {
                drawCircle(48f, 48f, 42f, fill(WHITE))
                drawCircle(48f, 48f, 26f, stroke(GREY.toInt(), 11f))
            }
            else -> picture(96, 120) { pin(kind) }
        }
    }

    private const val INK = 0xFF12343B.toInt()
    private const val LAKE = 0xFF1B7A8C.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val BROWN = 0xFF5A3218.toInt()

    private fun picture(width: Int, height: Int, draw: Canvas.() -> Unit) =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { Canvas(it).draw() }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).also { it.color = color }
    private fun stroke(color: Int, width: Float) = fill(color).apply {
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }

    private fun Canvas.altitude(text: String) {
        val paint = stroke(WHITE, 9f).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = 34f
            textAlign = Paint.Align.CENTER
        }
        val y = 24 - (paint.ascent() + paint.descent()) / 2
        drawText(text, 66f, y, paint)
        paint.style = Paint.Style.FILL
        paint.color = BROWN
        drawText(text, 66f, y, paint)
    }

    /** Start, end and loop differ by shape, not only by colour. */
    private fun Canvas.pin(kind: String) {
        val outline = Path().apply {
            arcTo(RectF(10f, 8f, 86f, 84f), 144f, 252f)
            lineTo(48f, 115f)
            close()
        }
        drawPath(outline, fill(if (kind == END) INK else LAKE))
        drawPath(outline, stroke(WHITE, 7f))
        when (kind) {
            START -> drawPath(Path().apply { moveTo(37f, 27f); lineTo(68f, 46f); lineTo(37f, 65f); close() }, fill(WHITE))
            END -> drawRect(32f, 30f, 64f, 62f, fill(WHITE))
            else -> drawCircle(48f, 46f, 16f, stroke(WHITE, 9f))
        }
    }

    private fun Canvas.sign(kind: Equipment) {
        val square = RectF(4f, 4f, 92f, 92f)
        drawRoundRect(square, 18f, 18f, fill(WHITE))
        drawRoundRect(square, 18f, 18f, stroke(INK, 6f))
        translate(12f, 12f)
        scale(3f, 3f)
        drawPath(icon(kind), stroke(INK, 2.5f))
    }

    /** The line drawings of web/src/core/equipment.ts, on a 24 x 24 grid. */
    private fun icon(kind: Equipment) = Path().apply {
        fun line(vararg p: Float) {
            moveTo(p[0], p[1])
            for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1])
        }
        when (kind) {
            Equipment.VIA_FERRATA -> {
                line(7f, 13f, 7f, 16f)
                arcTo(RectF(7f, 11f, 17f, 21f), 180f, -180f)
                lineTo(17f, 8f)
                arcTo(RectF(7f, 3f, 17f, 13f), 0f, -180f)
                lineTo(11f, 13f)
            }
            Equipment.LADDER -> {
                line(8f, 3f, 8f, 21f)
                line(16f, 3f, 16f, 21f)
                for (y in floatArrayOf(7.5f, 12f, 16.5f)) line(8f, y, 16f, y)
            }
            Equipment.CABLE -> {
                moveTo(7.5f, 17.5f)
                cubicTo(13.5f, 17.5f, 10.5f, 6.5f, 16.5f, 6.5f)
                addCircle(5f, 17.5f, 2.5f, Path.Direction.CW)
                addCircle(19f, 6.5f, 2.5f, Path.Direction.CW)
            }
            Equipment.ASSISTED -> {
                line(3f, 7f, 21f, 7f)
                for (x in floatArrayOf(6f, 12f, 18f)) line(x, 7f, x, 20f)
            }
            Equipment.BRIDGE -> {
                line(4f, 5f, 4f, 19f)
                line(20f, 5f, 20f, 19f)
                line(2f, 16f, 22f, 16f)
                moveTo(4f, 6f)
                cubicTo(8f, 13f, 16f, 13f, 20f, 6f)
                line(12f, 11.5f, 12f, 16f)
            }
            Equipment.ROAD_BRIDGE -> {
                line(2f, 7f, 22f, 7f)
                line(3.5f, 7f, 3.5f, 19f)
                line(20.5f, 7f, 20.5f, 19f)
                moveTo(6.5f, 19f)
                arcTo(RectF(6.5f, 12f, 17.5f, 26f), 180f, 180f)
            }
        }
    }
}
