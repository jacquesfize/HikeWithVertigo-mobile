package io.github.jacquesfize.hikewithvertigo.render

import android.content.Intent
import android.graphics.Bitmap
import android.opengl.GLSurfaceView
import android.os.SystemClock
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jacquesfize.hikewithvertigo.core.Equipment
import io.github.jacquesfize.hikewithvertigo.core.MapLayer
import io.github.jacquesfize.hikewithvertigo.core.ScoredTrek
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** On a real graphics context, over the overview as in the app. */
@RunWith(AndroidJUnit4::class)
class WalkViewTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var activity: DemoActivity
    private val walk get() = activity.walk!!
    private val section get() = activity.fixture.second.sections[0]

    @Before fun open() {
        val intent = Intent(instrumentation.targetContext, DemoActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        activity = instrumentation.startActivitySync(intent) as DemoActivity
        until("overview") { activity.events.contains("loading false") }
        main { activity.openWalk() }
        ready()
    }
    @After fun close() = main { activity.finish() }

    private fun <T> main(work: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(work) }
        return result!!.getOrThrow()
    }
    private fun until(what: String, seconds: Int = 20, test: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + seconds * 1000
        while (!main(test)) {
            assertTrue("Waited too long: $what ${activity.events}", SystemClock.uptimeMillis() < end)
            Thread.sleep(50)
        }
    }
    private fun ready() = until("walk loaded") { walk.camera != null && walk.tellsPictures }

    private fun touch(action: Int, x: Float, y: Float) = main {
        val now = SystemClock.uptimeMillis()
        MotionEvent.obtain(now, now, action, x, y, 0).let { walk.dispatchTouchEvent(it); it.recycle() }
    }
    private fun picture(name: String): Bitmap {
        // A drawing already on its way would be captured, with the view of a moment ago
        Thread.sleep(300)
        val picture = runBlocking { withContext(Dispatchers.Main) { walk.capture() } }
        assertNotNull(picture)
        // Kept to be looked at
        File(activity.filesDir, "walk-$name.png").outputStream().use { picture!!.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return picture!!
    }
    private fun Bitmap.count(color: Int, by: Int = 24): Int {
        fun near(a: Int, b: Int) = (0..16 step 8).all { abs((a shr it and 255) - (b shr it and 255)) <= by }
        return (0 until width step 4).sumOf { x -> (0 until height step 4).count { y -> near(getPixel(x, y), color) } }
    }

    @Test fun standsAtTheStartOfTheSectionThenRests() {
        assertEquals(section.startDist, main { walk.dist }, 0.0)
        val picture = picture("start")
        assertTrue("arrows", picture.count(0x6AB04C, 8) > 200)
        assertTrue("band", picture.count(0x7A2E9E, 45) > 200)
        Thread.sleep(1000)
        val before = main { walk.drawn }
        Thread.sleep(2000)
        assertEquals("nothing is drawn at rest", before, main { walk.drawn })
        assertTrue(main { activity.events.none { "error" in it } })
    }

    @Test fun walksAmongPlants() {
        picture("bare")
        main { walk.setPlants(true) }
        var close = 0
        until("plants") { walk.planted3d.also { close = it } > 0 }
        // Distant trees come later, and only where there is memory for them
        if (Runtime.getRuntime().maxMemory() >= 128L * 1024 * 1024) {
            until("distant trees") { walk.planted3d > close }
        }
        picture("plants")
        val before = main { walk.planted3d }
        Thread.sleep(1000)
        val drawn = main { walk.drawn }
        Thread.sleep(1500)
        assertEquals("nothing is drawn at rest", drawn, main { walk.drawn })
        assertEquals(before, main { walk.planted3d })
        val held = main { walk.holds }
        main { walk.setPlants(false) }
        Thread.sleep(500)
        assertEquals(0, main { walk.planted3d })
        assertTrue("freed", main { walk.holds } < held)
        activity.source.failPlants = true
        main { walk.setPlants(true) }
        Thread.sleep(1000)
        assertTrue(main { activity.events.none { "error" in it } })
    }

    @Test fun laysASharpMapAroundTheWalker() {
        // The block of this section is short: its photo is as fine as it gets
        main { walk.setLayer(MapLayer.IGN) }
        until("sharp map") { walk.sharpAt != null }
        val first = main { walk.sharpAt }
        val maps = activity.source.maps
        main { walk.seek(section.startDist + 20) }
        Thread.sleep(1000)
        assertEquals("a few steps load nothing", maps, activity.source.maps)
        picture("sharp")
        main { walk.seek(section.endDist) }
        until("the map follows") { walk.sharpAt != first }
        // Without it the walk goes on, and nothing is said
        main { activity.source.failMap = true; walk.seek(section.startDist) }
        Thread.sleep(1000)
        assertTrue(main { activity.events.none { "error" in it } })
    }

    @Test fun showsLadderBridgeAndCable() {
        assertEquals(
            setOf(Equipment.LADDER, Equipment.BRIDGE, Equipment.CABLE, Equipment.VIA_FERRATA, Equipment.ASSISTED), main { walk.signs.map { it.kind }.toSet() },
        )
        main { walk.seek(1300.0) }
        val planks = picture("bridge").count(0xD9A860, 40)
        assertTrue("planks $planks", planks > 100)
        // On the bridge the eyes go straight from bank to bank, over a gully 20 m deep
        val eyes = listOf(1290.0, 1320.0, 1350.0).map { main { walk.seek(it); walk.camera!!.position.y } }
        assertEquals((eyes[0] + eyes[2]) / 2, eyes[1], 2.0)
        for ((name, dist) in listOf("ladder" to 1222.0, "cable" to 1375.0, "ferrata" to 1445.0)) {
            main { walk.seek(dist) }
            picture(name)
        }
    }

    @Test fun namesTheTouchedSign() {
        val (x, y) = main {
            val view = walk.camera!!
            val p = view.project(walk.signs.first { it.kind == Equipment.LADDER }.position)
            val density = walk.resources.displayMetrics.density
            (p.x * density).toFloat() to ((p.y - 12) * density).toFloat()
        }
        touch(MotionEvent.ACTION_DOWN, x, y)
        touch(MotionEvent.ACTION_UP, x, y)
        until("name") { activity.tip?.kind == Equipment.LADDER }
        assertEquals(x, main { activity.tip!!.x }, 3f)
        assertEquals(y, main { activity.tip!!.y }, 3f)
        touch(MotionEvent.ACTION_DOWN, 20f, 200f)
        touch(MotionEvent.ACTION_UP, 20f, 200f)
        until("no name") { activity.tip == null }
    }

    @Test fun walksWhileAnArrowIsHeldAndLooksAround() {
        val (x, y) = main {
            val density = walk.resources.displayMetrics.density
            walk.arrows()!!.place(1).let { (it.x * density).toFloat() to (it.y * density).toFloat() }
        }
        touch(MotionEvent.ACTION_DOWN, x, y)
        Thread.sleep(2500)
        touch(MotionEvent.ACTION_UP, x, y)
        Thread.sleep(2500)
        val there = main { walk.dist }
        assertTrue("walked to $there", there > section.startDist + 5)
        Thread.sleep(500)
        assertEquals(there, main { walk.dist }, 0.0)

        fun gaze() = main { walk.camera!!.let { it.target - it.position } }
        val before = gaze()
        val left = 60f
        touch(MotionEvent.ACTION_DOWN, left + 400, 300f)
        for (i in 1..10) touch(MotionEvent.ACTION_MOVE, left + 400 - i * 40, 300f)
        touch(MotionEvent.ACTION_UP, left, 300f)
        // Pulling the view to the left turns the eyes to the right, here towards the south
        assertTrue(gaze().z > before.z + 0.1)
        assertEquals(there, main { walk.dist }, 0.0)
    }

    @Test fun goesOnPastItsTerrainAndComesBack() {
        val loads = activity.source.terrains
        // Close to the end of the first block, which reaches 150 m past the section
        main { walk.seek(section.endDist + 30) }
        until("the seek is there") { walk.camera != null }
        main { walk.move(1) }
        until("the next block", 60) { activity.source.terrains > loads }
        until("far past the first block", 90) { walk.dist > section.endDist + 180 }
        main { walk.move(0) }
        assertTrue("silent", main { activity.events.count { it == "walk loading true" } } == 1)
        picture("next-block")
        main { walk.seek(section.startDist) }
        until("back at the start") { walk.camera != null && walk.dist == section.startDist && walk.tellsPictures }
        assertTrue(main { activity.events.none { "error" in it } })
    }

    @Test fun walksAloneToTheEndOfTheSection() {
        main { walk.seek(section.endDist - 15); walk.play() }
        until("end of the section") { walk.dist == section.endDist }
    }

    @Test fun onlyColoursAgainWhenSettingsChange() {
        val loads = activity.source.terrains
        val before = picture("levels").count(0x7A2E9E, 20)
        val calm = ScoredTrek(FloatArray(301), IntArray(301), listOf(section))
        main { walk.show(activity.equipped, calm, section) }
        Thread.sleep(500)
        assertEquals(loads, activity.source.terrains)
        assertTrue(picture("calm").count(0x7A2E9E, 20) < before / 10)
    }

    @Test fun anotherHikeMayOpenWhileWalking() {
        main {
            walk.move(1)
            walk.show(activity.equipped.copy(), activity.fixture.second, activity.fixture.second.sections[1])
            // Before its terrain is there
            walk.setInsets(200)
            walk.play()
            walk.move(1)
            walk.seek(100.0)
            assertNull(walk.camera)
        }
        touch(MotionEvent.ACTION_DOWN, 300f, 900f)
        touch(MotionEvent.ACTION_UP, 300f, 900f)
        ready()
        assertEquals(activity.fixture.second.sections[1].startDist, main { walk.dist }, 0.0)
    }

    @Test fun saysWhenTheTerrainFailsAndTriesAgain() {
        main {
            activity.closeWalk()
            activity.source.failTerrain = true
            activity.openWalk()
        }
        until("error") { "walk error TERRAIN" in activity.events }
        Thread.sleep(500)
        main { assertNull(walk.camera); activity.source.failTerrain = false; walk.retry() }
        ready()
    }

    /** As offline: only the terrain around the section is saved. */
    @Test fun stopsWhereTheSavedTerrainEnds() {
        main {
            activity.source.failTerrain = true
            walk.seek(section.endDist + 30)
            walk.move(1)
        }
        until("the end of the terrain", 60) { "walk error TERRAIN" in activity.events }
        val there = main { walk.dist }
        Thread.sleep(1000)
        assertEquals(there, main { walk.dist }, 0.0)
        assertNotNull(main { walk.camera })
        assertTrue(there > section.endDist + 30)
        // The way back is still open, and so is the way on once the network is there
        main { walk.move(-1) }
        until("walks back") { walk.dist < there - 5 }
        main { walk.move(0); activity.source.failTerrain = false; walk.retry(); walk.move(1) }
        until("walks on", 60) { walk.dist > there + 5 }
    }

    @Test fun staysUsableWithoutMap() {
        main { activity.source.failMap = true; walk.setLayer(MapLayer.IGN) }
        until("error") { "walk error TILES" in activity.events }
        picture("no-map")
        main { activity.source.failMap = false; walk.retry() }
        ready()
    }

    @Test fun survivesTheLossOfTheGraphicsContext() {
        val maps = activity.source.maps
        val stage = walk.getChildAt(0) as GLSurfaceView
        main { stage.preserveEGLContextOnPause = false; stage.onPause() }
        Thread.sleep(300)
        main { stage.onResume(); walk.setInsets(1) }
        until("pictures again") { activity.source.maps >= maps + 2 }
        ready()
        assertTrue("band", picture("again").count(0x7A2E9E, 45) > 200)
    }

    @Test fun leavesTheOverviewAsItWas() {
        val before = main { activity.map.camera }
        repeat(4) {
            main { activity.closeWalk() }
            Thread.sleep(300)
            main { activity.openWalk() }
        }
        ready()
        val closed = walk
        assertTrue(main { closed.holds } > 0)
        main { activity.closeWalk() }
        Thread.sleep(500)
        // Compose may keep a closed view for a while: it must be light
        assertEquals(0, main { closed.holds })
        assertEquals(before, main { activity.map.camera })
        val drawn = main { activity.map.drawn }
        main { activity.map.hover(20) }
        until("the overview draws") { activity.map.drawn > drawn }
        assertNotNull(runBlocking { withContext(Dispatchers.Main) { activity.map.capture() } })
        assertTrue(main { activity.events.none { "error" in it } })
    }
}
