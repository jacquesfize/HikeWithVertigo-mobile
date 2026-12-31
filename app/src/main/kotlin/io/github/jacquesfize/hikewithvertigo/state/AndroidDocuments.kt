package io.github.jacquesfize.hikewithvertigo.state

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.provider.OpenableColumns
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

private const val MAX_BYTES = 25 * 1024 * 1024
private const val EXAMPLE = "dent-de-crolles.gpx"

class AndroidDocuments(context: Context) : Documents {
    private val app = context.applicationContext
    private val resolver: ContentResolver = app.contentResolver
    private val last = LastDocument(File(app.cacheDir, "last"))

    override suspend fun read(source: TrekSource): GpxFile = withContext(Dispatchers.IO) {
        try {
            original(source)
        } catch (e: UnreadableFileException) {
            (source as? TrekSource.Document)?.let { last.read(it.uri) } ?: throw e
        }
    }

    private suspend fun original(source: TrekSource): GpxFile = withContext(Dispatchers.IO) {
        try {
            val (name, stream) = when (source) {
                TrekSource.Example -> EXAMPLE to app.assets.open("examples/$EXAMPLE")
                is TrekSource.Document -> name(source.uri) to resolver.openInputStream(source.uri.toUri())
            }
            if (stream == null) throw UnreadableFileException()
            GpxFile(name, stream.use { bytes(it) { ensureActive() } })
        } catch (e: FileTooBigException) {
            throw e
        } catch (e: java.util.concurrent.CancellationException) {
            throw e
        } catch (e: UnreadableFileException) {
            throw e
        } catch (e: Exception) {
            // Other apps serve these files, and may fail in any way
            throw UnreadableFileException(e)
        }
    }

    /** The size other apps announce is often missing or wrong: count while reading. */
    private fun bytes(stream: InputStream, check: () -> Unit): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            check()
            val n = stream.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > MAX_BYTES) throw FileTooBigException()
        }
        return out.toByteArray()
    }

    private fun name(uri: String): String {
        val parsed = uri.toUri()
        val shown = runCatching {
            resolver.query(parsed, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
        return shown ?: parsed.lastPathSegment.orEmpty()
    }

    override suspend fun keep(source: TrekSource, file: GpxFile) = withContext(Dispatchers.IO) {
        val address = (source as? TrekSource.Document)?.uri
        if (address == null) last.forget() else last.write(address, file)
        val uri = address?.toUri()
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        // Not every app offers a lasting permission, browsers do not: the copy is for them
        try {
            if (uri != null) resolver.takePersistableUriPermission(uri, read)
        } catch (_: SecurityException) {
        }
        for (old in resolver.persistedUriPermissions) {
            if (old.uri != uri) resolver.releasePersistableUriPermission(old.uri, read)
        }
    }
}

/** Private copy of the last document opened. Android may erase it to make room, so [folder] belongs in the cache. */
internal class LastDocument(private val folder: File) {
    private val bytes = File(folder, "gpx")
    /** Address, then name. Written last: without it the copy does not count. */
    private val label = File(folder, "label")

    fun write(uri: String, file: GpxFile) {
        try {
            forget()
            folder.mkdirs()
            bytes.writeBytes(file.bytes)
            label.writeText("$uri\n${file.name}")
        } catch (_: IOException) {
            // Only a help for later: the hike is open
        }
    }

    fun read(uri: String): GpxFile? = try {
        val (address, name) = label.readText().split('\n', limit = 2)
        if (address == uri) GpxFile(name, bytes.readBytes()) else null
    } catch (_: IOException) {
        null
    }

    fun forget() {
        label.delete()
        bytes.delete()
    }
}
