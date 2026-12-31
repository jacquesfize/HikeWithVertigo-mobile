package io.github.jacquesfize.hikewithvertigo.state

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.jacquesfize.hikewithvertigo.HikeApplication
import io.github.jacquesfize.hikewithvertigo.core.TrekAnalysis
import io.github.jacquesfize.hikewithvertigo.core.VertigoSettings
import io.github.jacquesfize.hikewithvertigo.data.Estimate
import io.github.jacquesfize.hikewithvertigo.data.HikeSaver
import io.github.jacquesfize.hikewithvertigo.data.NewHike
import io.github.jacquesfize.hikewithvertigo.data.SaveFault
import io.github.jacquesfize.hikewithvertigo.data.SaveResult
import io.github.jacquesfize.hikewithvertigo.data.SavedHike
import io.github.jacquesfize.hikewithvertigo.data.SavedHikes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit

private const val SCHEME = "hike:"
private const val TAG = "hike"
private const val ID = "id"
/** Tries in a row while the services fail; after that the person decides. */
private const val TRIES = 4

/** Address of a saved hike, opened like any document. Never accepted from another app. */
fun savedSource(id: String) = TrekSource.Document(SCHEME + id)

/** Reads the saved hikes, and leaves everything else to [others]. */
class SavedDocuments(private val others: Documents, private val gpx: suspend (id: String) -> GpxFile?) : Documents {
    private fun id(source: TrekSource) = (source as? TrekSource.Document)?.uri?.takeIf { it.startsWith(SCHEME) }?.removePrefix(SCHEME)

    override suspend fun read(source: TrekSource): GpxFile {
        val id = id(source) ?: return others.read(source)
        return gpx(id) ?: throw UnreadableFileException()
    }

    // The app owns its saved hikes: like the example, they only end the right to read the last document
    override suspend fun keep(source: TrekSource, file: GpxFile) = others.keep(if (id(source) == null) source else TrekSource.Example, file)
}

enum class Download { NONE, WAITING, RUNNING }

sealed interface HikeStatus {
    /** Everything was downloaded and is still there. */
    data object Complete : HikeStatus
    data class Downloading(val ratio: Double) : HikeStatus
    /** For the network, or before another try. */
    data object Waiting : HikeStatus
    data class Incomplete(val missing: Int, val fault: SaveFault?) : HikeStatus
}

/** Only the files decide that a hike is complete, never the end of a download. */
fun statusOf(hike: SavedHike, download: Download, ratio: Double?): HikeStatus = when {
    hike.complete -> HikeStatus.Complete
    download == Download.RUNNING -> HikeStatus.Downloading(ratio ?: 0.0)
    download == Download.WAITING -> HikeStatus.Waiting
    else -> HikeStatus.Incomplete(hike.missing, hike.fault)
}

class HikeRow(val hike: SavedHike, val status: HikeStatus)

/** The saved hikes and their downloads, for the screens. One for the whole app. */
class OfflineHikes(context: Context, private val hikes: SavedHikes, private val saver: HikeSaver) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val work by lazy { WorkManager.getInstance(app) }
    private val progress = MutableStateFlow<Map<String, Double>>(emptyMap())

    private val _full = MutableStateFlow(false)
    /** The last hike could not be written at all. */
    val full: StateFlow<Boolean> = _full.asStateFlow()

    val rows: Flow<List<HikeRow>> by lazy {
        combine(hikes.hikes, work.getWorkInfosByTagFlow(TAG), progress) { list, works, ratios ->
            list.map { hike ->
                val states = works.filter { hike.id in it.tags }.map { it.state }
                val download = when {
                    WorkInfo.State.RUNNING in states -> Download.RUNNING
                    states.any { !it.isFinished } -> Download.WAITING
                    else -> Download.NONE
                }
                HikeRow(hike, statusOf(hike, download, ratios[hike.id]))
            }
        }
    }

    init {
        scope.launch { hikes.refresh() }
    }

    fun documents(others: Documents): Documents = SavedDocuments(others) { id ->
        hikes.gpx(id)?.let { (name, bytes) -> GpxFile(name, bytes) }?.also {
            // The person asked for this hike once: what got damaged is downloaded again without asking
            scope.launch { if (!hikes.verify(id)) start(id) }
        }
    }

    suspend fun idOf(trek: OpenTrek) = withContext(Dispatchers.Default) { hikes.idOf(trek.gpx) }
    suspend fun estimate(trek: TrekAnalysis, settings: VertigoSettings): Estimate = saver.estimate(trek, settings)

    /** Goes on after the page is closed. */
    fun save(trek: OpenTrek, exposed: Double, settings: VertigoSettings, planned: Int) {
        _full.value = false
        scope.launch {
            try {
                start(hikes.add(NewHike(trek.gpx, trek.fileName, trek.name, trek.analysis.stats.length, exposed, settings, planned)))
            } catch (_: IOException) {
                _full.value = true
            }
        }
    }

    /**
     * Ordinary background work: it goes on for some minutes once the app has left the screen, starts again by
     * itself after a cut, and what is already saved is not downloaded twice. So no foreground service, and no
     * notification to ask for.
     */
    fun start(id: String) {
        val request = OneTimeWorkRequestBuilder<SaveWorker>()
            .setInputData(workDataOf(ID to id)).addTag(TAG).addTag(id)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        work.enqueueUniqueWork(TAG + id, ExistingWorkPolicy.KEEP, request)
    }

    /** What is already there stays, to resume later. */
    fun cancel(id: String) {
        work.cancelUniqueWork(TAG + id)
    }

    fun delete(id: String) {
        cancel(id)
        scope.launch { hikes.delete(id) }
    }

    internal suspend fun download(id: String): SaveResult = try {
        saver.download(id) { ratio -> progress.update { it + (id to ratio) } }
    } finally {
        progress.update { it - id }
    }

    /** False while the device has no network at all. */
    val online: Flow<Boolean> = callbackFlow {
        val manager = app.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { trySend(true) }
            override fun onLost(network: Network) { trySend(false) }
        }
        trySend(!app.isOffline())
        manager.registerDefaultNetworkCallback(callback)
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }

    class SaveWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
        override suspend fun doWork(): Result {
            val id = inputData.getString(ID) ?: return Result.failure()
            return when ((applicationContext as HikeApplication).services.offline.download(id)) {
                SaveResult.DONE -> Result.success()
                SaveResult.INCOMPLETE -> if (runAttemptCount + 1 < TRIES) Result.retry() else Result.failure()
                SaveResult.STORAGE, SaveResult.GONE -> Result.failure()
            }
        }
    }
}

/** Trying again would then only delay the message. */
fun Context.isOffline() = getSystemService(ConnectivityManager::class.java).activeNetwork == null
