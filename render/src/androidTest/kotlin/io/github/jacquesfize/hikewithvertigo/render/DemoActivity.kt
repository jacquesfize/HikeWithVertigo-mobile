package io.github.jacquesfize.hikewithvertigo.render

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.FrameLayout
import io.github.jacquesfize.hikewithvertigo.core.Bounds
import io.github.jacquesfize.hikewithvertigo.core.Equipment
import io.github.jacquesfize.hikewithvertigo.core.HeightGrid
import io.github.jacquesfize.hikewithvertigo.core.Here
import io.github.jacquesfize.hikewithvertigo.core.LonLat
import io.github.jacquesfize.hikewithvertigo.core.MapLayer
import io.github.jacquesfize.hikewithvertigo.core.Plant
import io.github.jacquesfize.hikewithvertigo.core.PlantKind
import io.github.jacquesfize.hikewithvertigo.core.ScoredTrek
import io.github.jacquesfize.hikewithvertigo.core.Spot
import io.github.jacquesfize.hikewithvertigo.core.TerrainSource
import io.github.jacquesfize.hikewithvertigo.core.TrackSample
import io.github.jacquesfize.hikewithvertigo.core.fixtureTrek
import java.io.File
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The invented trail runs west to east along this line. */
private fun trailY(x: Double) = sin((x + 1350) / 9 / 25) * 220

/** A cliff south of the first section, a ridge under the second one, and unknown ground in the north-west corner. */
class DemoSource(var wait: Long = 300, /** 20 m deep, across the trail, for a bridge. */ @Volatile var gully: Boolean = false) : SceneSource {
    @Volatile var failTerrain = false
    @Volatile var failMap = false
    @Volatile var terrains = 0
    @Volatile var maps = 0
    @Volatile var gardens = 0
    @Volatile var failPlants = false

    private fun height(x: Double, y: Double): Double {
        if (x < -1300 && y > 330) return Double.NaN
        val away = y - trailY(x)
        var h = 1400 + (x + 1350) * 0.2 + away * 0.15 + sin(x / 90) * sin(y / 70) * 9
        // Cliff: 60 m lower within a few metres, south of the trail
        val cliff = exp(-((x + 135) / 260).let { it * it * it * it })
        h -= 60 * cliff / (1 + exp((away + 8) / 2.5))
        // Ridge: steep on both sides
        val ridge = exp(-((x - 684) / 160).let { it * it * it * it })
        h -= ridge * 45 * (1 - exp(-abs(away) / 40))
        // A hill that hides part of the trail from the south
        h += 170 * exp(-((x + 900).let { it * it } + (y + 230).let { it * it }) / 15000)
        // Between samples 130 and 134
        if (gully && x > -178 && x < -148) h -= 20
        return h
    }

    override suspend fun terrain(bounds: Bounds, origin: LonLat, cellSize: Double): HeightGrid {
        terrains++
        delay(wait)
        if (failTerrain) error("terrain asked to fail")
        val w = ((bounds.maxX - bounds.minX) / cellSize).roundToInt()
        val h = ((bounds.maxY - bounds.minY) / cellSize).roundToInt()
        val data = FloatArray(w * h) {
            height(bounds.minX + (it % w + 0.5) / w * (bounds.maxX - bounds.minX), bounds.maxY - (it / w + 0.5) / h * (bounds.maxY - bounds.minY)).toFloat()
        }
        return HeightGrid(bounds, w, h, data, TerrainSource.IGN)
    }

    /** One of each kind in turn, every 9 m. */
    override suspend fun plants(bounds: Bounds, origin: LonLat, trail: List<TrackSample>, woods: Bounds?): List<Plant> {
        val (bounds, near) = (woods ?: bounds) to bounds
        gardens++
        delay(wait)
        if (failPlants) error("plants asked to fail")
        return (floor(bounds.minX / 9).toInt()..floor(bounds.maxX / 9).toInt()).flatMap { i ->
            (floor(bounds.minY / 9).toInt()..floor(bounds.maxY / 9).toInt()).mapNotNull { j ->
                val kind = PlantKind.entries[(i + 3 * j).mod(4)]
                val small = kind == PlantKind.SHRUB || kind == PlantKind.ROCK
                if (small && (i * 9.0 !in near.minX..near.maxX || j * 9.0 !in near.minY..near.maxY)) return@mapNotNull null
                val height = when (kind) { PlantKind.CONIFER -> 13f; PlantKind.BROADLEAF -> 11f; PlantKind.SHRUB -> 1.2f; PlantKind.ROCK -> 0.8f }
                val width = when (kind) { PlantKind.CONIFER -> 4.5f; PlantKind.BROADLEAF -> 6f; PlantKind.SHRUB -> 1.8f; PlantKind.ROCK -> 1.4f }
                Plant(kind, i * 9.0, j * 9.0, height, width, (i * 7 + j * 3) % 6f).takeIf { abs(it.y - trailY(it.x)) > 6 }
            }
        }
    }

    /** Checks of 100 m, the four sides by name, and the true line of the trail in pink. */
    override suspend fun map(layer: MapLayer, bounds: Bounds, origin: LonLat, whole: Boolean, close: Boolean): Bitmap {
        maps++
        delay(wait)
        if (failMap) error("map asked to fail")
        val k = 2048 / maxOf(bounds.maxX - bounds.minX, bounds.maxY - bounds.minY)
        val bitmap = Bitmap.createBitmap(((bounds.maxX - bounds.minX) * k).roundToInt(), ((bounds.maxY - bounds.minY) * k).roundToInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        fun px(x: Double) = ((x - bounds.minX) * k).toFloat()
        fun py(y: Double) = ((bounds.maxY - y) * k).toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val (light, dark) = if (layer == MapLayer.PHOTO) 0xFF33502C to 0xFF24401F else 0xFFF2EFE4 to 0xFFDDE6CC
        for (i in floor(bounds.minX / 100).toInt()..floor(bounds.maxX / 100).toInt()) for (j in floor(bounds.minY / 100).toInt()..floor(bounds.maxY / 100).toInt()) {
            paint.color = (if ((i + j) % 2 == 0) light else dark).toInt()
            canvas.drawRect(px(i * 100.0), py(j * 100.0 + 100), px(i * 100.0 + 100), py(j * 100.0), paint)
            paint.color = Color.GRAY
            paint.textSize = (14 * k).toFloat()
            canvas.drawText("${i * 100},${j * 100}", px(i * 100.0 + 5), py(j * 100.0 + 5), paint)
        }
        paint.color = Color.BLUE
        paint.textSize = (90 * k).toFloat()
        paint.textAlign = Paint.Align.CENTER
        for ((name, x, y) in listOf(Triple("NORTH", 0.0, 400.0), Triple("SOUTH", 0.0, -480.0), Triple("WEST", -1480.0, 0.0), Triple("EAST", 1500.0, 0.0))) {
            canvas.drawText(name, px(x), py(y), paint)
        }
        paint.color = Color.MAGENTA
        paint.strokeWidth = (3 * k).toFloat()
        for (i in 0 until 300) {
            val x = i * 9.0 - 1350
            canvas.drawLine(px(x), py(trailY(x)), px(x + 9), py(trailY(x + 9)), paint)
        }
        return bitmap
    }
}

/** Shows what the scene reports: a ring for a section in view, a cross for a hidden one, a dot for each point of the trail. */
private class SpotsView(context: Context) : View(context) {
    var spots = emptyList<Spot>()
    var trail = FloatArray(0)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 5f; textSize = 36f }
    override fun onDraw(canvas: Canvas) {
        paint.color = Color.BLACK
        paint.strokeWidth = 2f
        canvas.drawPoints(trail, paint)
        paint.strokeWidth = 5f
        for (s in spots) {
            if (s.visible) canvas.drawCircle(s.x, s.y, 34f, paint)
            else canvas.drawLine(s.x - 20, s.y - 20, s.x + 20, s.y + 20, paint)
            canvas.drawText(s.id, s.x + 40, s.y, paint)
        }
    }
}

/**
 * Invented hike, to look at the map without the network or the app. Driven from a computer:
 * adb shell am start -n <package>/.DemoActivity --es do "contours on;select 0"
 */
class DemoActivity : Activity() {
    val source = DemoSource()
    lateinit var map: OverviewView
    lateinit var root: FrameLayout
    private lateinit var marks: SpotsView
    val events = mutableListOf<String>()
    val spots get() = marks.spots
    val fixture = fixtureTrek().let { (trek, scored) ->
        // One more kind at the same place, to see two signs above each other, and a bridge
        trek.copy(metrics = trek.metrics.mapIndexed { i, m ->
            if (i in 140..150) m.copy(equipment = listOf(Equipment.CABLE, Equipment.LADDER)) else if (i in 60..62) m.copy(equipment = listOf(Equipment.BRIDGE)) else m
        }) to scored
    }

    /** Everything on the first section: a ladder, a bridge over the gully, then a cable with the ladder's sign above. */
    val equipped = fixture.first.copy(metrics = fixture.first.metrics.mapIndexed { i, m ->
        m.copy(equipment = when (i) {
            123 -> listOf(Equipment.LADDER)
            in 131..133 -> listOf(Equipment.BRIDGE)
            in 138..142 -> listOf(Equipment.CABLE)
            146 -> listOf(Equipment.VIA_FERRATA, Equipment.ASSISTED)
            else -> emptyList()
        })
    })
    var walk: WalkView? = null
    var tip: EquipmentTip? = null
    val walked = mutableListOf<Double>()

    /** Opens the walk over the map, as the app does. */
    fun openWalk(section: Int = 0) {
        source.gully = true
        val view = WalkView(this, source)
        view.listener = object : WalkListener {
            override fun onWalk(dist: Double, playing: Boolean, atEnd: Boolean) {
                walked += dist
                if (atEnd) note("walk end")
            }
            override fun onEquipment(tip: EquipmentTip?) { this@DemoActivity.tip = tip }
            override fun onLoading(loading: Boolean) = note("walk loading $loading")
            override fun onError(error: SceneError) = note("walk error $error")
        }
        root.addView(view)
        walk = view
        view.show(equipped, fixture.second, fixture.second.sections[section])
    }
    fun closeWalk() {
        root.removeView(walk)
        walk = null
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        root = FrameLayout(this)
        marks = SpotsView(this)
        map = OverviewView(this, source)
        map.listener = object : OverviewListener {
            override fun onSelect(sectionId: String) {
                note("select $sectionId")
                map.select(fixture.second.sections.first { it.id == sectionId })
            }
            override fun onSpots(spots: List<Spot>, trail: FloatArray) {
                marks.spots = spots
                marks.trail = trail
                if (marks.visibility == View.VISIBLE) marks.invalidate()
            }
            override fun onLoading(loading: Boolean) = note("loading $loading")
            override fun onError(error: SceneError) = note("error $error")
            override fun onFollowEnd() = note("follow end")
        }
        root.addView(map)
        root.addView(marks)
        setContentView(root)
        map.setTrek(fixture.first, fixture.second)
        obey(intent)
    }

    private fun note(text: String) {
        events += text
        Log.i("RenderDemo", text)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        obey(intent)
    }

    private fun obey(intent: Intent) {
        for (order in intent.getStringExtra("do").orEmpty().split(';').map(String::trim)) {
            val word = order.split(' ')
            when (word[0]) {
                "contours" -> map.setContours(word[1] == "on")
                "plants" -> { map.setPlants(word[1] == "on"); walk?.setPlants(word[1] == "on") }
                "flat" -> map.setFlat(word[1] == "on")
                "layer" -> map.setLayer(MapLayer.valueOf(word[1]))
                "select" -> map.select(word.getOrNull(1)?.let { fixture.second.sections[it.toInt()] })
                "visit" -> map.visit(word[1].toInt(), word[2].toInt())
                "hover" -> map.hover(word.getOrNull(1)?.toInt())
                "here" -> map.setHere(Here(word[1].toDouble(), word[2].toDouble(), word[3].toDouble(), word.getOrNull(4) != "old"), word.getOrNull(4) == "follow")
                "insets" -> map.setInsets(word[1].toInt(), word[2].toInt())
                "spots" -> marks.visibility = if (word[1] == "on") View.VISIBLE else View.GONE
                "levels" -> map.setLevels(ScoredTrek(FloatArray(301), IntArray(301) { it / 61 }, fixture.second.sections))
                "walk" -> openWalk(word.getOrNull(1)?.toInt() ?: 0)
                "close" -> closeWalk()
                "play" -> walk?.play()
                "pause" -> walk?.pause()
                "move" -> walk?.move(word[1].toInt())
                "seek" -> walk?.seek(word[1].toDouble())
                "photo" -> walk?.setLayer(MapLayer.PHOTO)
                "detach" -> root.removeView(map)
                "attach" -> root.addView(map, 0)
                "count" -> Log.i("RenderDemo", "drawn ${map.drawn}")
                "fail" -> { source.failTerrain = word[1] == "terrain"; source.failMap = word[1] == "map" }
                "reload" -> { map.setTrek(null, null); map.setTrek(fixture.first, fixture.second) }
                "capture" -> MainScope().launch {
                    val picture = map.capture()
                    picture?.let { File(filesDir, "capture.png").outputStream().use { out -> it.compress(Bitmap.CompressFormat.PNG, 100, out) } }
                    Log.i("RenderDemo", "capture ${picture?.width} x ${picture?.height}")
                }
            }
        }
    }
}
