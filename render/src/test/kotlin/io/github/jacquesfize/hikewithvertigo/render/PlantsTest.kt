package io.github.jacquesfize.hikewithvertigo.render

import io.github.jacquesfize.hikewithvertigo.core.Plant
import io.github.jacquesfize.hikewithvertigo.core.PlantKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlantsTest {
    private fun plant(kind: PlantKind, x: Double, y: Double) = Plant(kind, x, y, 10f, 4f, 1f)

    @Test fun shapesAreOneMetreHighAndLight() {
        for ((kind, shapes) in PLANT_SHAPES) for ((shape, most) in listOf(shapes.first to 60, shapes.second to 14)) {
            assertTrue(shape.indices.limit() / 3 <= most, "$kind")
            val heights = (0 until shape.vertices.limit() step MeshData.STRIDE).map { shape.vertices.getFloat(it + 4) }
            val sides = (0 until shape.vertices.limit() step MeshData.STRIDE).map { shape.vertices.getFloat(it) }
            assertEquals(1f, heights.max(), 0.08f, "$kind")
            assertTrue(heights.min() < 0 || kind == PlantKind.CONIFER, "$kind stands in the ground")
            assertTrue(sides.max() <= 0.56 && sides.min() >= -0.56, "$kind")
        }
    }

    @Test fun standsPlantsOnTheGroundByKindAndSquare() {
        val plants = List(40) { plant(if (it % 2 == 0) PlantKind.CONIFER else PlantKind.SHRUB, it * 10.0, 5.0) }
        val field = buildPlants(plants, { x, _ -> 1000 + x / 10 }, Vec3(200.0, 0.0, 0.0))!!
        assertEquals(40, field.count)
        assertEquals(setOf(PlantKind.CONIFER, PlantKind.SHRUB), field.squares.keys)
        // Every plant once, inside the box of its square
        val seen = field.squares.values.flatten().flatMap { s ->
            (s.first until s.first + s.count).onEach {
                val (x, y, z) = List(3) { k -> field.places.getFloat(it * PlantField.STRIDE + k * 4).toDouble() }
                assertTrue(x in s.low.x..s.high.x && y in s.low.y..s.high.y && y + 10 <= s.high.y && z in s.low.z..s.high.z)
                assertEquals(1000 + (x + 200) / 10, y, 0.01)
            }
        }
        assertEquals((0 until 40).toList(), seen.sorted())
    }

    @Test fun leavesOutUnknownGroundAndRocksOnCliffs() {
        assertNull(buildPlants(listOf(plant(PlantKind.CONIFER, 0.0, 0.0)), { _, _ -> Double.NaN }, Vec3(0.0, 0.0, 0.0)))
        val both = listOf(plant(PlantKind.ROCK, 0.0, 0.0), plant(PlantKind.CONIFER, 0.0, 0.0))
        assertEquals(setOf(PlantKind.CONIFER), buildPlants(both, { x, _ -> 2 * x }, Vec3(0.0, 0.0, 0.0))!!.squares.keys)
        assertEquals(2, buildPlants(both, { x, _ -> x / 2 }, Vec3(0.0, 0.0, 0.0))!!.count)
    }

    @Test fun plantsRiseAsTheCameraComesCloser() {
        fun growth(distance: Double, width: Double = 400.0) = plantGrowth(Camera(Vec3(0.0, distance, 0.0), Vec3(0.0, 0.0, 0.0), width, 800.0))
        assertEquals(listOf(0f, 1f), listOf(growth(600.0), growth(300.0)))
        assertTrue(growth(450.0) in 0.1f..0.9f)
        assertEquals(0f, growth(300.0, width = 1700.0))
    }
}
