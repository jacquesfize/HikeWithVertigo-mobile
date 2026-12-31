package io.github.jacquesfize.hikewithvertigo.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.jacquesfize.hikewithvertigo.state.TrekSource
import io.github.jacquesfize.hikewithvertigo.state.TrekUiState
import io.github.jacquesfize.hikewithvertigo.state.TrekViewModel

/** The calculation dialog, when it is about the whole trail and not a section. */
private const val WHOLE = "whole"

@Composable
fun HikeApp(model: TrekViewModel, parts: AppParts) = AppTheme {
    val state by model.state.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(OpenDocument()) { uri -> if (uri != null) model.open(TrekSource.Document(uri.toString())) }
    // Many apps give GPX files a wrong type: a filter would hide them
    val choose = {
        try {
            picker.launch(arrayOf("*/*"))
        } catch (_: ActivityNotFoundException) {
            // A few devices have no file picker at all
        }
    }
    var menu by rememberSaveable { mutableStateOf(false) }
    var levels by rememberSaveable { mutableStateOf(false) }
    var calculation by rememberSaveable { mutableStateOf<String?>(null) }

    Box(Modifier.fillMaxSize()) {
        val trek = state.trek
        val scored = state.scored
        if (trek == null || scored == null) StartPage(state, parts.slots, choose, { model.open(TrekSource.Example) }, model::retry, { menu = true })
        else {
            TrekPage(state, trek, scored, model, parts, choose, { menu = true }, { calculation = it?.id ?: WHOLE })
            val section = state.sections.find { it.id == calculation }
            if (calculation == WHOLE || section != null) CalculationDialog(trek, scored, state.settings, model.explainer, section) { calculation = null }
        }
        Announcement(state)
    }
    if (menu) Menu({ levels = true }, model::showNews, parts.slots.updateRows) { menu = false }
    // Above the menu, which opens them
    if (levels) LevelsDialog { levels = false }
    parts.slots.updateDialog?.invoke()
    state.news?.let { NewsDialog(it, model::closeNews) }
}

/** Read aloud by screen readers when it changes; nothing to see. */
@Composable
private fun Announcement(state: TrekUiState) {
    val loading = state.loading
    val words = when {
        loading != null -> stepName(loading)
        state.scored != null && state.error == null -> rememberFormats().ready(state.sections.size)
        else -> return
    }
    Box(Modifier.size(1.dp).semantics {
        liveRegion = LiveRegionMode.Polite
        contentDescription = words
    })
}
