package io.github.jacquesfize.hikewithvertigo.ui

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalResources
import io.github.jacquesfize.hikewithvertigo.R
import io.github.jacquesfize.hikewithvertigo.core.Equipment
import io.github.jacquesfize.hikewithvertigo.core.FactorKey
import io.github.jacquesfize.hikewithvertigo.core.Reason
import io.github.jacquesfize.hikewithvertigo.core.Section
import io.github.jacquesfize.hikewithvertigo.core.Side
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.abs

private const val NBSP = '\u00a0'
private const val NARROW_NBSP = '\u202f'

/**
 * Numbers in the language of the texts, as in web/src/i18n/format.ts. The symbols are written here
 * because they change with the Android version. All spaces are non-breaking.
 */
internal class Numbers(language: String) {
    private val french = language != "en"
    val locale: Locale = if (french) Locale.FRANCE else Locale.UK
    private val space = if (french) NARROW_NBSP else NBSP
    private val symbols = DecimalFormatSymbols(Locale.ROOT).apply {
        decimalSeparator = if (french) ',' else '.'
        groupingSeparator = if (french) NARROW_NBSP else ','
    }
    private fun make(pattern: String) = DecimalFormat(pattern, symbols).apply { roundingMode = RoundingMode.HALF_UP }
    private val whole = make("#,##0")
    private val tenth = make("#,##0.0")
    private val hundredth = make("#,##0.00")
    private val short = make("#,##0.#")

    /** A height may be unknown. Adding 0 turns -0 into 0. */
    private fun DecimalFormat.write(v: Double) = if (v.isFinite()) format(v + 0.0).let { if (it == "-0") "0" else it } else "–"

    fun metres(v: Double) = "${whole.write(v)}${space}m"
    /** Metres under 1 km, kilometres above. */
    fun length(v: Double) = if (v < 1000) metres(v) else "${tenth.write(v / 1000)}${space}km"
    /** Bare kilometre mark along the trail, e.g. "3,24". */
    fun km(dist: Double): String = hundredth.write(dist / 1000)
    fun degrees(v: Double) = "${whole.write(abs(v))}°"
    /** A small share never reads as zero. */
    fun percent(ratio: Double): String =
        if (ratio > 0 && ratio < 0.01) "<$NBSP${percent(0.01)}" else whole.write(ratio * 100) + if (french) "$NBSP%" else "%"
    fun plain(v: Double): String = short.write(v)
    fun day(date: String): String =
        LocalDate.parse(date).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale))
}

/** Numbers and sentences in the language on screen. */
internal class Formats(private val resources: Resources) {
    val numbers = Numbers(resources.getString(R.string.locale_tag))
    private fun text(id: Int, vararg values: Any) = resources.getString(id, *values)

    fun metres(v: Double) = numbers.metres(v)
    fun length(v: Double) = numbers.length(v)
    fun km(dist: Double) = numbers.km(dist)
    fun degrees(v: Double) = numbers.degrees(v)
    fun percent(ratio: Double) = numbers.percent(ratio)

    fun level(level: Int) = text(LEVELS[level])
    fun equipment(kind: Equipment) = text(EQUIPMENT.getValue(kind))
    private fun equipment(kinds: List<Equipment>) = kinds.joinToString(", ") { equipment(it) }
    fun factor(factor: FactorKey) = text(FACTORS.getValue(factor))
    /** Without a side the void alternates, as on switchbacks. */
    fun side(side: Side?) = text(
        when (side) {
            Side.LEFT -> R.string.side_left
            Side.RIGHT -> R.string.side_right
            Side.BOTH -> R.string.side_both
            null -> R.string.side_changing
        },
    )

    fun fromTo(start: Double, end: Double) = text(R.string.detail_from_to, km(start), km(end))
    /** Position of something on the trail: one mark when it is shorter than two samples. */
    fun place(start: Double, end: Double) = if (end - start < 20) "km$NBSP${km(start)}" else fromTo(start, end)

    fun sectionCount(n: Int) =
        if (n == 0) text(R.string.passage_none) else resources.getQuantityString(R.plurals.passage_count, n, n)
    fun ready(n: Int) =
        if (n == 0) text(R.string.status_ready_none) else resources.getQuantityString(R.plurals.status_ready, n, n)

    fun reason(r: Reason, section: Section): String = when (r.factor) {
        FactorKey.DROP -> text(R.string.reason_drop, metres(r.value), side(r.side), length(section.length))
        FactorKey.SLOPE -> text(R.string.reason_slope, degrees(r.value), side(r.side))
        FactorKey.RIDGE -> text(R.string.reason_ridge, metres(r.value))
        FactorKey.DESCENT -> text(R.string.reason_descent, degrees(r.value))
        // Without a list, only the hiking grade in OpenStreetMap is known
        FactorKey.EQUIPMENT -> r.equipment?.takeIf { it.isNotEmpty() }
            ?.let { text(R.string.reason_equipment, equipment(it)) } ?: text(R.string.reason_grade)
    }

    /** The same in a few words, for the map. */
    fun criterion(r: Reason, withSide: Boolean = false): String {
        val side = if (withSide) " ${side(r.side)}" else ""
        return when (r.factor) {
            FactorKey.DROP -> text(R.string.criterion_drop, metres(r.value)) + side
            FactorKey.SLOPE -> text(R.string.criterion_slope, degrees(r.value)) + side
            FactorKey.RIDGE -> text(R.string.criterion_ridge, metres(r.value))
            FactorKey.DESCENT -> text(R.string.criterion_descent, degrees(r.value))
            FactorKey.EQUIPMENT -> r.equipment?.takeIf { it.isNotEmpty() }?.let(::equipment) ?: text(R.string.criterion_grade)
        }
    }

    private companion object {
        val LEVELS = listOf(R.string.level_0, R.string.level_1, R.string.level_2, R.string.level_3, R.string.level_4)
        val EQUIPMENT = mapOf(
            Equipment.VIA_FERRATA to R.string.equipment_via_ferrata, Equipment.LADDER to R.string.equipment_ladder,
            Equipment.CABLE to R.string.equipment_cable, Equipment.ASSISTED to R.string.equipment_assisted,
            Equipment.BRIDGE to R.string.equipment_bridge, Equipment.ROAD_BRIDGE to R.string.equipment_road_bridge,
        )
        val FACTORS = mapOf(
            FactorKey.DROP to R.string.factor_drop, FactorKey.SLOPE to R.string.factor_slope, FactorKey.RIDGE to R.string.factor_ridge,
            FactorKey.DESCENT to R.string.factor_descent, FactorKey.EQUIPMENT to R.string.factor_equipment,
        )
    }
}

@Composable
internal fun rememberFormats(): Formats {
    val resources = LocalResources.current
    val language = resources.getString(R.string.locale_tag)
    return remember(resources, language) { Formats(resources) }
}

internal fun String.capitalised() = replaceFirstChar { it.uppercase() }

/** A weight in words: nobody thinks of their fear as 0.65. */
internal fun strength(weight: Double) = when {
    weight <= 0 -> R.string.strength_none
    weight <= 0.25 -> R.string.strength_little
    weight <= 0.5 -> R.string.strength_some
    weight <= 0.8 -> R.string.strength_much
    else -> R.string.strength_extreme
}
