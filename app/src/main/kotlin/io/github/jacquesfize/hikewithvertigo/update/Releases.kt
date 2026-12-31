package io.github.jacquesfize.hikewithvertigo.update

import io.github.jacquesfize.hikewithvertigo.data.Http
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale

/** A published version. [sha256] is in lower case hexadecimal. */
internal data class AppVersion(val name: String, val url: String, val sha256: String)

internal interface Releases {
    /** The last published version, or null when none can be installed. Throws an IOException when it cannot be known. */
    suspend fun latest(): AppVersion?
    /** [to] is only written once the whole file is there and is the right one. Throws an IOException. */
    suspend fun download(version: AppVersion, to: File)
}

private const val REPOSITORY = "jacquesfize/HikeWithVertigo-mobile"
private const val DOWNLOADS = "https://github.com/$REPOSITORY/releases/download/"

internal class GitHubReleases(private val http: Http) : Releases {
    override suspend fun latest() =
        http.get("https://api.github.com/repos/$REPOSITORY/releases/latest", 15_000) { readRelease(it.decodeToString()) }

    override suspend fun download(version: AppVersion, to: File) = http.get(version.url, 300_000) { bytes ->
        if (sha256(bytes) != version.sha256) throw IOException("Not the published file")
        to.parentFile?.mkdirs()
        to.writeBytes(bytes)
    }
}

/** Null when the APK is not there: the release is published some minutes before its APK is built. */
internal fun readRelease(text: String): AppVersion? {
    val release = try {
        Json.parseToJsonElement(text) as? JsonObject
    } catch (e: SerializationException) {
        throw IOException("Unreadable release", e)
    } ?: throw IOException("Unreadable release")
    val name = release["tag_name"].text()?.removePrefix("v") ?: return null
    val apk = (release["assets"] as? JsonArray)?.filterIsInstance<JsonObject>()?.find { it["name"].text()?.endsWith(".apk") == true }
    val url = apk?.get("browser_download_url").text()?.takeIf { it.startsWith(DOWNLOADS) } ?: return null
    val digest = apk?.get("digest").text()?.takeIf { it.startsWith("sha256:") } ?: return null
    return AppVersion(name, url, digest.removePrefix("sha256:").lowercase())
}

private fun JsonElement?.text() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun sha256(bytes: ByteArray) =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(Locale.ROOT, it) }

/** Whether version [a] comes after [b]. False when one of them is not made of numbers. */
internal fun isNewer(a: String, b: String): Boolean {
    val (x, y) = listOf(a, b).map { name -> name.split('.').map { it.toIntOrNull() ?: return false } }
    for (i in 0 until maxOf(x.size, y.size)) {
        val order = (x.getOrNull(i) ?: 0).compareTo(y.getOrNull(i) ?: 0)
        if (order != 0) return order > 0
    }
    return false
}
