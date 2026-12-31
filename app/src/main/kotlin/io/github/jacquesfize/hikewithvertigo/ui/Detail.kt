package io.github.jacquesfize.hikewithvertigo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.jacquesfize.hikewithvertigo.R
import io.github.jacquesfize.hikewithvertigo.core.Analysis
import io.github.jacquesfize.hikewithvertigo.core.AnalysisStep
import io.github.jacquesfize.hikewithvertigo.core.FactorKey
import io.github.jacquesfize.hikewithvertigo.core.PresetKey
import io.github.jacquesfize.hikewithvertigo.core.Section
import io.github.jacquesfize.hikewithvertigo.core.TerrainSource
import io.github.jacquesfize.hikewithvertigo.state.Loading
import io.github.jacquesfize.hikewithvertigo.state.OpenTrek
import io.github.jacquesfize.hikewithvertigo.state.TrekError
import io.github.jacquesfize.hikewithvertigo.state.TrekUiState
import io.github.jacquesfize.hikewithvertigo.state.TrekViewModel
import kotlin.math.roundToInt

@Composable
internal fun stepName(loading: Loading) = stringResource(
    when (loading.step) {
        null -> R.string.step_read
        AnalysisStep.TERRAIN -> R.string.step_terrain
        AnalysisStep.OSM -> R.string.step_osm
        AnalysisStep.METRICS -> R.string.step_metrics
    },
)

@Composable
internal fun LoadingBar(loading: Loading, modifier: Modifier = Modifier) = Column(modifier, Arrangement.spacedBy(8.dp)) {
    val step = stepName(loading)
    Text(step, fontWeight = FontWeight.SemiBold)
    Bar(loading.ratio.coerceAtLeast(0.03), Palette.Primary, Modifier.semantics {
        contentDescription = step
        progressBarRangeInfo = ProgressBarRangeInfo(loading.ratio.toFloat(), 0f..1f)
    })
}

@Composable
internal fun Bar(share: Double, color: Color, modifier: Modifier = Modifier) =
    Box(modifier.fillMaxWidth().height(8.dp).clip(Corners).background(Palette.Line)) {
        Box(Modifier.fillMaxWidth(share.toFloat().coerceIn(0f, 1f)).fillMaxHeight().clip(Corners).background(color))
    }

@Composable
internal fun ErrorBox(error: TrekError, previousKept: Boolean, onRetry: () -> Unit, modifier: Modifier = Modifier) = Column(
    modifier.fillMaxWidth().panel(Palette.level(3), 2.dp).padding(12.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive },
) {
    val formats = rememberFormats()
    Text(
        when (error) {
            TrekError.INVALID -> stringResource(R.string.error_invalid)
            TrekError.EMPTY -> stringResource(R.string.error_empty)
            TrekError.TOO_SHORT -> stringResource(R.string.error_too_short)
            TrekError.TOO_LONG -> stringResource(R.string.error_too_long, formats.length(Analysis.MAX_LENGTH_KM * 1000))
            TrekError.SIZE -> stringResource(R.string.error_size)
            TrekError.UNREADABLE -> stringResource(R.string.error_unreadable)
            TrekError.NETWORK -> stringResource(R.string.error_network)
            TrekError.MEMORY -> stringResource(R.string.error_memory)
        },
        style = Type.Small,
    )
    if (previousKept) Text(stringResource(R.string.upload_previous_kept), Modifier.padding(top = 4.dp), style = Type.Small)
    // The others are faults of the file: trying again would change nothing
    if (error == TrekError.NETWORK) AppButton(stringResource(R.string.scene_retry), onRetry, Modifier.padding(top = 10.dp), main = true)
}

/** Name of the trail and its figures, or how the next one is coming along. [action] stands at the end of the first line. */
@Composable
internal fun RouteSummary(state: TrekUiState, trek: OpenTrek, onRetry: () -> Unit, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) = Column(modifier) {
    if (state.loading != null) return@Column LoadingBar(state.loading, Modifier.padding(top = 8.dp, bottom = 12.dp))
    Row(Modifier.heightIn(min = Touch), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text(trek.name, Modifier.weight(1f), fontWeight = FontWeight.Bold, maxLines = if (largeText()) 1 else 2, overflow = TextOverflow.Ellipsis, style = Type.Small)
        action()
    }
    Facts(trek)
    if (state.error != null) ErrorBox(state.error, previousKept = true, onRetry, Modifier.padding(top = 8.dp))
}

/** The route on one line, a symbol before each figure. */
@Composable
private fun Facts(trek: OpenTrek) {
    val formats = rememberFormats()
    val s = trek.analysis.stats
    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Fact(AppIcon.DISTANCE, stringResource(R.string.stats_distance), formats.length(s.length))
        Fact(AppIcon.ASCENT, stringResource(R.string.stats_ascent), formats.metres(s.ascent))
        Fact(AppIcon.DESCENT, stringResource(R.string.stats_descent), formats.metres(s.descent))
        Fact(
            AppIcon.ALTITUDE, stringResource(R.string.stats_altitude), formats.metres(s.maxEle),
            stringResource(R.string.stats_range, formats.metres(s.minEle), formats.metres(s.maxEle)),
        )
    }
}

/** [spoken] replaces the figure for screen readers when it says more. */
@Composable
private fun Fact(icon: AppIcon, name: String, value: String, spoken: String = value) = Row(
    Modifier.background(Palette.Ground, Corners).padding(horizontal = 7.dp, vertical = 4.dp).clearAndSetSemantics { contentDescription = "$name, $spoken" },
    Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
) {
    AppIcon(icon, size = 15.dp, tint = Palette.InkSoft)
    Text(value, color = Palette.InkSoft, style = Type.Small, fontWeight = FontWeight.Bold, maxLines = 1)
}

/** Everything about the open trek except its name and figures. With [follow], the list scrolls to the section chosen on the map. */
@Composable
internal fun Detail(
    state: TrekUiState, trek: OpenTrek, model: TrekViewModel, slots: Slots, follow: Boolean, onChoose: () -> Unit,
    onPick: (String) -> Unit, onVisit: (Int) -> Unit, onCalculation: (Section?) -> Unit, modifier: Modifier = Modifier,
) = Column(modifier) {
    AppButton(stringResource(R.string.upload_change), onChoose, Modifier.fillMaxWidth().padding(top = 12.dp), AppIcon.FILE)
    slots.savedHikes?.invoke()
    slots.hike?.invoke()
    when (trek.analysis.terrain) {
        TerrainSource.IGN -> Unit
        TerrainSource.TERRARIUM -> Notice(stringResource(R.string.stats_terrarium))
        TerrainSource.MIXED -> Notice(stringResource(R.string.stats_mixed))
    }
    if (!trek.analysis.osmAvailable) Notice(stringResource(R.string.stats_osm_missing))

    Separator(Modifier.padding(vertical = 14.dp))
    SettingsBlock(state, model)
    Separator(Modifier.padding(vertical = 14.dp))

    val formats = rememberFormats()
    PanelTitle(stringResource(R.string.detail_title))
    // Always visible, next to the results it is about
    Text(stringResource(R.string.brand_caution), Modifier.padding(top = 4.dp), style = Type.Small)
    var limits by rememberSaveable { mutableStateOf(false) }
    LinkButton(stringResource(R.string.detail_limits_title), { limits = !limits })
    if (limits) Text(stringResource(R.string.detail_limits), Modifier.padding(bottom = 8.dp), style = Type.Small)

    if (state.exposedShare > 0) {
        val length = formats.length(state.exposedLength)
        val share = formats.percent(state.exposedShare)
        Text(bold(stringResource(R.string.stats_exposed, length, share), length, share), style = Type.Small)
        // The line above says it to screen readers
        Bar(state.exposedShare, Palette.Exposed, Modifier.padding(top = 4.dp, bottom = 8.dp).clearAndSetSemantics {})
    }
    if (state.sections.isEmpty()) {
        Text(stringResource(R.string.detail_none_title), Modifier.padding(top = 4.dp), fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.detail_none_text), Modifier.padding(top = 4.dp, bottom = 12.dp))
        AppButton(stringResource(R.string.calc_open), { onCalculation(null) })
    } else state.sections.forEachIndexed { i, s ->
        SectionRow(s, i + 1, s.id == state.selected?.id, formats, follow, { onPick(s.id) }, { onCalculation(s) })
    }

    if (trek.analysis.osmAvailable) EquipmentList(trek, formats, onVisit)
    slots.exports?.invoke(state)
}

/** Puts the given figures in bold where they stand in a sentence. */
private fun bold(text: String, vararg parts: String): AnnotatedString = buildAnnotatedString {
    append(text)
    for (part in parts) text.indexOf(part).takeIf { it >= 0 }?.let { addStyle(SpanStyle(fontWeight = FontWeight.Bold), it, it + part.length) }
}

@Composable
private fun Notice(text: String) = Row(Modifier.padding(top = 12.dp).height(IntrinsicSize.Min)) {
    Box(Modifier.width(4.dp).fillMaxHeight().background(Palette.level(2)))
    Text(text, Modifier.padding(start = 10.dp), style = Type.Small)
}

@Composable
private fun SectionRow(section: Section, n: Int, chosen: Boolean, formats: Formats, follow: Boolean, onPick: () -> Unit, onInfo: () -> Unit) {
    // Not in the sheet: scrolling there would open it
    val place = remember { BringIntoViewRequester() }
    LaunchedEffect(chosen, follow) { if (chosen && follow) place.bringIntoView() }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).bringIntoViewRequester(place).clip(Corners)
            .border(2.dp, if (chosen) Palette.Primary else Color.Transparent, Corners),
    ) {
        Row(
            Modifier.weight(1f).clickable(onClick = onPick).semantics(mergeDescendants = true) { selected = chosen }.padding(10.dp),
            Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "$n", Modifier.background(if (chosen) Palette.Primary else Palette.Panel, Corners)
                    .border(1.5.dp, if (chosen) Palette.Primary else Palette.Ink, Corners).padding(horizontal = 7.dp, vertical = 2.dp),
                if (chosen) Color.White else Palette.Ink, style = Type.Tiny, fontWeight = FontWeight.Bold,
            )
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    LevelMark(section.level)
                    Text(formats.level(section.level), fontWeight = FontWeight.Bold)
                }
                Text("${formats.fromTo(section.startDist, section.endDist)}, ${formats.length(section.length)}", style = Type.Small)
                for (r in if (chosen) section.reasons else section.reasons.take(1)) Text(formats.reason(r, section), style = Type.Small)
            }
        }
        // Explains the score without moving the map
        RoundButton(AppIcon.INFO, stringResource(R.string.calc_open_section, n), onInfo, tint = Palette.InkSoft)
    }
}

@Composable
private fun EquipmentList(trek: OpenTrek, formats: Formats, onVisit: (Int) -> Unit) = Column(Modifier.padding(top = 16.dp)) {
    Text(stringResource(R.string.equipment_title), fontWeight = FontWeight.Bold)
    if (trek.equipment.isEmpty()) Text(stringResource(R.string.equipment_none), style = Type.Small)
    FlowRow(Modifier.padding(top = 6.dp), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) {
        for (e in trek.equipment) Row(
            Modifier.panel().clickable { onVisit((e.start + e.end) / 2) }.heightIn(min = Touch).padding(horizontal = 10.dp, vertical = 4.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            EquipmentIcon(e.kind)
            val name = formats.equipment(e.kind).capitalised()
            Text(bold("$name ${formats.place(e.startDist, e.endDist)}", name), style = Type.Small)
        }
    }
}

@Composable
private fun SettingsBlock(state: TrekUiState, model: TrekViewModel) {
    PanelTitle(stringResource(R.string.settings_title), Modifier.padding(bottom = 8.dp))
    SegmentedControl(
        stringResource(R.string.settings_presets),
        listOf(
            Option(PresetKey.UNEASY, stringResource(R.string.preset_uneasy)), Option(PresetKey.SENSITIVE, stringResource(R.string.preset_sensitive)),
            Option(PresetKey.VERY, stringResource(R.string.preset_very)),
        ),
        state.settings.preset, model::applyPreset, Modifier.fillMaxWidth(),
    )
    // Five sliders push the list far down: they open on request
    var open by rememberSaveable { mutableStateOf(false) }
    AppButton(
        // Said here too: the notice below may be out of sight, and one appearing above would move the slider under the finger
        stringResource(
            if (state.adjusted) (if (open) R.string.settings_hide_changed else R.string.settings_show_changed)
            else if (open) R.string.settings_hide_factors else R.string.settings_show_factors,
        ),
        { open = !open },
        Modifier.fillMaxWidth().padding(top = 8.dp), end = if (open) AppIcon.UP else AppIcon.DOWN,
    )
    if (open) for (factor in FactorKey.entries) WeightSlider(factor, state.settings.weights.getValue(factor)) { model.setWeight(factor, it) }
    if (state.adjusted) {
        Notice(stringResource(R.string.settings_changed))
        LinkButton(stringResource(R.string.settings_reset), { model.applyPreset(state.settings.preset) })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WeightSlider(factor: FactorKey, weight: Double, onChange: (Double) -> Unit) = Column(Modifier.padding(top = 10.dp)) {
    val name = rememberFormats().factor(factor)
    val words = stringResource(strength(weight))
    // Screen readers get both from the slider
    FlowRow(Modifier.fillMaxWidth().clearAndSetSemantics {}, Arrangement.SpaceBetween) {
        Text(name, Modifier.padding(end = 12.dp), style = Type.Small, fontWeight = FontWeight.SemiBold)
        Text(words, color = Palette.InkSoft, style = Type.Small)
    }
    val slider = remember { SliderState(weight.toFloat(), steps = 19) }
    slider.value = weight.toFloat()
    Slider(
        slider,
        // Steps of 0.05, without the noise of floating point
        { onChange((it * 20).roundToInt() / 20.0) },
        Modifier.fillMaxWidth().height(Touch).semantics {
            contentDescription = name
            stateDescription = words
        },
        thumb = { Box(Modifier.size(16.dp, 24.dp).panel(Palette.PrimaryDark, 2.dp)) },
        track = {
            Box(Modifier.fillMaxWidth().height(6.dp).background(Palette.Line, Corners)) {
                Box(Modifier.fillMaxWidth(weight.toFloat()).fillMaxHeight().background(Palette.Primary, Corners))
            }
        },
    )
}
