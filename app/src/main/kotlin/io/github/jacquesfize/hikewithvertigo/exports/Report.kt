package io.github.jacquesfize.hikewithvertigo.exports

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfDocument
import androidx.compose.ui.geometry.Size
import androidx.core.graphics.scale
import io.github.jacquesfize.hikewithvertigo.R
import io.github.jacquesfize.hikewithvertigo.core.FactorKey
import io.github.jacquesfize.hikewithvertigo.core.PresetKey
import io.github.jacquesfize.hikewithvertigo.ui.strength
import java.io.OutputStream
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.roundToInt

/** A4 in points, 1/72 inch, with margins of 14 mm. */
private const val PAGE_WIDTH = 595
private const val PAGE_HEIGHT = 842
private const val MARGIN = 40f
private const val FOOT = 20f
/** Texts are laid out four times larger, then reduced: at real size, letters would be placed on whole points. */
private const val FINE = 4f
/** About 300 dots per inch at the size of the page; more only makes the file heavier. */
private const val LARGEST = 1500

/** The report of the web app (PrintReport.vue), page by page. [map] is recycled. */
internal fun writeReport(context: Context, subject: Subject, map: Bitmap?, out: OutputStream) {
    val small = map?.reduced()
    val writer = Writer(context, (PAGE_WIDTH - 2 * MARGIN) * FINE, FINE)
    val pages = paginate(report(writer, subject, small), (PAGE_HEIGHT - 2 * MARGIN - FOOT) * FINE)
    val area = Size(writer.width, (PAGE_HEIGHT - 2 * MARGIN) * FINE)
    val document = PdfDocument()
    try {
        pages.forEachIndexed { i, blocks ->
            val page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, i + 1).create())
            page.canvas.translate(MARGIN, MARGIN)
            page.canvas.scale(1 / FINE, 1 / FINE)
            val foot = writer.paragraph(writer.text(R.string.report_page, i + 1, pages.size), writer.small)
            drawBlocks(blocks + Placed(foot, area.height - foot.height), page.canvas, writer.density, area)
            document.finishPage(page)
        }
        document.writeTo(out)
    } finally {
        document.close()
        small?.recycle()
    }
}

private fun Bitmap.reduced(): Bitmap {
    val ratio = LARGEST / max(width, height).toFloat()
    return if (ratio >= 1) this else scale((width * ratio).roundToInt(), (height * ratio).roundToInt()).also { recycle() }
}

private fun report(w: Writer, subject: Subject, map: Bitmap?): List<Block> = buildList {
    val formats = w.formats
    val analysis = subject.trek.analysis
    val sections = subject.scored.sections
    add(w.hero(subject.trek.name))
    add(w.paragraph("${w.text(R.string.report_title)}. ${w.text(R.string.report_date, formats.numbers.day(LocalDate.now().toString()))}."))
    add(w.facts(subject))
    addAll(w.warnings(subject))
    add(w.profile(subject))
    add(w.legend())

    add(w.title(w.text(R.string.report_sections)))
    if (sections.isEmpty()) add(w.paragraph("${w.text(R.string.detail_none_title)}. ${w.text(R.string.detail_none_text)}"))
    else addAll(w.table(
        listOf("", w.text(R.string.report_level), w.text(R.string.report_km), w.text(R.string.report_length), w.text(R.string.report_drop), w.text(R.string.report_reasons)),
        sections.mapIndexed { i, s ->
            listOf(
                "${i + 1}", formats.level(s.level), formats.fromTo(s.startDist, s.endDist), formats.length(s.length), formats.metres(s.maxDrop),
                s.reasons.joinToString("\n") { formats.reason(it, s) },
            )
        },
    ))

    if (analysis.osmAvailable) {
        add(w.title(w.text(R.string.equipment_title)))
        if (subject.trek.equipment.isEmpty()) add(w.paragraph(w.text(R.string.equipment_none))) else addAll(w.equipment(subject))
    }

    if (map != null) {
        add(w.title(w.text(R.string.report_map)))
        add(w.picture(map, tallest = 370f))
        add(w.paragraph(w.credits(subject), w.small))
    }

    add(w.title(w.text(R.string.report_settings)))
    val preset = when (subject.settings.preset) {
        PresetKey.UNEASY -> R.string.preset_uneasy
        PresetKey.SENSITIVE -> R.string.preset_sensitive
        PresetKey.VERY -> R.string.preset_very
    }
    add(w.paragraph("${w.pair(w.text(R.string.report_preset), w.text(preset))}."))
    for (f in FactorKey.entries) add(w.paragraph(w.pair(formats.factor(f), w.text(strength(subject.settings.weights.getValue(f)))), before = 2f))

    add(w.title(w.text(R.string.detail_limits_title)))
    for (text in listOf(R.string.detail_limits, R.string.brand_sources_text, R.string.brand_caution)) add(w.paragraph(w.text(text)))
}
