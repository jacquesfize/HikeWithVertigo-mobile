package io.github.jacquesfize.hikewithvertigo.state

import io.github.jacquesfize.hikewithvertigo.core.AnalysisProgress
import io.github.jacquesfize.hikewithvertigo.core.FactorKey
import io.github.jacquesfize.hikewithvertigo.core.PointMetrics
import io.github.jacquesfize.hikewithvertigo.core.Ramp
import io.github.jacquesfize.hikewithvertigo.core.ScoredTrek
import io.github.jacquesfize.hikewithvertigo.core.Side
import io.github.jacquesfize.hikewithvertigo.core.TrekAnalysis
import io.github.jacquesfize.hikewithvertigo.core.VertigoSettings

/*
 * What the screens need from the rest of the app. The first three are for now implemented by Fakes.kt only.
 */

/** Reads a GPX and analyses the trail. */
fun interface TrekLoader {
    /**
     * Throws a GpxException when the file is unusable; any other fault is shown as a network problem.
     * [onProgress] may be called from any thread. Cancelling the coroutine stops the requests.
     */
    suspend fun load(gpx: String, onProgress: (AnalysisProgress) -> Unit): TrekAnalysis
}

/** Pure and fast: runs on every slider move, never on the main thread. */
fun interface Scorer {
    fun score(trek: TrekAnalysis, settings: VertigoSettings): ScoredTrek
}

/** The score of one point, step by step, with the same formulas as [Scorer]. */
fun interface Explainer {
    fun explain(point: PointMetrics, settings: VertigoSettings): Explanation
}

/** Strongest factor first; the points add up to [score] exactly. */
data class Explanation(val factors: List<FactorDetail>, val score: Int)

data class FactorDetail(
    val factor: FactorKey,
    /** Metres for drop and ridge, degrees for slope and descent, 0 for equipment. */
    val value: Double,
    /** For drop and slope, the side that counts; null when neither does. */
    val side: Side? = null,
    /** Where the factor starts to count and where it counts in full. */
    val ramp: Ramp? = null,
    /** 0-1, what the measure alone would give before distance and steepness reduce it. */
    val full: Double,
    /** 0-1, how strongly the factor shows here. */
    val effect: Double,
    val weight: Double,
    val points: Int,
)

/** Where a trek comes from. [Document.uri] is the address given by the system file picker. */
sealed interface TrekSource {
    data class Document(val uri: String) : TrekSource
    data object Example : TrekSource
}

class GpxText(val name: String, val text: String)

class FileTooBigException : Exception()
class UnreadableFileException(cause: Throwable? = null) : Exception(cause)

interface Documents {
    /** Throws [FileTooBigException] or [UnreadableFileException]. */
    suspend fun read(source: TrekSource): GpxText
    /** Keeps the right to read this document after the app is closed, and gives up the one of any other. */
    fun keep(source: TrekSource)
}

/** Small texts kept on the device. A fault reads as null: nothing saved here is worth an error. */
interface SavedTexts {
    suspend fun read(key: String): String?
    suspend fun write(key: String, value: String)
}
