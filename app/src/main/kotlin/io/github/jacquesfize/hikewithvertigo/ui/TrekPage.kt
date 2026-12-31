package io.github.jacquesfize.hikewithvertigo.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.jacquesfize.hikewithvertigo.R
import io.github.jacquesfize.hikewithvertigo.core.ScoredTrek
import io.github.jacquesfize.hikewithvertigo.core.Section
import io.github.jacquesfize.hikewithvertigo.state.MapMove
import io.github.jacquesfize.hikewithvertigo.state.OpenTrek
import io.github.jacquesfize.hikewithvertigo.state.TrekUiState
import io.github.jacquesfize.hikewithvertigo.state.TrekViewModel
import kotlinx.coroutines.launch

/** An open trek: the map takes the screen, the rest slides over it on a phone or stands beside it when there is room. */
@Composable
internal fun TrekPage(
    state: TrekUiState, trek: OpenTrek, scored: ScoredTrek, model: TrekViewModel, parts: AppParts,
    onChoose: () -> Unit, onMenu: () -> Unit, onCalculation: (Section?) -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize().background(Palette.Ground)) {
    val fullscreen = state.fullscreen
    val sheet = rememberSheetState()
    // Another hike is read from its beginning
    val scroll = rememberSaveable(trek, saver = ScrollState.Saver) { ScrollState(0) }
    val scope = rememberCoroutineScope()
    var folded by remember { mutableIntStateOf(0) }
    // The walk takes the whole screen: nothing in the details helps there
    val bare = fullscreen || parts.slots.walking?.invoke() == true
    val wide = maxWidth >= 600.dp && !bare
    // Only beside the map: on a phone held upright, the folded sheet takes little room
    var paneHidden by rememberSaveable { mutableStateOf(false) }
    val beside = wide && !paneHidden
    val sheeted = maxWidth < 600.dp && !bare
    val pane = if (beside) (maxWidth * 0.36f).coerceIn(300.dp, 400.dp) else 0.dp

    // Tried from the last one to the first.
    // Leaving must not close the hike: Android does so before version 12, or when another app opened it
    val activity = LocalActivity.current
    BackHandler { activity?.moveTaskToBack(true) }
    BackHandler(state.selected != null) { model.showWhole() }
    BackHandler(fullscreen) { model.setFullscreen(false) }
    BackHandler(sheeted && sheet.expanded) { scope.launch { sheet.move(false) } }
    if (fullscreen) HideSystemBars()
    // Progress and errors are told in the panel
    LaunchedEffect(state.loading != null, state.error) { if (state.loading != null || state.error != null) paneHidden = false }

    val direction = LocalLayoutDirection.current
    val safe = WindowInsets.safeDrawing.asPaddingValues()
    val start = safe.calculateStartPadding(direction)
    val end = safe.calculateEndPadding(direction)
    val bottom = safe.calculateBottomPadding()
    val covered = if (sheeted && folded > 0) with(LocalDensity.current) { folded.toDp() } else bottom

    // Always the first child, whatever stands around it: the 3D scene is long to build again
    MapArea(
        state, trek, scored, model, parts, PaddingValues(if (beside) 0.dp else start, safe.calculateTopPadding(), end, covered), ownCredits = !sheeted,
        fullscreen, model::setFullscreen, onMenu.takeIf { !beside }, { paneHidden = false }.takeIf { wide && paneHidden }, Modifier.fillMaxSize().padding(start = if (beside) pane + start else 0.dp),
    )

    // A place shown on the map must not stay hidden by the sheet
    val showMap: () -> Unit = { scope.launch { sheet.move(false) } }
    val detail = @Composable {
        Detail(
            state, trek, model, parts.slots, follow = beside, onChoose, { model.select(it); showMap() }, { model.visit(it); showMap() }, onCalculation,
            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 20.dp),
        )
    }
    if (sheeted) Sheet(
        sheet, scroll, bottom, { folded = it }, Modifier.padding(top = safe.calculateTopPadding(), start = start, end = end),
        above = { Credits(state.layer, trek.analysis.terrain) },
        header = {
            RouteSummary(state, trek, model::retry, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) {
                val label = stringResource(if (sheet.expanded) R.string.detail_hide else R.string.detail_show)
                RoundButton(if (sheet.expanded) AppIcon.DOWN else AppIcon.UP, label, { scope.launch { sheet.move(!sheet.expanded) } }, Modifier.offset(x = 8.dp))
            }
        },
    ) { detail() }
    if (beside) Column(
        Modifier.padding(start = start).width(pane).fillMaxHeight().background(Palette.Panel)
            .padding(top = safe.calculateTopPadding(), bottom = bottom),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Wordmark(small = true)
            Row {
                RoundButton(AppIcon.MENU, stringResource(R.string.menu_open), onMenu)
                RoundButton(AppIcon.PREVIOUS, stringResource(R.string.pane_hide), { paneHidden = true })
            }
        }
        Column(Modifier.weight(1f).verticalScroll(scroll)) {
            Box(Modifier.padding(horizontal = 16.dp)) { RouteSummary(state, trek, model::retry) }
            detail()
        }
    }
}

/** They come back for a moment with a swipe from the edge. */
@Composable
private fun HideSystemBars() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
    }
}
