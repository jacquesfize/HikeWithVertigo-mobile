package io.github.jacquesfize.hikewithvertigo.core

import kotlinx.serialization.json.Json
import java.io.File
import java.util.zip.GZIPInputStream

/** Results recorded from the web app, see tools/golden. NaN and Infinity are strings there. */
object Golden {
    private val dir = File(System.getProperty("testdata"), "dent-de-crolles")
    val json = Json { ignoreUnknownKeys = true; isLenient = true; allowSpecialFloatingPointValues = true }
    fun bytes(name: String): ByteArray = GZIPInputStream(File(dir, name).inputStream()).use { it.readBytes() }
    fun text(name: String) = bytes("$name.json.gz").decodeToString()
    val gpx by lazy { json.decodeFromString<ParsedGpx>(text("gpx")) }
    val analysis by lazy { json.decodeFromString<TrekAnalysis>(text("analysis")) }
}
