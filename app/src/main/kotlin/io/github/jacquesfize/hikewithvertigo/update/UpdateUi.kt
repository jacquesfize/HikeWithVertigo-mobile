package io.github.jacquesfize.hikewithvertigo.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.jacquesfize.hikewithvertigo.R
import io.github.jacquesfize.hikewithvertigo.ui.AppButton
import io.github.jacquesfize.hikewithvertigo.ui.AppDialog
import io.github.jacquesfize.hikewithvertigo.ui.LinkRow
import io.github.jacquesfize.hikewithvertigo.ui.Palette
import io.github.jacquesfize.hikewithvertigo.ui.SwitchRow
import io.github.jacquesfize.hikewithvertigo.ui.Type
import kotlinx.coroutines.flow.StateFlow
import java.io.File

@Composable
internal fun UpdateRows(updates: Updates) {
    val state by updates.state.collectAsStateWithLifecycle()
    LinkRow(stringResource(R.string.update_check), updates::open)
    SwitchRow(stringResource(R.string.update_daily), state.daily, updates::setDaily)
}

/** [hike] is null while no hike is under way. */
@Composable
internal fun UpdateDialog(updates: Updates, hike: StateFlow<Any?>) {
    val state by updates.state.collectAsStateWithLifecycle()
    val hiking = hike.collectAsStateWithLifecycle().value != null
    val context = LocalContext.current
    val step = state.step
    val install = { ready: UpdateStep.Ready -> updates.handed(ready, openInstaller(context, ready.file)) }

    LaunchedEffect(Unit) { updates.onOpen() }
    if (!state.shown) return
    LaunchedEffect(step, hiking) { if (step is UpdateStep.Ready && !step.handed && !hiking) install(step) }

    AppDialog(stringResource(R.string.update_title), updates::close, 416.dp) {
        Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(12.dp)) {
            val busy = step == UpdateStep.Checking || step is UpdateStep.Downloading
            Row(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), Palette.PrimaryDark, 2.5.dp)
                Text(words(step))
            }
            if (step is UpdateStep.Available || step is UpdateStep.Ready) {
                if (hiking) Text(stringResource(R.string.update_hiking), style = Type.Small)
                else Text(stringResource(R.string.update_keeps), color = Palette.InkSoft, style = Type.Small)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (step) {
                    is UpdateStep.Available -> {
                        if (!hiking) AppButton(stringResource(R.string.update_start), { updates.download(step.version) }, main = true)
                        AppButton(stringResource(R.string.update_later), updates::close)
                    }
                    is UpdateStep.Ready -> if (!hiking) AppButton(stringResource(R.string.update_install), { install(step) }, main = true)
                    is UpdateStep.Failed -> AppButton(stringResource(R.string.scene_retry), updates::retry)
                    else -> Unit
                }
            }
        }
    }
}

@Composable
private fun words(step: UpdateStep) = when (step) {
    UpdateStep.Idle, UpdateStep.Checking -> stringResource(R.string.update_checking)
    UpdateStep.UpToDate -> stringResource(R.string.update_none)
    is UpdateStep.Available -> stringResource(R.string.update_available, step.version.name)
    is UpdateStep.Downloading -> stringResource(R.string.update_downloading, step.version.name)
    is UpdateStep.Ready -> stringResource(R.string.update_ready, step.version.name)
    is UpdateStep.Failed -> stringResource(if (step.version == null) R.string.update_check_failed else R.string.update_failed)
}

/**
 * Android asks the person to confirm, and the first time to let this app install others. It refuses an APK
 * signed with another key. False when the phone has no installer, or has cleared the file.
 */
private fun openInstaller(context: Context, file: File): Boolean = file.exists() && try {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.exports", file)
    context.startActivity(
        Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
    )
    true
} catch (_: ActivityNotFoundException) {
    false
}
