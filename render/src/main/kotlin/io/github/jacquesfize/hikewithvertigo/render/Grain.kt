package io.github.jacquesfize.hikewithvertigo.render

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.floor
import kotlin.math.roundToInt

/** Metres covered by the picture of the grain, before it starts again. */
internal const val GRAIN_SIZE = 4
/** What repeats it all: the strength varies over 11 times that size. */
internal const val GRAIN_PERIOD = GRAIN_SIZE * 11.0
internal const val GRAIN_PIXELS = 256

/** Grey noise, 128 on average, whose opposite borders match. Always the same. */
internal fun grainPicture(): ByteBuffer {
    fun chance(x: Int, y: Int, salt: Int): Double {
        var h = x * 374761393 + y * 668265263 + salt * 1442695041
        h = (h xor (h ushr 13)) * 1274126177
        return ((h xor (h ushr 16)) and 0xFFFFFF) / 16777216.0
    }
    fun soft(t: Double) = t * t * (3 - 2 * t)
    val sums = DoubleArray(GRAIN_PIXELS * GRAIN_PIXELS)
    // Lumps of 50 cm down to grains of 3 cm
    for ((cells, share) in listOf(8 to 0.2, 16 to 0.25, 32 to 0.25, 64 to 0.2, 128 to 0.1)) for (i in sums.indices) {
        val x = (i % GRAIN_PIXELS).toDouble() * cells / GRAIN_PIXELS
        val y = (i / GRAIN_PIXELS).toDouble() * cells / GRAIN_PIXELS
        val (c, r) = floor(x).toInt() to floor(y).toInt()
        val (u, v) = soft(x - c) to soft(y - r)
        fun at(dx: Int, dy: Int) = chance((c + dx) % cells, (r + dy) % cells, cells)
        val top = at(0, 0) + (at(1, 0) - at(0, 0)) * u
        val bottom = at(0, 1) + (at(1, 1) - at(0, 1)) * u
        sums[i] += share * (top + (bottom - top) * v)
    }
    val mean = sums.average()
    val pixels = ByteBuffer.allocateDirect(sums.size).order(ByteOrder.nativeOrder())
    // Added layers of noise stay near their average: spread them over the whole range
    for (v in sums) pixels.put((128 + (v - mean) * 2.2 * 255).coerceIn(0.0, 255.0).roundToInt().toByte())
    return pixels.flip() as ByteBuffer
}
