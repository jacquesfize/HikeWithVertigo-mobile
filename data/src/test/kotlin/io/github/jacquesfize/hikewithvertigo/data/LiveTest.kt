package io.github.jacquesfize.hikewithvertigo.data

import io.github.jacquesfize.hikewithvertigo.core.Bounds
import io.github.jacquesfize.hikewithvertigo.core.IgnModel
import io.github.jacquesfize.hikewithvertigo.core.LonLat
import io.github.jacquesfize.hikewithvertigo.core.MapLayer
import io.github.jacquesfize.hikewithvertigo.core.PlantKind
import io.github.jacquesfize.hikewithvertigo.core.loadPlants
import io.github.jacquesfize.hikewithvertigo.core.mercatorX
import io.github.jacquesfize.hikewithvertigo.core.mercatorY
import io.github.jacquesfize.hikewithvertigo.core.presetSettings
import io.github.jacquesfize.hikewithvertigo.core.runAnalysis
import io.github.jacquesfize.hikewithvertigo.core.scoreTrek
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** One real request or so per service, only with -Dlive=true. Run it seldom: these services are free and shared. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LiveTest {
    private val http = Http("0.1")
    /** Dent de Crolles, the public example of the app. */
    private val place = LonLat(5.85, 45.308)

    @Before fun onlyWhenAsked() = assumeTrue(System.getProperty("live") != null)

    /** One lattice block of 64 cells of 16 m, and the mean of its heights. */
    private fun ign(model: IgnModel): Double = runBlocking {
        val size = 64 * 16.0
        val x = floor(mercatorX(place.lon) / size) * size
        val y = floor(mercatorY(place.lat) / size) * size
        val heights = NetworkHeights(http).ignBlock(model, Bounds(x, y, x + size, y + size), 64, 64)
        val known = heights.filter { !it.isNaN() }
        println("LIVE $model: ${known.size} of ${heights.size} known, ${known.min()} to ${known.max()} m, mean ${known.average()}")
        assertTrue(known.size > 4000 && known.all { it in 500f..2100f })
        known.average()
    }

    @Test fun ignModelsAgree() = assertTrue(abs(ign(IgnModel.LIDAR) - ign(IgnModel.RGE)) < 30)

    @Test fun terrarium() = runBlocking {
        val world = 2 * PI * 6378137
        val size = world / (1 shl 14)
        val x = ((mercatorX(place.lon) + world / 2) / size).toInt()
        val y = ((world / 2 - mercatorY(place.lat)) / size).toInt()
        val heights = assertNotNull(NetworkHeights(http).terrariumTile(14, x, y))
        println("LIVE terrarium 14/$x/$y: ${heights.min()} to ${heights.max()} m")
        assertTrue(heights.all { it in 500f..2100f })
    }

    @Test fun maps() = runBlocking {
        // Small enough for one tile, or a few when it falls on a border
        val area = Bounds(-5.0, -5.0, 5.0, 5.0)
        for (layer in listOf(MapLayer.IGN, MapLayer.OSM)) {
            val image = MapTiles(http).load(layer, area, place, whole = true)
            println("LIVE $layer: ${image.width} x ${image.height}, middle ${Integer.toHexString(image.getPixel(image.width / 2, image.height / 2))}")
        }
    }

    /** Fails too when IGN changes the colours of its map. */
    @Test fun plants() = runBlocking {
        val forest = Bounds(300.0, -700.0, 500.0, -500.0)
        val plants = loadPlants(NetworkHeights(http), CoverTiles(http), forest, place, emptyList())
        println("LIVE plants: ${plants.groupBy { it.kind }.mapValues { (_, l) -> "${l.size} of ${l.minOf { it.height }} to ${l.maxOf { it.height }} m" }}")
        assertTrue(plants.count { it.kind == PlantKind.CONIFER || it.kind == PlantKind.BROADLEAF } > 100)
    }

    @Test fun overpass() = runBlocking {
        val query = "[out:json][timeout:15];(way(45.30,5.84,45.32,5.86)[highway~\"^(path|footway)$\"];);out tags geom;"
        val elements = assertNotNull(OverpassClient(http).query(query))
        println("LIVE overpass: ${elements.size} ways, first ${elements.firstOrNull()?.tags}")
        assertTrue(elements.isNotEmpty() && elements.all { it.geometry.size > 1 })
    }

    /** From the file to the score. The web app finds 601 m, 19 %; the services may update their data. */
    @Test fun wholeTrail() = runBlocking {
        val gpx = File(System.getProperty("exampleGpx")!!).inputStream().use(GpxReader::parse)
        val trek = runAnalysis(gpx, NetworkHeights(http), OverpassClient(http))
        val exposed = scoreTrek(trek, presetSettings()).sections.sumOf { it.length }
        println("LIVE trail: $exposed m exposed of ${trek.stats.length} m, terrain ${trek.terrain}, OpenStreetMap ${trek.osmAvailable}")
        assertTrue(abs(exposed - 601) < 30)
    }
}
