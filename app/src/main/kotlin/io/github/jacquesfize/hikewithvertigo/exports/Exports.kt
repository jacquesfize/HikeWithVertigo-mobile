package io.github.jacquesfize.hikewithvertigo.exports

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.jacquesfize.hikewithvertigo.R
import io.github.jacquesfize.hikewithvertigo.core.Section
import io.github.jacquesfize.hikewithvertigo.core.WaypointText
import io.github.jacquesfize.hikewithvertigo.core.buildGpx
import io.github.jacquesfize.hikewithvertigo.data.GpxReader
import io.github.jacquesfize.hikewithvertigo.render.Overview
import io.github.jacquesfize.hikewithvertigo.state.TrekUiState
import io.github.jacquesfize.hikewithvertigo.ui.AppIcon
import io.github.jacquesfize.hikewithvertigo.ui.Formats
import io.github.jacquesfize.hikewithvertigo.ui.Palette
import io.github.jacquesfize.hikewithvertigo.ui.Separator
import io.github.jacquesfize.hikewithvertigo.ui.Touch
import io.github.jacquesfize.hikewithvertigo.ui.Type
import io.github.jacquesfize.hikewithvertigo.ui.largeText
import io.github.jacquesfize.hikewithvertigo.ui.panel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.lang.ref.WeakReference

/** The exports of the open hike, for `Slots.exports`. */
class Exports {
    /** Weak: the screen owns the map and closes it. */
    private var map = WeakReference<Overview>(null)

    /** To be called with each new view of the map. */
    fun follow(view: View) {
        map = WeakReference(view as? Overview)
    }

    /** Null when the map is absent, still loading or fails. */
    private suspend fun capture(): Bitmap? = withContext(Dispatchers.Main) { map.get()?.capture() }

    @Composable
    fun Buttons(state: TrekUiState) {
        val trek = state.trek ?: return
        val scored = state.scored ?: return
        // The one of the activity: its texts follow the language chosen for the app
        val context = LocalContext.current
        val model: ExportsModel = viewModel(factory = viewModelFactory {
            initializer { ExportsModel(ExportFiles(exportsFolder(context)), createSavedStateHandle()) }
        })
        val exports by model.state.collectAsStateWithLifecycle()
        HandOver(exports.ready, model)

        val start = { kind: ExportKind, share: Boolean ->
            val subject = Subject(trek, scored, state.settings, state.layer, state.exposedLength, state.exposedShare)
            model.start(kind, share, trek.name) { write(context, kind, subject, it) }
        }
        Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
            Separator()
            val title = stringResource(R.string.exports_title)
            val group = Modifier.fillMaxWidth().padding(top = 14.dp).semantics {
                contentDescription = title
                isTraversalGroup = true
            }
            if (largeText()) Column(group, Arrangement.spacedBy(8.dp)) {
                for (e in Entry.entries) ExportButton(e, !exports.busy, start, Modifier.fillMaxWidth())
            } else Row(group, Arrangement.spacedBy(8.dp)) {
                for (e in Entry.entries) ExportButton(e, !exports.busy, start, Modifier.weight(1f))
            }
            Progress(exports)
        }
    }

    /** False when the report had to do without the map. */
    private suspend fun write(context: Context, kind: ExportKind, subject: Subject, out: OutputStream): Boolean {
        when (kind) {
            ExportKind.GPX -> {
                val formats = Formats(context.resources)
                val text = object : WaypointText {
                    override fun name(section: Section, index: Int) =
                        context.getString(R.string.exports_waypoint, index + 1, formats.level(section.level))
                    override fun description(section: Section) = section.reasons.joinToString(". ") { formats.reason(it, section) }
                }
                val original = withContext(Dispatchers.Default) { GpxReader.parse(subject.trek.gpx.inputStream()) }
                out.write(buildGpx(subject.trek.analysis, original, subject.scored.sections, subject.trek.name, text).encodeToByteArray())
            }
            ExportKind.REPORT -> {
                val map = capture()
                writeReport(context, subject, map, out)
                return map != null
            }
            ExportKind.IMAGE -> writePicture(context, subject, capture() ?: throw NoMapException(), out)
        }
        return true
    }
}

private fun exportsFolder(context: Context) = File(context.cacheDir, "exports")

private enum class Entry(val kind: ExportKind, val icon: AppIcon, @param:StringRes val label: Int, @param:StringRes val full: Int) {
    GPX(ExportKind.GPX, AppIcon.GPX, R.string.exports_gpx_short, R.string.exports_gpx),
    REPORT(ExportKind.REPORT, AppIcon.PRINT, R.string.exports_report_short, R.string.exports_report),
    IMAGE(ExportKind.IMAGE, AppIcon.IMAGE, R.string.exports_image_short, R.string.exports_image),
}

/** Opens the system file picker or the share sheet once a file is ready. */
@Composable
private fun HandOver(ready: Ready?, model: ExportsModel) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(CreateExport) { uri ->
        model.save(uri?.let { { context.contentResolver.openOutputStream(it, "wt") } })
    }
    LaunchedEffect(ready) {
        if (ready == null) return@LaunchedEffect
        try {
            if (ready.share) context.startActivity(shareSheet(context, ready)) else picker.launch(ready)
            model.handed(ready)
        } catch (_: ActivityNotFoundException) {
            model.refused(ready)
        }
    }
}

private object CreateExport : ActivityResultContract<Ready, Uri?>() {
    override fun createIntent(context: Context, input: Ready): Intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
        .addCategory(Intent.CATEGORY_OPENABLE).setType(input.kind.type).putExtra(Intent.EXTRA_TITLE, input.file.name)
    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = intent?.data
}

/** The app the person chooses may read this file only. */
private fun shareSheet(context: Context, ready: Ready): Intent {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.exports", ready.file)
    val send = Intent(Intent.ACTION_SEND).setType(ready.kind.type).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(ready.file.name, uri)
    return Intent.createChooser(send, null)
}

/** The name under its icon, as in the web app: three of them fit in the narrow column. */
@Composable
private fun ExportButton(entry: Entry, enabled: Boolean, onStart: (ExportKind, Boolean) -> Unit, modifier: Modifier) = Box(modifier) {
    var open by remember { mutableStateOf(false) }
    val full = stringResource(entry.full)
    Column(
        Modifier.fillMaxWidth().panel().clickable(enabled, role = Role.DropdownList) { open = true }.heightIn(min = Touch)
            .padding(horizontal = 4.dp, vertical = 8.dp).alpha(if (enabled) 1f else 0.4f),
        Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally,
    ) {
        AppIcon(entry.icon)
        Text(stringResource(entry.label), Modifier.clearAndSetSemantics { contentDescription = full }, style = Type.Small, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
    DropdownMenu(
        open, { open = false }, Modifier.widthIn(min = 180.dp, max = 280.dp), containerColor = Palette.Panel, shadowElevation = 0.dp,
        border = BorderStroke(1.dp, Palette.Ink),
    ) {
        Text(full, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = Type.Small, fontWeight = FontWeight.Bold)
        for (share in listOf(false, true)) DropdownMenuItem(
            {
                Column(Modifier.padding(vertical = 6.dp)) {
                    Text(stringResource(if (share) R.string.exports_share else R.string.exports_save), style = Type.Body, fontWeight = FontWeight.SemiBold)
                    if (share) Text(stringResource(R.string.exports_share_hint), color = Palette.InkSoft, style = Type.Tiny)
                }
            },
            { open = false; onStart(entry.kind, share) },
        )
    }
}

@Composable
private fun Progress(state: ExportsState) {
    val work = state.work
    val notes = listOfNotNull(state.message, R.string.exports_without_map.takeIf { state.withoutMap })
    if (work == null && notes.isEmpty()) return
    // Last on the page: without this, the words would appear below the edge of the screen
    val place = remember { BringIntoViewRequester() }
    LaunchedEffect(state) {
        // The page only grows with the next drawing
        withFrameNanos {}
        withFrameNanos {}
        place.bringIntoView()
    }
    Column(Modifier.bringIntoViewRequester(place)) {
        if (work != null) Row(
            Modifier.padding(top = 10.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(Modifier.size(18.dp), Palette.PrimaryDark, 2.5.dp)
            Text(stringResource(work), style = Type.Small)
        }
        for (note in notes) Text(
            stringResource(note),
            Modifier.padding(top = 10.dp).semantics { liveRegion = if (state.failed) LiveRegionMode.Assertive else LiveRegionMode.Polite }, style = Type.Small,
        )
    }
}
