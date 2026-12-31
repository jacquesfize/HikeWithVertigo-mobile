package io.github.jacquesfize.hikewithvertigo.render

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.opengl.GLSurfaceView
import android.os.SystemClock
import android.view.MotionEvent
import android.view.MotionEvent.PointerCoords
import android.view.MotionEvent.PointerProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jacquesfize.hikewithvertigo.core.Here
import io.github.jacquesfize.hikewithvertigo.core.MapLayer
import io.github.jacquesfize.hikewithvertigo.core.ScoredTrek
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** On a real graphics context: gestures, loading, life cycle. */
@RunWith(AndroidJUnit4::class)
class OverviewViewTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var activity: DemoActivity
    private val map get() = activity.map

    @Before fun open() {
        val intent = Intent(instrumentation.targetContext, DemoActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        activity = instrumentation.startActivitySync(intent) as DemoActivity
        rest()
    }
    @After fun close() = main { activity.finish() }

    private fun <T> main(work: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(work) }
        return result!!.getOrThrow()
    }
    private fun until(what: String, seconds: Int = 15, test: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + seconds * 1000
        while (!main(test)) {
            assertTrue("Waited too long: $what", SystemClock.uptimeMillis() < end)
            Thread.sleep(50)
        }
    }
    /** Nothing loads and nothing is drawn for a second. */
    private fun rest() {
        until("first loading") { activity.events.any { it == "loading false" } }
        var before = -1
        until("rest", 30) {
            val now = map.drawn
            (now == before).also { before = now; if (!it) return@until false }
        }
        Thread.sleep(1200)
        until("rest", 30) { (map.drawn == before).also { before = map.drawn; if (!it) Thread.sleep(1200) } }
    }

    /** Two fingers around the middle of the view, at a distance and an angle, going from the first state to the second. */
    private fun fingers(spread: Pair<Float, Float>, angle: Pair<Double, Double> = 0.0 to 0.0, y: Pair<Float, Float> = 0f to 0f) {
        val start = SystemClock.uptimeMillis()
        val properties = Array(2) { PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        fun send(action: Int, count: Int, t: Float) = main {
            val s = spread.first + (spread.second - spread.first) * t
            val a = angle.first + (angle.second - angle.first) * t
            val middle = map.height / 2f + y.first + (y.second - y.first) * t
            val at = Array(2) { i ->
                val side = if (i == 0) -0.5f else 0.5f
                PointerCoords().apply { x = map.width / 2f + side * s * cos(a).toFloat(); this.y = middle + side * s * sin(a).toFloat(); pressure = 1f; size = 1f }
            }
            val e = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, count, properties, at, 0, 0, 1f, 1f, 0, 0, 0, 0)
            map.dispatchTouchEvent(e)
            e.recycle()
        }
        val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        send(MotionEvent.ACTION_DOWN, 1, 0f)
        send(MotionEvent.ACTION_POINTER_DOWN or second, 2, 0f)
        for (i in 1..20) { send(MotionEvent.ACTION_MOVE, 2, i / 20f); Thread.sleep(16) }
        send(MotionEvent.ACTION_POINTER_UP or second, 2, 1f)
        send(MotionEvent.ACTION_UP, 1, 1f)
    }

    private fun direction() = main { map.camera.position - map.camera.target }

    @Test fun drawsNothingAtRest() {
        val before = main { map.drawn }
        Thread.sleep(3000)
        assertEquals(before, main { map.drawn })
    }

    private fun Bitmap.count(near: (Int) -> Boolean) = (0 until width step 3).sumOf { x -> (0 until height step 3).count { y -> near(getPixel(x, y)) } }
    private fun picture(name: String) = runBlocking { withContext(Dispatchers.Main) { map.capture() } }!!.also { p ->
        File(activity.filesDir, "$name.png").outputStream().use { p.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    /** Pixels in the colour of the hardest level. */
    private fun Bitmap.trail() = count { abs(Color.red(it) - 0x7A) < 6 && abs(Color.green(it) - 0x2E) < 6 && abs(Color.blue(it) - 0x9E) < 6 }

    @Test fun showsPlantsUpCloseNeverOverTheTrail() {
        main { map.setLevels(ScoredTrek(FloatArray(301), IntArray(301) { 4 }, activity.fixture.second.sections)) }
        main { map.setPlants(true) }
        rest()
        assertEquals("nothing from afar", 0, activity.source.gardens)
        main { map.visit(150, 150) }
        until("plants") { map.planted3d > 0 }
        rest()
        val with = picture("plants")
        assertEquals("asked for once", 1, activity.source.gardens)
        main { map.setPlants(false) }
        rest()
        val without = picture("no-plants")
        assertEquals(0, main { map.planted3d })
        val (a, b) = with.trail() to without.trail()
        assertTrue("trail $a, without plants $b", a > 100 && abs(a - b) <= b / 100)
        assertTrue("they show", with.count { Color.green(it) in 40..150 && Color.green(it) > Color.blue(it) + 15 && Color.green(it) > Color.red(it) } > 500)

        // From straight above they are neither drawn nor asked for
        main { map.setPlants(true); map.setFlat(true) }
        rest()
        assertEquals(1, activity.source.gardens)
        // Failing is no news, and is not tried again and again
        activity.source.failPlants = true
        main { map.setFlat(false) }
        until("another try") { activity.source.gardens == 2 }
        rest()
        assertEquals(2, activity.source.gardens)
        assertTrue(main { activity.events.none { "error" in it } })
    }

    @Test fun asksForNoPlantsWhereThePersonIs() {
        main { map.setHere(Here(-135.0, 0.0, 10.0, true), follow = true) }
        rest()
        main { map.setPlants(true) }
        rest()
        main { map.setHere(Here(-135.0, 0.0, 10.0, true), follow = false) }
        rest()
        assertEquals("the camera still stands where the person is", 0, activity.source.gardens)
        // On their way when following starts
        main { map.visit(250, 250) }
        until("asked") { activity.source.gardens == 1 }
        main { map.setHere(Here(-135.0, 0.0, 10.0, true), follow = true) }
        rest()
        assertEquals(1, activity.source.gardens)
    }

    @Test fun twoFingersZoomTurnAndTilt() {
        val before = direction()
        fingers(300f to 700f)
        val near = direction()
        assertTrue("zoom ${before.length} -> ${near.length}", near.length < before.length * 0.6)
        fingers(600f to 600f, 0.0 to 0.8)
        val turned = direction()
        assertTrue("turn", turned.x > turned.length * 0.2)
        fingers(400f to 400f, y = 300f to -100f)
        val low = direction()
        assertTrue("tilt", low.y / low.length < turned.y / turned.length - 0.1)
        assertEquals(turned.x / hypot(turned.x, turned.z), low.x / hypot(low.x, low.z), 0.02)
        rest()
    }

    @Test fun tellsWhenAMountainHidesASection() {
        // A section right behind the hill, seen from the south
        val section = activity.fixture.second.sections[0].copy(id = "hidden", start = 40, end = 62, peak = 50)
        fun seen() = main { activity.spots.first { it.id == "hidden" }.visible }
        main { map.setLevels(ScoredTrek(FloatArray(301), IntArray(301) { if (it in 40..62) 4 else 0 }, listOf(section))) }
        main { map.visit(40, 62) }
        rest()
        assertTrue("seen from above", seen())
        fingers(400f to 400f, y = 500f to -500f)
        rest()
        assertTrue("hidden from below", !seen())
        // Kept to be looked at: the hidden part of the trail must show faintly
        val picture = runBlocking { withContext(Dispatchers.Main) { map.capture() } }!!
        File(activity.filesDir, "hidden.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun loadsASharperSquareOnceTheCameraRests() {
        main { map.select(activity.fixture.second.sections[0]) }
        until("sharp square") { map.sharp }
        rest()
        // Resting must not load again and again
        val loads = activity.source.terrains
        main { map.hover(130) }
        Thread.sleep(1500)
        assertEquals(loads, activity.source.terrains)
        // The other map replaces both
        main { map.setLayer(MapLayer.PHOTO) }
        until("sharp square of the other map") { map.sharp }
    }

    @Test fun comesBackToTheSameViewAfterDetaching() {
        fingers(300f to 600f)
        rest()
        val before = direction()
        main { activity.root.removeView(map); activity.events.clear() }
        Thread.sleep(500)
        main { activity.root.addView(map, 0) }
        rest()
        assertTrue((direction() - before).length < 1)
        assertDrawn()
        assertTrue(main { activity.events.none { it.startsWith("error") } })
    }

    @Test fun survivesTheLossOfTheGraphicsContext() {
        val maps = activity.source.maps
        val stage = map.getChildAt(0) as GLSurfaceView
        main { stage.preserveEGLContextOnPause = false; stage.onPause() }
        Thread.sleep(300)
        main { activity.events.clear(); stage.onResume(); map.hover(10) }
        rest()
        assertTrue("the picture is loaded again", activity.source.maps > maps)
        assertDrawn()
    }

    @Test fun showsTheTrailAloneWithoutTerrain() {
        main {
            activity.source.failTerrain = true
            activity.events.clear()
            map.setTrek(null, null)
            map.setTrek(activity.fixture.first, activity.fixture.second)
        }
        rest()
        assertEquals(1, main { activity.events.count { it == "error TERRAIN" } })
        assertEquals(2, main { activity.spots.count { it.visible } })
    }

    @Test fun newestHikeWins() {
        main {
            activity.events.clear()
            repeat(5) { map.setTrek(null, null); map.setTrek(activity.fixture.first.copy(), activity.fixture.second) }
        }
        rest()
        assertEquals(listOf("loading true", "loading false"), main { activity.events.filter { it.startsWith("loading") }.distinct() })
        assertTrue(main { activity.events.none { it.startsWith("error") } })
        assertDrawn()
    }

    @Test fun followsThePersonUntilTheMapIsMoved() {
        main { map.setHere(Here(0.0, 0.0, 15.0), follow = true) }
        rest()
        fun away(x: Double) = main { map.camera.target.let { hypot(it.x - x, it.z) } }
        assertTrue("centred", away(0.0) < 5)
        main { map.setHere(Here(10.0, 0.0, 15.0), follow = true) }
        rest()
        assertTrue("a few steps do not move the map", away(0.0) < 5)
        main { map.setHere(Here(500.0, 0.0, 15.0), follow = true) }
        rest()
        assertTrue("caught up", away(500.0) < 5)
        fingers(300f to 500f)
        assertEquals(1, main { activity.events.count { it == "follow end" } })
        // Far from the hike there is nothing to follow
        main { map.setHere(Here(90_000.0, 0.0, 15.0), follow = true) }
        rest()
        assertTrue(away(0.0) < 3000)
        assertDrawn()
    }

    @Test fun picturesToShareLeaveThePositionOut() {
        fun Bitmap.blue() = (0 until width step 3).sumOf { x -> (0 until height step 3).count { y -> getPixel(x, y) == Pictures.BLUE.toInt() } }
        main { map.setHere(Here(0.0, 0.0, 60.0), follow = true) }
        rest()
        val screen = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false)
        assertTrue("shown on screen", screen.blue() > 20)
        repeat(3) {
            assertEquals(0, runBlocking { withContext(Dispatchers.Main) { map.capture() } }!!.blue())
        }
        rest()
        assertDrawn()
    }

    private fun requests() = main { activity.source.terrains to activity.source.maps }

    @Test fun followingAsksForNothing() {
        val before = requests()
        for (x in -900..900 step 300) {
            main { map.setHere(Here(x.toDouble(), 0.0, 15.0), follow = true) }
            rest()
        }
        assertTrue("close to the person", main { map.camera.distance } < 700)
        assertEquals(before, requests())
        main { map.setInsets(100, 300, 50) }
        rest()
        assertEquals("new insets", before, requests())
        main { map.setLayer(MapLayer.PHOTO) }
        rest()
        val other = before.copy(second = before.second + 1)
        assertEquals("only the whole map of the other layer", other, requests())
        main { map.setHere(null, follow = false) }
        rest()
        assertEquals("the camera still stands where the person was", other, requests())
        assertTrue(!main { map.sharp })
        fingers(300f to 500f)
        until("sharp square after moving the map") { map.sharp }
        assertEquals(other.first + 1 to other.second + 1, requests())
    }

    @Test fun followingBeforeTheTerrainIsReadyOnlyLoadsTheWholeTrail() {
        val before = requests()
        main {
            activity.events.clear()
            map.setTrek(null, null)
            map.setTrek(activity.fixture.first, activity.fixture.second)
            map.setHere(Here(500.0, 0.0, 15.0), follow = true)
        }
        rest()
        assertTrue("centred", main { hypot(map.camera.target.x - 500, map.camera.target.z) } < 5)
        assertEquals(before.first + 1 to before.second + 1, requests())
    }

    @Test fun followingDropsTheSquareOnItsWay() {
        val before = requests()
        activity.source.wait = 3000
        main { map.select(activity.fixture.second.sections[0]) }
        until("square asked for") { activity.source.terrains > before.first }
        val asked = requests()
        main { map.setHere(Here(500.0, 0.0, 15.0), follow = true) }
        Thread.sleep(5000)
        assertTrue(!main { map.sharp })
        assertEquals(asked, requests())
        // Leaving the person for a section loads the section, and nothing on the way
        activity.source.wait = 100
        main { map.select(null); map.select(activity.fixture.second.sections[0]) }
        until("sharp square of the section") { map.sharp }
        rest()
        assertEquals(asked.first + 1 to asked.second + 1, requests())
    }

    @Test fun leavingASectionKeepsTheViewUntilTheWholeTrailIsAskedFor() {
        val whole = main { map.camera.distance }
        main { map.select(activity.fixture.second.sections[0]) }
        rest()
        val close = main { map.camera }
        main { map.unselect() }
        rest()
        assertEquals(close, main { map.camera })
        main { map.select(null) }
        rest()
        assertEquals(whole, main { map.camera.distance }, 1.0)
    }

    @Test fun theViewFromAboveHoldsForTheNextPlaces() {
        fun height() = main { (map.camera.position - map.camera.target).normalized().y }
        main { map.setFlat(true) }
        rest()
        assertTrue(height() > 0.99)
        main { map.select(activity.fixture.second.sections[0]) }
        rest()
        assertTrue(height() > 0.99)
        assertDrawn()
        main { map.setFlat(false) }
        rest()
        assertTrue(height() < 0.95)
    }

    @Test fun theButtonsKeepFollowingAndLoadNothing() {
        main { map.setHere(Here(500.0, 0.0, 15.0), follow = true) }
        rest()
        val before = requests()
        val distance = main { map.camera.distance }
        main { map.zoom(2.0); map.faceNorth(); map.setFlat(true) }
        rest()
        assertTrue(main { map.camera.distance } < distance * 0.7)
        assertEquals(before, requests())
        assertTrue("follow end" !in activity.events)
    }

    @Test fun equipmentStandsOnTheMapUnderTheTrail() {
        // The bridge: planks are the only things of this colour, light or shaded
        main { map.visit(60, 62) }
        rest()
        val picture = runBlocking { withContext(Dispatchers.Main) { map.capture() } }!!
        File(activity.getExternalFilesDir(null), "bridge.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        var wood = 0
        for (x in 0 until picture.width step 2) for (y in 0 until picture.height step 2) {
            val c = picture.getPixel(x, y)
            if (Color.red(c) - Color.blue(c) in 70..160 && Color.red(c) - Color.green(c) in 15..75) wood++
        }
        assertTrue("wood: $wood", wood > 100)
        assertDrawn()
    }

    @Test fun aNewHikeMayOpenWhileASectionIsShown() {
        main { map.select(activity.fixture.second.sections[0]) }
        rest()
        main {
            map.setTrek(activity.fixture.first.copy(), activity.fixture.second)
            // Panels change size at that moment, before the new hike is loaded
            map.setInsets(100, 300, 50)
        }
        rest()
        assertDrawn()
    }

    /** The checks of the invented map are in the picture: it is draped, and the picture is not upside down. */
    private fun assertDrawn() {
        val picture = runBlocking { withContext(Dispatchers.Main) { map.capture() } }
        assertNotNull(picture)
        val colors = (0 until picture!!.width step 9).flatMap { x -> (0 until picture.height step 9).map { y -> picture.getPixel(x, y) } }
        val pale = colors.count { Color.red(it) > 225 && Color.green(it) > 220 && Color.blue(it) in 190..240 && abs(Color.red(it) - Color.green(it)) < 12 }
        assertTrue("map seen in ${pale * 100 / colors.size} %", pale > colors.size / 50)
    }
}
