package io.github.jacquesfize.hikewithvertigo.render

import android.graphics.Bitmap
import io.github.jacquesfize.hikewithvertigo.core.Bounds
import io.github.jacquesfize.hikewithvertigo.core.Equipment
import io.github.jacquesfize.hikewithvertigo.core.HeightGrid
import io.github.jacquesfize.hikewithvertigo.core.Here
import io.github.jacquesfize.hikewithvertigo.core.LonLat
import io.github.jacquesfize.hikewithvertigo.core.MapLayer
import io.github.jacquesfize.hikewithvertigo.core.Plant
import io.github.jacquesfize.hikewithvertigo.core.ScoredTrek
import io.github.jacquesfize.hikewithvertigo.core.Section
import io.github.jacquesfize.hikewithvertigo.core.Spot
import io.github.jacquesfize.hikewithvertigo.core.TrackSample
import io.github.jacquesfize.hikewithvertigo.core.TrekAnalysis

/** Ground and maps for the 3D views, implemented over :data. Safe to call from any thread; cancellable. */
interface SceneSource {
    /** Heights resampled to exactly these bounds. */
    suspend fun terrain(bounds: Bounds, origin: LonLat, cellSize: Double): HeightGrid
    /** Map picture whose edges match the bounds exactly (top = north). With [whole], fails rather than leave gaps. [close]: seen from a few metres. */
    suspend fun map(layer: MapLayer, bounds: Bounds, origin: LonLat, whole: Boolean = false, close: Boolean = false): Bitmap
    /** Trees, bushes and rocks inside these bounds, away from the trail, and trees alone in [woods], a wider area. Empty where nothing is known. */
    suspend fun plants(bounds: Bounds, origin: LonLat, trail: List<TrackSample>, woods: Bounds? = null): List<Plant>
}

enum class SceneError { TERRAIN, TILES, GRAPHICS }

/** Always called on the main thread. */
interface OverviewListener {
    fun onSelect(sectionId: String) {}
    /** The map was tapped away from every section. */
    fun onTapBeside() {}
    /** Which way north points on screen, degrees clockwise from the top. */
    fun onNorth(degrees: Float) {}
    /** After each move: one spot per section, and x, y pairs of points along the trail, pixels. */
    fun onSpots(spots: List<Spot>, trail: FloatArray) {}
    fun onLoading(loading: Boolean) {}
    fun onError(error: SceneError) {}
    /** The person moved the map, or a place was asked for: it no longer follows their position. */
    fun onFollowEnd() {}
}

/** The whole trail on its terrain. OverviewView implements it. Call it on the main thread. */
interface Overview {
    var listener: OverviewListener?
    fun setTrek(trek: TrekAnalysis?, scored: ScoredTrek?)
    /** New scores for the same trek: only recolours the trail. */
    fun setLevels(scored: ScoredTrek)
    fun setLayer(layer: MapLayer)
    /** Draws lines of equal altitude on the terrain. */
    fun setContours(shown: Boolean)
    /** Shows trees, bushes and rocks up close, seen from the side. They never hide the trail. Off at first. */
    fun setPlants(shown: Boolean)
    /** Looks straight down with north up, also for the places asked for later; false looks from the side again. */
    fun setFlat(flat: Boolean)
    /** Comes closer (2 = twice) or goes away (0.5). Keeps following the person, unlike their fingers. */
    fun zoom(k: Double)
    /** Turns the map until north is up. */
    fun faceNorth()
    /** Highlights the section and moves the camera to it; null shows the whole trail. */
    fun select(section: Section?)
    /** Removes the highlight and leaves the camera where it is. */
    fun unselect()
    /** Moves the camera to a stretch of the trail, given by its samples. */
    fun visit(from: Int, to: Int)
    /** Marks a point of the trail while the profile is touched. */
    fun hover(sample: Int?)
    /**
     * Where the person is, with the circle they are likely in. [follow] keeps it in view, and then
     * loads nothing: requests would reveal the walk. Forgotten with each new trek.
     */
    fun setHere(here: Here?, follow: Boolean)
    /** What panels cover on each side, pixels: the view is centred in between. */
    fun setInsets(top: Int, bottom: Int, right: Int = 0, left: Int = 0)
    /** What the panels leave free, without them and without the position of the person. Null while there is nothing to show, or while another map is loading. */
    suspend fun capture(): Bitmap?
}

/** A piece of equipment that was touched, and the middle of its icon in the view, pixels. */
class EquipmentTip(val kind: Equipment, val x: Float, val y: Float)

/** Always called on the main thread. */
interface WalkListener {
    /** [dist]: metres along the trail. [atEnd]: the trail goes no further. The first call says that the view is ready. */
    fun onWalk(dist: Double, playing: Boolean, atEnd: Boolean) {}
    /** Follows the icon while the view moves; null once it is gone. */
    fun onEquipment(tip: EquipmentTip?) {}
    fun onLoading(loading: Boolean) {}
    fun onError(error: SceneError) {}
}

/** A section seen while walking on it, and the trail around it. WalkView implements it. Call it on the main thread. */
interface Walk {
    var listener: WalkListener?
    /** Shows trees, bushes and rocks. Off at first. */
    fun setPlants(shown: Boolean)
    /** Loads the terrain and stands at [from], metres along the trail. For the section already shown, only colours the trail again. */
    fun show(trek: TrekAnalysis, scored: ScoredTrek, section: Section, from: Double = section.startDist)
    fun setLayer(layer: MapLayer)
    /** Walks to the end of the section, or of the next one. From the end, starts again. */
    fun play()
    fun pause()
    /** Walks by hand: 1 forward, -1 backward, 0 stops. A short press still makes a few steps. */
    fun move(direction: Int)
    /** Goes to a place of the section, metres along the trail. */
    fun seek(dist: Double)
    /** Loads again what failed. */
    fun retry()
    /** What panels cover at the bottom, pixels. */
    fun setInsets(bottom: Int)
}
