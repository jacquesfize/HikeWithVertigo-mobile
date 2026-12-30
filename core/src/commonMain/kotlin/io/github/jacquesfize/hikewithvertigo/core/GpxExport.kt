package io.github.jacquesfize.hikewithvertigo.core

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong

/** Words of the waypoints, in the language of the person. */
interface WaypointText {
    fun name(section: Section, index: Int): String
    fun description(section: Section): String
}

/** Escapes XML and drops the control characters XML 1.0 forbids. */
fun escapeXml(text: String): String = buildString(text.length) {
    for (c in text) when (c) {
        '&' -> append("&amp;")
        '<' -> append("&lt;")
        '>' -> append("&gt;")
        '"' -> append("&quot;")
        '\'' -> append("&apos;")
        '\t', '\n', '\r' -> append(c)
        '\uFFFE', '\uFFFF' -> Unit
        else -> if (c >= ' ') append(c)
    }
}

/** Always with a point and never with an exponent, whatever the language of the phone. */
private fun fixed(v: Double, digits: Int): String {
    val scale = 10.0.pow(digits).toLong()
    val n = (abs(v) * scale).roundToLong()
    return "${if (v < 0 && n > 0) "-" else ""}${n / scale}.${(n % scale).toString().padStart(digits, '0')}"
}

private fun position(p: TrackSample) = "lat=\"${fixed(p.lat, 6)}\" lon=\"${fixed(p.lon, 6)}\""
private fun height(p: TrackSample) = if (p.ele.isFinite()) "<ele>${fixed(p.ele, 1)}</ele>" else ""

/** GPX 1.1: one waypoint where each section begins, then the track. Same file as web/src/exports/gpx.ts. */
fun buildGpx(trek: TrekAnalysis, sections: List<Section>, name: String, text: WaypointText): String = buildString {
    fun line(s: String) { append(s).append('\n') }
    val title = "<name>${escapeXml(name)}</name>"
    line("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
    line("<gpx version=\"1.1\" creator=\"HikeWithVertigo\" xmlns=\"http://www.topografix.com/GPX/1/1\">")
    line("  <metadata>$title</metadata>")
    sections.forEachIndexed { i, s ->
        val p = trek.samples[s.start]
        line(
            "  <wpt ${position(p)}>${height(p)}<name>${escapeXml(text.name(s, i))}</name><desc>${escapeXml(text.description(s))}</desc>" +
                "<sym>Danger Area</sym><type>vertigo-${s.level}</type></wpt>",
        )
    }
    line("  <trk>")
    line("    $title")
    var segment: Int? = null
    for (p in trek.samples) {
        if (p.segment != segment) {
            if (segment != null) line("    </trkseg>")
            line("    <trkseg>")
            segment = p.segment
        }
        line("      <trkpt ${position(p)}>${height(p)}</trkpt>")
    }
    if (segment != null) line("    </trkseg>")
    line("  </trk>")
    line("</gpx>")
}
