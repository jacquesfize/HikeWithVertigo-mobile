package io.github.jacquesfize.hikewithvertigo.render

import android.graphics.Bitmap
import io.github.jacquesfize.hikewithvertigo.core.Bounds
import io.github.jacquesfize.hikewithvertigo.core.HeightGrid
import io.github.jacquesfize.hikewithvertigo.core.Here
import io.github.jacquesfize.hikewithvertigo.core.LonLat
import io.github.jacquesfize.hikewithvertigo.core.MapLayer
import io.github.jacquesfize.hikewithvertigo.core.ScoredTrek
import io.github.jacquesfize.hikewithvertigo.core.Section
import io.github.jacquesfize.hikewithvertigo.core.Spot
import io.github.jacquesfize.hikewithvertigo.core.TrekAnalysis

/** Ground and maps for the 3D views, implemented over :data. Safe to call from any thread; cancellable. */
interface SceneSource {
    /** Heights resampled to exactly these bounds. */
    suspend fun terrain(bounds: Bounds, origin: LonLat, cellSize: Double): HeightGrid
    /** Map picture whose edges match the bounds exactly (top = north). With [whole], fails rather than leave gaps. */
    suspend fun map(layer: MapLayer, bounds: Bounds, origin: LonLat, whole: Boolean = false): Bitmap
}

enum class SceneError { TERRAIN, TILES, GRAPHICS }

/** Always called on the main thread. */
interface OverviewListener {
    fun onSelect(sectionId: String) {}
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
    /** Highlights the section and moves the camera to it; null shows the whole trail. */
    fun select(section: Section?)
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
    fun setInsets(top: Int, bottom: Int, right: Int = 0)
    /** What the panels leave free, without them and without the position of the person. Null while there is nothing to show, or while another map is loading. */
    suspend fun capture(): Bitmap?
}
