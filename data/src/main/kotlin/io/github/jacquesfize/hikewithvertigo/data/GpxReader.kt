package io.github.jacquesfize.hikewithvertigo.data

import io.github.jacquesfize.hikewithvertigo.core.Analysis
import io.github.jacquesfize.hikewithvertigo.core.GpxErrorCode
import io.github.jacquesfize.hikewithvertigo.core.GpxException
import io.github.jacquesfize.hikewithvertigo.core.GpxPoint
import io.github.jacquesfize.hikewithvertigo.core.ParsedGpx
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.UnsupportedEncodingException
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class FileTooLargeException : IOException("File too large")

object GpxReader {
    const val MAX_BYTES = 25L * 1024 * 1024
    private const val MIN_LENGTH = 100.0

    /**
     * Tracks first, planned routes otherwise. Blocks: call it off the main thread. Does not close the stream.
     * Throws [GpxException] for a file that cannot be used, [FileTooLargeException], or the fault of the stream.
     */
    fun parse(input: InputStream): ParsedGpx {
        val file = readFile(LimitedStream(input, MAX_BYTES))
        val fromTracks = file.tracks.flatMap { it.segments }.usable()
        val segments = fromTracks.ifEmpty { file.routes.flatMap { it.segments }.usable() }
        if (segments.isEmpty()) throw GpxException(GpxErrorCode.EMPTY)

        val length = segments.sumOf { s -> (1 until s.size).sumOf { haversine(s[it - 1], s[it]) } }
        if (length < MIN_LENGTH) throw GpxException(GpxErrorCode.TOO_SHORT)
        if (length > Analysis.MAX_LENGTH_KM * 1000 || extentKm(segments) > Analysis.MAX_EXTENT_KM) {
            throw GpxException(GpxErrorCode.TOO_LONG)
        }
        val owners = if (fromTracks.isEmpty()) file.routes else file.tracks
        // An empty first name does not make the next track name the hike
        val name = owners.firstOrNull { it.name != null }?.name?.ifEmpty { null } ?: file.name?.ifEmpty { null }
        return ParsedGpx(name, segments)
    }

    private fun List<List<GpxPoint>>.usable() = filter { it.size > 1 }
}

/** A track or a route. Names are null when absent, empty when blank. */
private class Line(val name: String?, val segments: List<List<GpxPoint>>)
private class GpxFile(val name: String?, val tracks: List<Line>, val routes: List<Line>)

private fun invalid() = GpxException(GpxErrorCode.INVALID)

private fun readFile(input: InputStream): GpxFile = try {
    val parser = XmlPullParserFactory.newInstance().newPullParser()
    // The file comes from anywhere: document types are not processed, so no entity is expanded or fetched.
    // Namespaces stay off too, as some exporters use prefixes without declaring them
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
    val start = BufferedInputStream(input)
    // Null: the parser finds the encoding, from the declaration if there is one
    parser.setInput(start, skipToXml(start))
    parser.readGpx()
} catch (e: XmlPullParserException) {
    // The parser may wrap the fault of the stream, which says more
    throw (e.detail as? IOException)?.takeIf { it !is UnsupportedEncodingException } ?: invalid()
} catch (_: UnsupportedEncodingException) {
    throw invalid()
} catch (_: RuntimeException) {
    // Some damaged files break the parser itself. GpxException is not one of these
    throw invalid()
}

/** Text before the XML declaration (byte order mark, blank line) is common and harmless, but parsers refuse it. */
private fun skipToXml(input: BufferedInputStream): String? {
    fun starts(vararg bytes: Int): Boolean {
        input.mark(bytes.size)
        if (bytes.all { input.read() == it }) return true
        input.reset()
        return false
    }
    val wide = if (starts(0xFE, 0xFF)) "UTF-16BE" else if (starts(0xFF, 0xFE)) "UTF-16LE" else null
    val blanks = intArrayOf(0x20, 0x09, 0x0A, 0x0D)
    when (wide) {
        "UTF-16BE" -> while (blanks.any { starts(0, it) }) { }
        "UTF-16LE" -> while (blanks.any { starts(it, 0) }) { }
        else -> while (starts(0xEF, 0xBB, 0xBF) || blanks.any { starts(it) }) { }
    }
    return wide
}

private class LimitedStream(input: InputStream, private var left: Long) : FilterInputStream(input) {
    override fun read(): Int = super.read().also { if (it >= 0) count(1) }
    override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { count(it) }
    override fun markSupported() = false
    private fun count(read: Int) {
        if (read > 0) left -= read
        if (left < 0) throw FileTooLargeException()
    }
}

/** Prefixes vary between exporters (<gpx:trk>), so only local names are compared. */
private val XmlPullParser.localName get() = name.substringAfterLast(':').lowercase(Locale.ROOT)

/** Stops at the next tag which is a direct child, and leaves the parser at the end of the current element. */
private inline fun XmlPullParser.children(visit: (String) -> Unit) {
    val level = depth
    while (true) {
        when (next()) {
            XmlPullParser.START_TAG -> {
                visit(localName)
                // What the visitor left unread, possibly everything
                while (depth > level + 1 || eventType != XmlPullParser.END_TAG) advance()
            }
            XmlPullParser.END_TAG -> return
            XmlPullParser.END_DOCUMENT -> throw invalid()
        }
    }
}

private fun XmlPullParser.advance() {
    if (next() == XmlPullParser.END_DOCUMENT) throw invalid()
}

private fun XmlPullParser.readText(): String {
    val level = depth
    val text = StringBuilder()
    while (depth > level || eventType != XmlPullParser.END_TAG) {
        advance()
        if (eventType == XmlPullParser.TEXT) text.append(this.text)
    }
    return text.trim().toString()
}

private fun XmlPullParser.readGpx(): GpxFile {
    while (eventType != XmlPullParser.START_TAG) advance()
    if (localName != "gpx") throw invalid()
    var name: String? = null
    var described = false
    val tracks = mutableListOf<Line>()
    val routes = mutableListOf<Line>()
    children {
        when (it) {
            "trk" -> tracks += readTrack()
            "rte" -> routes += readRoute()
            "metadata" -> if (!described) {
                described = true
                children { child -> if (child == "name" && name == null) name = readText() }
            }
        }
    }
    // Anything but comments and blanks after the end means a damaged file
    while (next() != XmlPullParser.END_DOCUMENT) if (eventType == XmlPullParser.START_TAG) throw invalid()
    return GpxFile(name, tracks, routes)
}

private fun XmlPullParser.readTrack(): Line {
    var name: String? = null
    val segments = mutableListOf<List<GpxPoint>>()
    children {
        when (it) {
            "name" -> if (name == null) name = readText()
            "trkseg" -> {
                val points = mutableListOf<GpxPoint>()
                children { child -> if (child == "trkpt") readPoint(points) }
                segments += points
            }
        }
    }
    return Line(name, segments)
}

private fun XmlPullParser.readRoute(): Line {
    var name: String? = null
    val points = mutableListOf<GpxPoint>()
    children {
        when (it) {
            "name" -> if (name == null) name = readText()
            "rtept" -> readPoint(points)
        }
    }
    return Line(name, listOf(points))
}

/** NaN for anything but a plain number: Kotlin also accepts endings such as "5f". */
private fun number(value: String?): Double {
    val text = value?.trim().orEmpty()
    return if (text.isNotEmpty() && (text.last().isDigit() || text.last() == '.')) text.toDoubleOrNull() ?: Double.NaN else Double.NaN
}

private fun XmlPullParser.readPoint(points: MutableList<GpxPoint>) {
    val lat = number(getAttributeValue(null, "lat"))
    val lon = number(getAttributeValue(null, "lon"))
    // Web Mercator stops near 85 degrees
    if (!(abs(lat) <= 85 && abs(lon) <= 180)) return
    val last = points.lastOrNull()
    if (last != null && last.lat == lat && last.lon == lon) return
    var ele: String? = null
    children { if (it == "ele" && ele == null) ele = readText() }
    points += GpxPoint(lon = lon, lat = lat, ele = number(ele).takeIf { it.isFinite() })
}

private const val RAD = PI / 180

/** Great-circle distance in metres. */
private fun haversine(a: GpxPoint, b: GpxPoint): Double {
    val s = sin((b.lat - a.lat) * RAD / 2).pow(2) +
        cos(a.lat * RAD) * cos(b.lat * RAD) * sin((b.lon - a.lon) * RAD / 2).pow(2)
    return 2 * 6371008.8 * asin(min(1.0, sqrt(s)))
}

/**
 * Diagonal of the area covered, gaps included, km. The length alone does not limit the
 * terrain to load: far-apart segments, or a line across the date line, add almost nothing to it.
 */
private fun extentKm(segments: List<List<GpxPoint>>): Double {
    var minLat = 90.0
    var maxLat = -90.0
    var minLon = 180.0
    var maxLon = -180.0
    for (s in segments) for (p in s) {
        minLat = min(minLat, p.lat)
        maxLat = max(maxLat, p.lat)
        minLon = min(minLon, p.lon)
        maxLon = max(maxLon, p.lon)
    }
    val widest = if (minLat <= 0 && maxLat >= 0) 0.0 else min(abs(minLat), abs(maxLat))
    return 111.32 * hypot(maxLat - minLat, (maxLon - minLon) * cos(widest * RAD))
}
