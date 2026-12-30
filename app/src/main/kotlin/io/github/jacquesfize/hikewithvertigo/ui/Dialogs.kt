package io.github.jacquesfize.hikewithvertigo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.jacquesfize.hikewithvertigo.R
import io.github.jacquesfize.hikewithvertigo.core.FactorKey
import io.github.jacquesfize.hikewithvertigo.core.LEVEL_MIN
import io.github.jacquesfize.hikewithvertigo.core.PointMetrics
import io.github.jacquesfize.hikewithvertigo.core.ScoredTrek
import io.github.jacquesfize.hikewithvertigo.core.Section
import io.github.jacquesfize.hikewithvertigo.core.Side
import io.github.jacquesfize.hikewithvertigo.core.VertigoSettings
import io.github.jacquesfize.hikewithvertigo.state.Explainer
import io.github.jacquesfize.hikewithvertigo.state.FactorDetail
import io.github.jacquesfize.hikewithvertigo.state.News
import io.github.jacquesfize.hikewithvertigo.state.OpenTrek
import kotlin.math.roundToInt

@Composable
internal fun Separator(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(1.dp).background(Palette.Line))

@Composable
internal fun PanelTitle(text: String, modifier: Modifier = Modifier) = Text(text, modifier.semantics { heading() }, style = Type.Title)

@Composable
internal fun AppDialog(title: String, onClose: () -> Unit, width: Dp = 512.dp, content: @Composable ColumnScope.() -> Unit) = Dialog(
    onClose, DialogProperties(usePlatformDefaultWidth = false),
) {
    Column(Modifier.safeDrawingPadding().padding(12.dp).widthIn(max = width).fillMaxWidth().panel()) {
        // The title and its button stay in place while the text scrolls
        Row(Modifier.padding(start = 20.dp, top = 8.dp, end = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            PanelTitle(title, Modifier.weight(1f))
            RoundButton(AppIcon.CLOSE, stringResource(R.string.close), onClose)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 20.dp), content = content)
    }
}

/** What the four levels mean. */
@Composable
internal fun LevelsDialog(onClose: () -> Unit) = AppDialog(stringResource(R.string.levels_title), onClose, 416.dp) {
    val formats = rememberFormats()
    val help = listOf(R.string.level_help_1, R.string.level_help_2, R.string.level_help_3, R.string.level_help_4)
    help.forEachIndexed { i, text ->
        Row(Modifier.padding(top = 12.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp)) {
            LevelMark(i + 1, Modifier.padding(top = 4.dp))
            Column {
                Text(formats.level(i + 1), fontWeight = FontWeight.Bold)
                Text(stringResource(text), style = Type.Small)
            }
        }
    }
}

/** What changed in each version. Opens by itself once after an update. */
@Composable
internal fun NewsDialog(news: News, onClose: () -> Unit) =
    AppDialog(stringResource(if (news.updated) R.string.news_updated else R.string.news_title), onClose) {
        val formats = rememberFormats()
        for (release in news.releases) {
            Separator(Modifier.padding(top = 12.dp))
            Text(formats.numbers.day(release.date), Modifier.padding(top = 12.dp).semantics { heading() }, Palette.InkSoft, style = Type.Small, fontWeight = FontWeight.SemiBold)
            for (item in release.items) Column(Modifier.padding(top = 8.dp)) {
                Text(stringResource(item.title), fontWeight = FontWeight.Bold)
                Text(stringResource(item.text), style = Type.Small)
            }
        }
        if (news.updated) Text(stringResource(R.string.news_again), Modifier.padding(top = 16.dp), Palette.InkSoft, style = Type.Small)
    }

/** Step-by-step score of a section, or of the whole trail when [section] is null. */
@Composable
internal fun CalculationDialog(trek: OpenTrek, scored: ScoredTrek, settings: VertigoSettings, explainer: Explainer, section: Section?, onClose: () -> Unit) {
    val formats = rememberFormats()
    val index = section?.peak ?: scored.scores.indices.maxBy { scored.scores[it] }
    val point = trek.analysis.metrics[index]
    val result = explainer.explain(point, settings)
    val level = section?.level ?: LEVEL_MIN.count { result.score >= it }
    val title = if (section == null) stringResource(R.string.calc_title_none)
    else stringResource(R.string.calc_title, scored.sections.indexOf(section) + 1)
    AppDialog(title, onClose, 672.dp) {
        val km = formats.km(trek.analysis.samples[index].dist)
        Text(stringResource(if (section == null) R.string.calc_where_none else R.string.calc_where, km), Modifier.padding(bottom = 8.dp), style = Type.Small)

        val names = listOf(R.string.calc_effect, R.string.calc_weight, R.string.calc_points).map { stringResource(it) }
        val stacked = largeText()
        if (!stacked) CalcRow(names, Type.Tiny.copy(fontWeight = FontWeight.Bold)) {
            Text(stringResource(R.string.calc_factor), style = Type.Tiny, fontWeight = FontWeight.Bold)
        }
        for (f in result.factors) {
            Separator()
            val values = listOf(formats.percent(f.effect), formats.percent(f.weight), if (f.points > 0) "+${f.points}" else "0")
            // Without room for columns, each figure comes after its name
            if (stacked) Column(Modifier.padding(vertical = 8.dp).semantics(mergeDescendants = true) {}) {
                FactorText(f, point, formats)
                for ((name, value) in names zip values) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(name, Modifier.weight(1f), style = Type.Small)
                    Text(value, style = Type.Small, fontWeight = FontWeight.Bold)
                }
            } else CalcRow(values, Type.Small) { FactorText(f, point, formats) }
        }
        Separator()
        Row(
            Modifier.padding(vertical = 12.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            FlowRow(Modifier.weight(1f), Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.calc_score), fontWeight = FontWeight.Bold)
                LevelMark(level)
                Text(formats.level(level), fontWeight = FontWeight.Bold)
            }
            Text("${result.score}", style = Type.Title.copy(textDecoration = null), fontWeight = FontWeight.ExtraBold)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LEVEL_MIN.forEachIndexed { i, min ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    LevelMark(i + 1)
                    Text(stringResource(R.string.calc_from, formats.level(i + 1), min.roundToInt()), style = Type.Small)
                }
            }
        }
        Text(stringResource(R.string.calc_how), Modifier.padding(top = 12.dp), style = Type.Small)
        Text(stringResource(R.string.calc_basis), Modifier.padding(top = 8.dp), style = Type.Small)
    }
}

@Composable
private fun CalcRow(values: List<String>, style: androidx.compose.ui.text.TextStyle, first: @Composable () -> Unit) =
    Row(Modifier.padding(vertical = 8.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(6.dp)) {
        Box(Modifier.weight(3f)) { first() }
        values.forEachIndexed { i, value ->
            Text(value, Modifier.weight(if (i == 2) 0.9f else 1.15f), textAlign = TextAlign.End, style = style, fontWeight = if (i == 2) FontWeight.Bold else style.fontWeight)
        }
    }

@Composable
private fun FactorText(f: FactorDetail, point: PointMetrics, formats: Formats) = Column {
    Text(formats.factor(f.factor), style = Type.Small, fontWeight = FontWeight.Bold)
    Text(measure(f, point, formats), style = Type.Small, fontWeight = FontWeight.Medium)
    val notes = listOfNotNull(
        f.ramp?.let { stringResource(R.string.calc_range, amount(f, it.from, formats), amount(f, it.to, formats)) },
        if (f.factor == FactorKey.EQUIPMENT && point.equipment.isEmpty() && point.sac != null) stringResource(R.string.calc_grade_from) else null,
        if (f.full - f.effect > 0.005) stringResource(R.string.calc_reduced) else null,
    )
    if (notes.isNotEmpty()) Text(notes.joinToString(", "), color = Palette.InkSoft, style = Type.Tiny)
}

private fun amount(f: FactorDetail, v: Double, formats: Formats) =
    if (f.factor == FactorKey.SLOPE || f.factor == FactorKey.DESCENT) formats.degrees(v) else formats.metres(v)

@Composable
private fun measure(f: FactorDetail, point: PointMetrics, formats: Formats): String {
    val grade = point.sac
    if (f.factor == FactorKey.EQUIPMENT) return when {
        point.equipment.isNotEmpty() -> point.equipment.joinToString(", ") { formats.equipment(it) }
        grade != null -> stringResource(R.string.calc_grade, grade)
        else -> stringResource(R.string.calc_nothing)
    }
    val side = if (f.factor == FactorKey.RIDGE) Side.BOTH else f.side
    return amount(f, f.value, formats) + if (side == null) "" else " ${formats.side(side)}"
}
