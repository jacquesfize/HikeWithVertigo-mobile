package io.github.jacquesfize.hikewithvertigo.data

import io.github.jacquesfize.hikewithvertigo.core.Bounds
import io.github.jacquesfize.hikewithvertigo.core.HeightSource
import io.github.jacquesfize.hikewithvertigo.core.IgnModel
import io.github.jacquesfize.hikewithvertigo.core.OsmElement
import io.github.jacquesfize.hikewithvertigo.core.OsmSource
import io.github.jacquesfize.hikewithvertigo.core.VertigoSettings
import io.github.jacquesfize.hikewithvertigo.core.presetSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** Raise it when opening a hike needs other blocks or tiles than before: older hikes then ask to be completed. */
private const val FORMAT = 1
/** Never fill the phone to the last byte: other apps would suffer too. */
private const val ROOM = 50L * 1024 * 1024
private val ID = Regex("[0-9a-f]{64}")

private val json = Json { ignoreUnknownKeys = true }

enum class SaveFault { NETWORK, STORAGE }

/** What the person sees of a saved hike. */
data class SavedHike(
    /** Digest of the GPX file, so the same file is never saved twice. */
    val id: String,
    val name: String,
    /** Milliseconds since 1970. */
    val savedAt: Long,
    /** Metres. */
    val length: Double,
    /** Metres exposed, with the settings in use when it was saved. */
    val exposed: Double,
    /** Blocks shared with another hike count in both. */
    val bytes: Long,
    /** What is still to download; 0 only when the hike really opens without network. */
    val missing: Int,
    /** Why the last download stopped, if it did by itself. */
    val fault: SaveFault?,
) {
    val complete get() = missing == 0
}

class NewHike(
    val gpx: ByteArray, val fileName: String, val name: String, val length: Double, val exposed: Double,
    /** Sections found with them are saved close up, besides those of the three presets. */
    val settings: VertigoSettings,
    /** Answers to download, from [HikeSaver.estimate]. */
    val planned: Int,
)

@Serializable
internal data class HikeFile(
    val format: Int = 0, val name: String = "GPX", val fileName: String = "trail.gpx", val savedAt: Long = 0,
    val length: Double = 0.0, val exposed: Double = 0.0, val settings: VertigoSettings = presetSettings(), val planned: Int = 0,
    /** A download went to its end without a gap. */
    val finished: Boolean = false,
    val fault: SaveFault? = null,
)

/**
 * Hikes kept on the device. Under [root]:
 *  - `hikes/<id>/`: trail.gpx, hike.json, one OpenStreetMap answer, and needs.txt, the list of answers it uses;
 *  - `answers/`: these map and terrain answers, each stored once for all hikes.
 *
 * An answer is listed before it is written, so everything in `answers` belongs to a hike or is left-over.
 */
class SavedHikes(private val root: File, private val space: () -> Long = { root.apply { mkdirs() }.usableSpace }) {
    private val folders = File(root, "hikes")
    private val temporary = File(root, "tmp")
    private val files = AnswerFiles(File(root, "answers"))
    /** Listing an answer and removing unused ones must not cross. */
    private val lock = Any()

    /** For [Http]. */
    val answers: AnswerStore get() = files

    private val _hikes = MutableStateFlow<List<SavedHike>>(emptyList())
    /** Newest first. Call [refresh] once at the start. */
    val hikes: StateFlow<List<SavedHike>> = _hikes.asStateFlow()

    private fun folder(id: String) = File(folders, id)
    private fun gpxFile(id: String) = File(folder(id), "trail.gpx")
    private fun needsFile(id: String) = File(folder(id), "needs.txt")
    private fun ids() = folders.list().orEmpty().filter(ID::matches)
    private fun exists(id: String) = ID.matches(id) && folder(id).isDirectory
    private fun osmName(query: String) = "osm-${sha256(query.toByteArray())}"
    private fun osmFiles(id: String) = folder(id).listFiles { f -> f.name.startsWith("osm-") }.orEmpty()

    fun idOf(gpx: ByteArray) = sha256(gpx)

    /** Whether this file is among the saved hikes, complete or not. */
    suspend fun holds(gpx: ByteArray) = withContext(Dispatchers.IO) { exists(idOf(gpx)) }

    /** Throws when it cannot be read. A line cut by a killed app is ignored: its answer is listed again on resuming. */
    private fun needs(id: String): Set<String> = needsFile(id).readLines().filterTo(LinkedHashSet(), ID::matches)

    private fun write(target: File, bytes: ByteArray, sync: Boolean) {
        if (space() < ROOM + bytes.size) throw IOException("Storage is full")
        writeWhole(target, bytes, temporary, sync)
    }

    /** Null when there is no such hike. A damaged description still gives one, so that it can be completed or deleted. */
    internal fun describe(id: String): HikeFile? {
        if (!exists(id)) return null
        return try {
            json.decodeFromString<HikeFile>(File(folder(id), "hike.json").readText())
        } catch (_: IOException) {
            HikeFile()
        } catch (_: IllegalArgumentException) {
            HikeFile()
        }
    }

    private fun write(id: String, hike: HikeFile) =
        write(File(folder(id), "hike.json"), json.encodeToString(hike).toByteArray(), sync = true)

    private fun summary(id: String): SavedHike? {
        val hike = describe(id) ?: return null
        val needs = try {
            needs(id)
        } catch (_: IOException) {
            null
        }
        val sizes = needs.orEmpty().map { files.file(it).length() }
        val absent = sizes.count { it == 0L } + if (osmFiles(id).isEmpty()) 1 else 0
        val finished = needs != null && hike.finished && hike.format == FORMAT
        return SavedHike(
            id, hike.name, hike.savedAt, hike.length, hike.exposed, sizes.sum() + folder(id).listFiles().orEmpty().sumOf { it.length() },
            missing = if (finished) absent else maxOf(1, absent, hike.planned - sizes.count { it > 0 }), hike.fault,
        )
    }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        synchronized(lock) { _hikes.value = ids().mapNotNull(::summary).sortedByDescending { it.savedAt } }
    }

    /** Notes that this hike is wanted; [HikeSaver.download] then fills it. Throws when it cannot be written. */
    suspend fun add(hike: NewHike): String = withContext(Dispatchers.IO) {
        val id = idOf(hike.gpx)
        val file = HikeFile(
            FORMAT, hike.name, hike.fileName, System.currentTimeMillis(), hike.length, hike.exposed, hike.settings, hike.planned,
        )
        synchronized(lock) {
            // A complete hike is never given up for an unfinished one
            if (summary(id)?.complete == true) return@synchronized
            if (exists(id)) return@synchronized write(id, file)
            // Built aside: a folder with its name always holds its GPX
            val draft = File(temporary, "new-$id")
            draft.deleteRecursively()
            write(File(draft, "trail.gpx"), hike.gpx, sync = true)
            write(File(draft, "hike.json"), json.encodeToString(file).toByteArray(), sync = true)
            write(File(draft, "needs.txt"), ByteArray(0), sync = false)
            folders.mkdirs()
            if (!draft.renameTo(folder(id))) throw IOException("Hike not saved")
        }
        refresh()
        id
    }

    /** The file and its name. Null when it is gone or damaged: nothing can bring it back. */
    suspend fun gpx(id: String): Pair<String, ByteArray>? = withContext(Dispatchers.IO) {
        val hike = describe(id) ?: return@withContext null
        val bytes = try {
            gpxFile(id).readBytes()
        } catch (_: IOException) {
            return@withContext null
        }
        if (idOf(bytes) == id) hike.fileName to bytes else null
    }

    /** Deletes a hike and the answers no other hike uses. Stop its download first. */
    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            if (!exists(id)) return@synchronized
            val trash = File(temporary, "old-$id")
            trash.deleteRecursively()
            temporary.mkdirs()
            // At once, so that a cut never leaves half a hike under its name
            if (folder(id).renameTo(trash)) trash.deleteRecursively() else folder(id).deleteRecursively()
            sweep()
        }
        refresh()
    }

    /** Frees what no hike uses. */
    private fun sweep() {
        val used = try {
            ids().flatMapTo(HashSet(), ::needs)
        } catch (_: IOException) {
            return // Without every list, a useful answer could be removed
        }
        for (key in files.keys()) if (key !in used) files.file(key).delete()
    }

    /** Removes what a killed app left. Only when nothing is being saved. */
    internal fun clean() = synchronized(lock) {
        temporary.deleteRecursively()
        sweep()
    }

    /**
     * Reads everything again and removes what is damaged.
     * @return false when a hike that was complete now has gaps, to be downloaded again.
     */
    suspend fun verify(id: String): Boolean = withContext(Dispatchers.IO) {
        val before = describe(id)
        if (before == null || !before.finished) return@withContext true
        val needs = try {
            needs(id)
        } catch (_: IOException) {
            emptySet()
        }
        for (key in needs) files.load(key)
        osmFiles(id).forEach(::readOsm)
        refresh()
        hikes.value.find { it.id == id }?.complete ?: true
    }

    private fun readOsm(file: File): List<OsmElement>? = try {
        json.decodeFromString<List<OsmElement>>(unpack(file.readBytes())!!.body.decodeToString())
    } catch (_: Exception) {
        null.also { file.delete() }
    }

    /** The saved answer to this very query, from any hike. */
    suspend fun osm(query: String): List<OsmElement>? = withContext(Dispatchers.IO) {
        val name = osmName(query)
        ids().map { File(folder(it), name) }.filter { it.exists() }.firstNotNullOfOrNull(::readOsm)
    }

    internal suspend fun keepOsm(id: String, query: String, elements: List<OsmElement>) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val file = File(folder(id), osmName(query))
            if (exists(id) && !file.exists()) write(file, pack(StoredAnswer(200, json.encodeToString(elements).toByteArray())), sync = false)
        }
    }

    /** Lists the answer for this hike, then stores it unless another hike did. */
    internal fun keepAnswer(id: String, key: String, answer: StoredAnswer, listed: Boolean): Boolean = synchronized(lock) {
        if (!exists(id)) return false
        if (!listed) {
            if (space() < ROOM) throw IOException("Storage is full")
            FileOutputStream(needsFile(id), true).use { it.write("$key\n".toByteArray()) }
        }
        if (!files.has(key)) write(files.file(key), pack(answer), sync = false)
        true
    }

    /** [keys]: everything the finished download went through. */
    internal suspend fun finish(id: String, keys: Set<String>) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val hike = describe(id) ?: return@synchronized
            write(needsFile(id), keys.joinToString("") { "$it\n" }.toByteArray(), sync = true)
            write(id, hike.copy(format = FORMAT, finished = true, fault = null, planned = keys.size))
        }
        refresh()
    }

    internal suspend fun interrupted(id: String, fault: SaveFault?) = withContext(Dispatchers.IO) {
        try {
            synchronized(lock) { describe(id)?.let { if (it.fault != fault) write(id, it.copy(fault = fault)) } }
        } catch (_: IOException) {
            // Full storage: the hike still shows as incomplete
        }
        refresh()
    }

    /** Same list, without a line that a killed app may have cut: the next one would be glued to it. */
    internal fun startList(id: String): Set<String> = synchronized(lock) {
        val known = try {
            needs(id)
        } catch (_: IOException) {
            emptySet()
        }
        writeWhole(needsFile(id), known.joinToString("") { "$it\n" }.toByteArray(), temporary, sync = true)
        known
    }

    internal fun key(url: String) = files.key(url)
    internal fun has(url: String) = files.has(files.key(url))
}

/** OpenStreetMap answers of the saved hikes first, then the network. */
class SavedOsm(private val hikes: SavedHikes, private val network: OsmSource) : OsmSource {
    override suspend fun query(overpassQl: String) = hikes.osm(overpassQl) ?: network.query(overpassQl)
}

/**
 * Remembers whether a block could not be loaded. The analysis carries on with gaps, and then finds fewer
 * difficult sections than there are: a damaged or unfinished hike must fail instead.
 */
class WatchedHeights(private val source: HeightSource) : HeightSource {
    @Volatile var fault: Exception? = null
        private set

    private inline fun <T> watch(load: () -> T): T = attempt(load).onFailure { fault = it as Exception }.getOrThrow()

    override suspend fun ignBlock(model: IgnModel, mercator: Bounds, width: Int, height: Int) =
        watch { source.ignBlock(model, mercator, width, height) }
    override suspend fun terrariumTile(z: Int, x: Int, y: Int) = watch { source.terrariumTile(z, x, y) }
}
