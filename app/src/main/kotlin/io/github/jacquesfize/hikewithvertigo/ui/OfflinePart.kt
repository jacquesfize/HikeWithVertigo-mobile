package io.github.jacquesfize.hikewithvertigo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.jacquesfize.hikewithvertigo.R
import io.github.jacquesfize.hikewithvertigo.data.Estimate
import io.github.jacquesfize.hikewithvertigo.data.SaveFault
import io.github.jacquesfize.hikewithvertigo.state.HikeRow
import io.github.jacquesfize.hikewithvertigo.state.HikeStatus
import io.github.jacquesfize.hikewithvertigo.state.OfflineHikes
import io.github.jacquesfize.hikewithvertigo.state.OpenTrek
import io.github.jacquesfize.hikewithvertigo.state.TrekUiState
import io.github.jacquesfize.hikewithvertigo.state.TrekViewModel
import io.github.jacquesfize.hikewithvertigo.state.savedSource
import java.time.Instant
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.roundToLong

/** Offline hikes: the list on the start page; a button and its dialog once a trek is open. */
@Composable
internal fun OfflinePart(offline: OfflineHikes, model: TrekViewModel = viewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val rows by offline.rows.collectAsStateWithLifecycle(emptyList())
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var shown by rememberSaveable { mutableStateOf(false) }
    val actions = HikeActions({ shown = false; model.open(savedSource(it)) }, offline::start, offline::cancel) { deleting = it }

    val trek = state.trek
    if (trek == null) {
        if (rows.isNotEmpty()) Column(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.offline_list), Modifier.semantics { heading() }, fontWeight = FontWeight.Bold)
            for (row in rows) HikeCard(row, actions)
        }
    } else {
        val id by produceState<String?>(null, trek) { value = offline.idOf(trek) }
        val row = rows.find { it.hike.id == id }
        AppButton(buttonText(row?.status), { shown = true }, Modifier.fillMaxWidth().padding(top = 8.dp), AppIcon.OFFLINE)
        if (shown) AppDialog(stringResource(R.string.offline_button), { shown = false }) {
            Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(12.dp)) {
                if (row != null) HikeCard(row, actions, open = true) else if (id != null) SaveHike(offline, state, trek)
                val others = rows.filter { it !== row }
                if (others.isNotEmpty()) {
                    Text(stringResource(R.string.offline_list), Modifier.semantics { heading() }, fontWeight = FontWeight.Bold)
                    for (other in others) HikeCard(other, actions)
                }
                Text(stringResource(R.string.offline_intro), color = Palette.InkSoft, style = Type.Tiny)
            }
        }
    }

    val target = rows.find { it.hike.id == deleting }?.hike
    if (target != null) AppDialog(stringResource(R.string.offline_remove_title), { deleting = null }, 416.dp) {
        Text(stringResource(R.string.offline_remove_text, target.name), Modifier.padding(vertical = 12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton(stringResource(R.string.offline_remove), { offline.delete(target.id); deleting = null })
            AppButton(stringResource(R.string.offline_keep), { deleting = null })
        }
    }
}

private class HikeActions(val open: (String) -> Unit, val resume: (String) -> Unit, val cancel: (String) -> Unit, val delete: (String) -> Unit)

@Composable
private fun buttonText(status: HikeStatus?) = when (status) {
    null -> stringResource(R.string.offline_button)
    HikeStatus.Complete -> stringResource(R.string.offline_button_saved)
    is HikeStatus.Downloading -> stringResource(R.string.offline_button_saving, rememberFormats().percent(status.ratio))
    HikeStatus.Waiting, is HikeStatus.Incomplete -> stringResource(R.string.offline_button_incomplete)
}

@Composable
private fun size(bytes: Long) = stringResource(R.string.offline_size, rememberFormats().numbers.plain(max(1L, (bytes / 1e6).roundToLong()).toDouble()))

/** The open trek is not saved yet. */
@Composable
private fun SaveHike(offline: OfflineHikes, state: TrekUiState, trek: OpenTrek) {
    val online by offline.online.collectAsStateWithLifecycle(true)
    val full by offline.full.collectAsStateWithLifecycle()
    val settings = state.settings
    val estimate by produceState<Estimate?>(null, trek, settings) { value = offline.estimate(trek.analysis, settings) }
    val known = estimate
    Text(
        if (!online) stringResource(R.string.offline_need_network)
        else if (known == null) stringResource(R.string.offline_estimating)
        else stringResource(R.string.offline_estimate, size(known.bytes)),
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
    if (online && known != null) {
        AppButton(stringResource(R.string.offline_save), { offline.save(trek, state.exposedLength, settings, known.answers) }, Modifier.fillMaxWidth(), AppIcon.OFFLINE, main = true)
    }
    if (full) Warning(stringResource(R.string.offline_storage))
}

@Composable
private fun Warning(text: String) = Text(
    text, Modifier.fillMaxWidth().panel(Palette.level(3), 2.dp).padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = Type.Small,
)

/** [open]: this hike is the one on screen. */
@Composable
private fun HikeCard(row: HikeRow, actions: HikeActions, open: Boolean = false) = Column(
    Modifier.fillMaxWidth().panel().padding(12.dp), Arrangement.spacedBy(8.dp),
) {
    val formats = rememberFormats()
    val hike = row.hike
    val day = Instant.ofEpochMilli(hike.savedAt).atZone(ZoneId.systemDefault()).toLocalDate().toString()
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(hike.name, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(stringResource(R.string.offline_figures, formats.length(hike.length), formats.length(hike.exposed)), style = Type.Small)
        // The size still grows during a download
        if (row.status !is HikeStatus.Downloading) {
            Text(stringResource(R.string.offline_day, formats.numbers.day(day), size(hike.bytes)), color = Palette.InkSoft, style = Type.Tiny)
        }
    }
    when (val status = row.status) {
        HikeStatus.Complete -> Text(stringResource(R.string.offline_complete), color = Palette.PrimaryDark, style = Type.Small, fontWeight = FontWeight.Bold)
        HikeStatus.Waiting -> Text(stringResource(R.string.offline_waiting), style = Type.Small, fontWeight = FontWeight.Bold)
        is HikeStatus.Downloading -> {
            val label = stringResource(R.string.offline_saving, formats.percent(status.ratio))
            Text(label, style = Type.Small, fontWeight = FontWeight.Bold)
            Bar(status.ratio, Palette.Primary, Modifier.semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(status.ratio.toFloat(), 0f..1f)
            })
        }
        is HikeStatus.Incomplete -> {
            Text(pluralStringResource(R.plurals.offline_missing, status.missing, status.missing), style = Type.Small, fontWeight = FontWeight.Bold)
            if (status.fault != null) Warning(stringResource(if (status.fault == SaveFault.STORAGE) R.string.offline_storage else R.string.offline_network))
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!open) AppButton(stringResource(R.string.offline_open), { actions.open(hike.id) })
        when (row.status) {
            HikeStatus.Complete -> Unit
            is HikeStatus.Incomplete -> AppButton(stringResource(R.string.offline_resume), { actions.resume(hike.id) })
            else -> AppButton(stringResource(R.string.offline_cancel), { actions.cancel(hike.id) })
        }
        AppButton(stringResource(R.string.offline_remove), { actions.delete(hike.id) })
    }
}
