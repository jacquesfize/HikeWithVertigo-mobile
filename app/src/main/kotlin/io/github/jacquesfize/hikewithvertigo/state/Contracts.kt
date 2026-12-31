package io.github.jacquesfize.hikewithvertigo.state

import io.github.jacquesfize.hikewithvertigo.core.AnalysisProgress
import io.github.jacquesfize.hikewithvertigo.core.PointExplanation
import io.github.jacquesfize.hikewithvertigo.core.PointMetrics
import io.github.jacquesfize.hikewithvertigo.core.ScoredTrek
import io.github.jacquesfize.hikewithvertigo.core.TrekAnalysis
import io.github.jacquesfize.hikewithvertigo.core.VertigoSettings

/*
 * What the screens need from the rest of the app. Services.kt chooses who does it.
 */

/** Reads a GPX and analyses the trail. */
fun interface TrekLoader {
    /**
     * Throws a GpxException when the file is unusable; any other fault is shown as a network problem.
     * [onProgress] may be called from any thread. Cancelling the coroutine stops the requests.
     */
    suspend fun load(gpx: ByteArray, onProgress: (AnalysisProgress) -> Unit): TrekAnalysis
}

/** Pure and fast: runs on every slider move, never on the main thread. */
fun interface Scorer {
    fun score(trek: TrekAnalysis, settings: VertigoSettings): ScoredTrek
}

/** The score of one point, step by step, with the same formulas as [Scorer]. */
fun interface Explainer {
    fun explain(point: PointMetrics, settings: VertigoSettings): PointExplanation
}

/** Where a trek comes from. [Document.uri] is the address given by the system file picker. */
sealed interface TrekSource {
    data class Document(val uri: String) : TrekSource
    data object Example : TrekSource
}

/** [bytes] as they came: the file itself says how its text is encoded. */
class GpxFile(val name: String, val bytes: ByteArray)

class FileTooBigException : Exception()
class UnreadableFileException(cause: Throwable? = null) : Exception(cause)

interface Documents {
    /** Throws [FileTooBigException] or [UnreadableFileException]. */
    suspend fun read(source: TrekSource): GpxFile
    /** Makes sure this document can be read after the app is closed, and forgets any other. [file] is what was read. */
    suspend fun keep(source: TrekSource, file: GpxFile)
}

/** Small texts kept on the device. A fault reads as null: nothing saved here is worth an error. */
interface SavedTexts {
    suspend fun read(key: String): String?
    suspend fun write(key: String, value: String)
}
