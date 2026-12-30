package io.github.jacquesfize.hikewithvertigo.exports

import java.io.File
import java.io.OutputStream
import java.text.Normalizer

internal enum class ExportKind(val extension: String, val type: String) {
    GPX("gpx", "application/gpx+xml"), REPORT("pdf", "application/pdf"), IMAGE("png", "image/png"),
}

/** "Dent de Crolles / Œille.gpx" becomes "dent-de-crolles-oeille". Same as web/src/exports/download.ts. */
internal fun slug(name: String): String =
    Normalizer.normalize(name.replace(Regex("\\.gpx$", RegexOption.IGNORE_CASE), "").replace(Regex("[œŒ]"), "oe"), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}"), "").lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-')
        .take(60).trimEnd { it == '-' || it.isHighSurrogate() }.ifEmpty { "hike" }

internal fun exportName(hike: String, kind: ExportKind) = "${slug(hike)}-vertigo.${kind.extension}"

/** Time left to the other app to read a shared file. */
private const val KEEP = 60 * 60 * 1000L

/**
 * The only files other apps may read, each in a folder of its own: a new export never changes one being read.
 * They tell where the person goes, so they do not stay.
 */
internal class ExportFiles(private val folder: File, private val now: () -> Long = System::currentTimeMillis) {
    fun clean() {
        for (old in folder.listFiles().orEmpty()) {
            val age = now() - (old.name.toLongOrNull() ?: 0)
            // A clock set back must not keep files for ever
            if (age !in 0..KEEP) old.deleteRecursively()
        }
    }

    /** Removes what was written when [write] fails. */
    suspend fun create(name: String, write: suspend (OutputStream) -> Unit): File {
        clean()
        var id = now()
        while (File(folder, "$id").exists()) id++
        val file = File(File(folder, "$id").apply { mkdirs() }, name)
        try {
            file.outputStream().buffered().use { write(it) }
            return file
        } catch (e: Throwable) {
            delete(file)
            throw e
        }
    }

    fun delete(file: File) {
        file.parentFile?.takeIf { it.parentFile == folder }?.deleteRecursively()
    }
}
