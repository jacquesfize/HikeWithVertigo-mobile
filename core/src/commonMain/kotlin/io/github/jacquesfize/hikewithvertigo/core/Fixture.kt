package io.github.jacquesfize.hikewithvertigo.core

import kotlin.math.sin

/** Invented 3 km trek with two sections, for tests, previews and isolated work. Same as web/src/dev/fixture.ts. */
fun fixtureTrek(): Pair<TrekAnalysis, ScoredTrek> {
    val origin = LonLat(5.85, 45.308)
    val n = 301
    val samples = List(n) { i ->
        val x = i * 9.0 - 1350
        val y = sin(i / 25.0) * 220
        val p = toLonLat(x, y, origin)
        TrackSample(x, y, p.lon, p.lat, ele = 1400 + i * 2 + sin(i / 10.0) * 12, dist = i * 10.0, segment = 0)
    }
    val metrics = List(n) { i ->
        val cliff = i in 120..150
        val ridge = i in 220..232
        PointMetrics(
            dropLeft = if (ridge) 18.0 else 1.0, dropRight = if (cliff) 45.0 else if (ridge) 22.0 else 2.0,
            slopeLeft = if (ridge) 48.0 else 8.0, slopeRight = if (cliff) 68.0 else if (ridge) 52.0 else 12.0,
            edgeLeft = if (ridge) 4.0 else 30.0, edgeRight = if (cliff) 3.0 else if (ridge) 5.0 else 30.0,
            gradient = 11.0, equipment = if (cliff && i > 140) listOf(Equipment.CABLE) else emptyList(), sac = if (cliff) 3 else 2,
        )
    }
    fun section(start: Int, end: Int, level: Int, score: Double, peak: Int, drop: Double, side: Side, reasons: List<Reason>) =
        Section("$start-$end", start, end, start * 10.0, end * 10.0, (end - start) * 10.0, level, score, peak, drop, side, reasons)
    val sections = listOf(
        section(120, 150, 4, 91.0, 135, 45.0, Side.RIGHT, listOf(
            Reason(FactorKey.DROP, 45.0, Side.RIGHT), Reason(FactorKey.SLOPE, 68.0, Side.RIGHT),
            Reason(FactorKey.EQUIPMENT, 0.0, equipment = listOf(Equipment.CABLE)),
        )),
        section(220, 232, 2, 58.0, 226, 22.0, Side.BOTH, listOf(Reason(FactorKey.RIDGE, 18.0, Side.BOTH))),
    )
    val scores = FloatArray(n)
    val levels = IntArray(n)
    for (s in sections) for (i in s.start..s.end) {
        scores[i] = s.peakScore.toFloat()
        levels[i] = s.level
    }
    val trek = TrekAnalysis(
        name = "Fixture", origin = origin, bounds = Bounds(-1350.0, -220.0, 1350.0, 220.0), samples = samples, metrics = metrics,
        stats = TrekStats(3000.0, 640.0, 40.0, 1400.0, 2000.0), terrain = TerrainSource.IGN, osmAvailable = true,
    )
    return trek to ScoredTrek(scores, levels, sections)
}
