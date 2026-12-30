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
import java.io.InputStream

private const val MAX_BYTES = 25 * 1024 * 1024
private const val EXAMPLE = "dent-de-crolles.gpx"

class AndroidDocuments(context: Context) : Documents {
    private val app = context.applicationContext
    private val resolver: ContentResolver = app.contentResolver

    override suspend fun read(source: TrekSource): GpxText = withContext(Dispatchers.IO) {
        try {
            val (name, stream) = when (source) {
                TrekSource.Example -> EXAMPLE to app.assets.open("examples/$EXAMPLE")
                is TrekSource.Document -> name(source.uri) to resolver.openInputStream(source.uri.toUri())
            }
            if (stream == null) throw UnreadableFileException()
            GpxText(name, stream.use { text(it) { ensureActive() } })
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
    private fun text(stream: InputStream, check: () -> Unit): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            check()
            val n = stream.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > MAX_BYTES) throw FileTooBigException()
        }
        return out.toString("UTF-8").removePrefix("\uFEFF")
    }

    private fun name(uri: String): String {
        val parsed = uri.toUri()
        val shown = runCatching {
            resolver.query(parsed, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
        return shown ?: parsed.lastPathSegment.orEmpty()
    }

    override fun keep(source: TrekSource) {
        val uri = (source as? TrekSource.Document)?.uri?.toUri()
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        // Not every app offers a lasting permission: the hike then has to be chosen again after a restart
        try {
            if (uri != null) resolver.takePersistableUriPermission(uri, read)
        } catch (_: SecurityException) {
        }
        for (old in resolver.persistedUriPermissions) {
            if (old.uri != uri) resolver.releasePersistableUriPermission(old.uri, read)
        }
    }
}
