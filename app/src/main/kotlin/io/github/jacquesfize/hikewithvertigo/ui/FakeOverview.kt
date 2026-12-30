package io.github.jacquesfize.hikewithvertigo.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import io.github.jacquesfize.hikewithvertigo.core.LEVEL_COLORS
import io.github.jacquesfize.hikewithvertigo.core.LEVEL_WIDTH
import io.github.jacquesfize.hikewithvertigo.core.MapLayer
import io.github.jacquesfize.hikewithvertigo.core.ScoredTrek
import io.github.jacquesfize.hikewithvertigo.core.Section
import io.github.jacquesfize.hikewithvertigo.core.Spot
import io.github.jacquesfize.hikewithvertigo.core.TrekAnalysis
import io.github.jacquesfize.hikewithvertigo.render.Overview
import io.github.jacquesfize.hikewithvertigo.render.OverviewListener
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** FAKE map, to replace with the OverviewView of :render: a flat trail seen at an angle, without terrain. */
internal class FakeOverview(context: Context) : View(context), Overview {
    override var listener: OverviewListener? = null
    private var trek: TrekAnalysis? = null
    private var scored: ScoredTrek? = null
    private var stretch: IntRange? = null
    private var hovered: Int? = null
    private var insets = 0 to 0
    private var ground = 0xFFD5DED0.toInt()
    private var contours = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    override fun setTrek(trek: TrekAnalysis?, scored: ScoredTrek?) { this.trek = trek; this.scored = scored; stretch = null; moved() }
    override fun setLevels(scored: ScoredTrek) { this.scored = scored; moved() }
    override fun setLayer(layer: MapLayer) {
        ground = when (layer) { MapLayer.IGN -> 0xFFD5DED0; MapLayer.PHOTO -> 0xFF8DA07F; MapLayer.OSM -> 0xFFE8E2D2 }.toInt()
        invalidate()
    }
    override fun setContours(shown: Boolean) { contours = shown; invalidate() }
    override fun select(section: Section?) { stretch = section?.let { it.start..it.end }; moved() }
    override fun visit(from: Int, to: Int) { stretch = from..to; moved() }
    override fun hover(sample: Int?) { hovered = sample; invalidate() }
    override fun setInsets(top: Int, bottom: Int) { insets = top to bottom; moved() }
    override suspend fun capture(): Bitmap? = null
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = moved()

    private fun moved() {
        val trek = trek ?: return invalidate()
        if (width > 0) {
            val spots = scored?.sections.orEmpty().map { s -> place(trek, s.peak).let { (x, y) -> Spot(s.id, x, y, x in 0f..width.toFloat() && y in 0f..height.toFloat()) } }
            val trail = trek.samples.indices.step(3).flatMap { place(trek, it).toList() }.toFloatArray()
            listener?.onSpots(spots, trail)
        }
        invalidate()
    }

    private fun place(trek: TrekAnalysis, i: Int): Pair<Float, Float> {
        val seen = (stretch ?: trek.samples.indices).let { max(0, it.first - 15)..min(trek.samples.lastIndex, it.last + 15) }
        val around = seen.map { trek.samples[it] }
        val scale = width * 0.8 / max(200.0, around.maxOf { it.x } - around.minOf { it.x })
        val cx = (around.maxOf { it.x } + around.minOf { it.x }) / 2
        val cy = (around.maxOf { it.y } + around.minOf { it.y }) / 2
        val s = trek.samples[i]
        val middle = (insets.first + height - insets.second) / 2.0
        return (width / 2 + (s.x - cx) * scale).toFloat() to (middle - (s.y - cy) * scale * 0.5).toFloat()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(ground)
        val trek = trek ?: return
        val dp = resources.displayMetrics.density
        paint.color = 0x4412343B
        paint.strokeWidth = dp
        if (contours) for (k in 0..height step (24 * dp).toInt()) canvas.drawLine(0f, k.toFloat(), width.toFloat(), k + 60 * dp, paint)
        for (i in 1..trek.samples.lastIndex) {
            val level = scored?.levels?.get(i) ?: 0
            val (x0, y0) = place(trek, i - 1)
            val (x1, y1) = place(trek, i)
            paint.color = LEVEL_COLORS[level].toInt()
            paint.strokeWidth = (LEVEL_WIDTH[level] * 3.5 * dp).toFloat()
            canvas.drawLine(x0, y0, x1, y1, paint)
        }
        hovered?.let { place(trek, it) }?.let { (x, y) ->
            paint.color = 0xFF12343B.toInt()
            canvas.drawCircle(x, y, 7 * dp, paint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val trek = trek ?: return false
        if (event.action != MotionEvent.ACTION_UP) return true
        scored?.sections?.minByOrNull { s -> place(trek, s.peak).let { (x, y) -> hypot(x - event.x, y - event.y) } }?.let {
            val (x, y) = place(trek, it.peak)
            if (hypot(x - event.x, y - event.y) < 40 * resources.displayMetrics.density) listener?.onSelect(it.id)
        }
        return true
    }
}
