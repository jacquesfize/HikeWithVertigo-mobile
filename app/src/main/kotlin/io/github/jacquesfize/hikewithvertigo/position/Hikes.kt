package io.github.jacquesfize.hikewithvertigo.position

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import io.github.jacquesfize.hikewithvertigo.core.HikePlan
import io.github.jacquesfize.hikewithvertigo.core.HikeStatus
import io.github.jacquesfize.hikewithvertigo.core.Section
import io.github.jacquesfize.hikewithvertigo.core.TrackSample
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import kotlin.math.abs

/** [lead]: metres before a section where the alert comes. */
@Serializable
internal data class Hike(val plan: HikePlan, val lead: Double)

/** A height may be unknown, which plain JSON cannot say. */
private val json = Json { allowSpecialFloatingPointValues = true }
internal fun writeHike(hike: Hike) = json.encodeToString(hike)
/** Null when it is damaged. */
internal fun readHike(text: String): Hike? = try {
    json.decodeFromString<Hike>(text)
} catch (_: IllegalArgumentException) {
    null
}

/** The same trail, even when it was analysed again. */
internal fun sameTrail(a: List<TrackSample>, b: List<TrackSample>) =
    a === b || a.size == b.size && a.indices.all { abs(a[it].lon - b[it].lon) < 1e-5 && abs(a[it].lat - b[it].lat) < 1e-5 }

/** The hike under way, shared by [HikeService], which follows it, and the screens. One for the whole app; main thread. */
internal class Hikes(private val context: Context) {
    /** The trail, never the position: Android may kill the app on the way, and the service then starts again from this. */
    private val file = File(context.noBackupFilesDir, "hike.json")
    /** One thread, so that an old hike is never written over a new one. */
    private val scope = CoroutineScope(Dispatchers.IO.limitedParallelism(1))
    private var writing: Job? = null

    private val _current = MutableStateFlow<Hike?>(null)
    val current: StateFlow<Hike?> = _current.asStateFlow()
    val status = MutableStateFlow(HikeStatus())
    /** Location is switched off for the whole phone. */
    val switchedOff = MutableStateFlow(false)
    /** Alerts stopped without being asked to. */
    private val _interrupted = MutableStateFlow(file.exists())
    val interrupted: StateFlow<Boolean> = _interrupted.asStateFlow()

    /** Only from the visible app: Android refuses it otherwise. */
    fun start(hike: Hike) {
        set(hike)
        ContextCompat.startForegroundService(context, Intent(context, HikeService::class.java))
    }

    fun stop() {
        forget()
        context.stopService(Intent(context, HikeService::class.java))
    }

    fun setSections(sections: List<Section>) {
        val hike = current.value ?: return
        if (hike.plan.sections != sections) set(hike.copy(plan = hike.plan.copy(sections = sections)))
    }

    private fun set(hike: Hike) {
        if (_current.value == null) status.value = HikeStatus()
        _current.value = hike
        _interrupted.value = false
        val changing = writing?.isActive == true
        writing?.cancel()
        writing = scope.launch {
            // The settings change many times under a finger
            if (changing) delay(500)
            val next = File(file.path + ".new")
            try {
                next.writeText(writeHike(hike))
                next.renameTo(file)
            } catch (_: IOException) {
                // Full storage: the alerts work, but would not survive the end of the app
            }
        }
    }

    /** After the app was killed. Null when nothing was under way. */
    fun restore(): Hike? {
        val text = try {
            file.readText()
        } catch (_: IOException) {
            return null
        }
        val hike = readHike(text) ?: return null
        _current.value = hike
        _interrupted.value = false
        return hike
    }

    /** The service cannot go on. */
    fun interrupt() {
        _current.value = null
        _interrupted.value = true
    }

    fun forget() {
        _current.value = null
        _interrupted.value = false
        writing?.cancel()
        writing = scope.launch { file.delete() }
    }
}
