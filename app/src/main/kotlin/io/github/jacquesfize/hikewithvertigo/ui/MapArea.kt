package io.github.jacquesfize.hikewithvertigo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.jacquesfize.hikewithvertigo.R
import io.github.jacquesfize.hikewithvertigo.core.LabelArea
import io.github.jacquesfize.hikewithvertigo.core.LabelBox
import io.github.jacquesfize.hikewithvertigo.core.MapLayer
import io.github.jacquesfize.hikewithvertigo.core.ScoredTrek
import io.github.jacquesfize.hikewithvertigo.core.Spot
import io.github.jacquesfize.hikewithvertigo.core.TerrainSource
import io.github.jacquesfize.hikewithvertigo.render.Overview
import io.github.jacquesfize.hikewithvertigo.render.OverviewListener
import io.github.jacquesfize.hikewithvertigo.render.SceneError
import io.github.jacquesfize.hikewithvertigo.state.MapMove
import io.github.jacquesfize.hikewithvertigo.state.OpenTrek
import io.github.jacquesfize.hikewithvertigo.state.TrekUiState
import io.github.jacquesfize.hikewithvertigo.state.TrekViewModel

private val Margin = 10.dp
/** Between two buttons of the map. */
private val Gap = 6.dp

/** What one press of a zoom button does. */
private const val ZOOM = 1.6

/** Who must be named on a 3D view, map first, then terrain when it comes from elsewhere. */
@Composable
internal fun Credits(layer: MapLayer, terrain: TerrainSource, modifier: Modifier = Modifier) {
    val ign = stringResource(R.string.credit_ign) to "https://geoservices.ign.fr/"
    val osm = stringResource(R.string.credit_osm) to "https://www.openstreetmap.org/copyright"
    val relief = stringResource(R.string.credit_relief_ign) to ign.second
    val list = if (layer != MapLayer.OSM) listOf(ign) else if (terrain == TerrainSource.TERRARIUM) listOf(osm) else listOf(osm, relief)
    Text(
        buildAnnotatedString {
            list.forEachIndexed { i, (name, address) ->
                if (i > 0) append(", ")
                withLink(LinkAnnotation.Url(address, TextLinkStyles(SpanStyle(color = Palette.Ink)))) { append(name) }
            }
        },
        modifier.background(Palette.Panel, RoundedCornerShape(topStart = 5.dp)).padding(start = 10.dp, end = 12.dp, top = 3.dp, bottom = 3.dp),
        style = Type.Tiny,
    )
}

/**
 * The 3D map and what lies over it: labels, buttons, profile.
 * [safe] keeps the controls clear of the system bars and of the sheet; the map itself goes under them.
 * [ownCredits] is false when the sheet carries them. [onDetails] brings back the panel beside the map when it is hidden.
 */
@Composable
internal fun MapArea(
    state: TrekUiState, trek: OpenTrek, scored: ScoredTrek, model: TrekViewModel, parts: AppParts, safe: PaddingValues, ownCredits: Boolean,
    fullscreen: Boolean, onFullscreen: (Boolean) -> Unit, onMenu: (() -> Unit)?, onDetails: (() -> Unit)?, modifier: Modifier = Modifier,
) = BoxWithConstraints(modifier) {
    var spots by remember { mutableStateOf(MapSpots()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<SceneError?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    // Read only while drawing: it changes with every move of the fingers
    val north = remember { mutableFloatStateOf(0f) }
    var overview by remember { mutableStateOf<Overview?>(null) }
    val title = stringResource(R.string.map_title)

    AndroidView(
        factory = { context ->
            parts.overview(context).also { view ->
                // On the view itself: screen readers get the view, never what Compose would say of the place it takes
                view.contentDescription = title
                val map = view as Overview
                map.listener = object : OverviewListener {
                    override fun onSelect(sectionId: String) = model.select(sectionId)
                    override fun onTapBeside() = model.unselect()
                    override fun onSpots(spots: List<Spot>, trail: FloatArray) { spots(MapSpots(spots, trail)) }
                    override fun onNorth(degrees: Float) { north.floatValue = degrees }
                    override fun onLoading(loading: Boolean) { loading(loading) }
                    override fun onError(error: SceneError) { error(error) }
                    override fun onFollowEnd() { parts.slots.here?.onFollowEnd() }
                    private fun spots(value: MapSpots) { spots = value }
                    private fun loading(value: Boolean) { loading = value }
                    private fun error(value: SceneError) { error = value }
                }
                overview = map
            }
        },
        modifier = Modifier.fillMaxSize(),
        onRelease = { view ->
            (view as Overview).listener = null
            overview = null
            (view as? AutoCloseable)?.close()
        },
    )
    Follow(overview, state, trek, scored, model, attempt)
    LaunchedEffect(overview, trek) { parts.slots.here?.onMap?.collect { overview?.setHere(it.here, it.follow) } }

    // Panels lying over the map: the view is centred in what they leave free
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val left = safe.calculateLeftPadding(direction) + Margin
    val right = safe.calculateRightPadding(direction) + Margin
    val top = safe.calculateTopPadding() + Margin
    var bar by remember { mutableStateOf(IntSize.Zero) }
    var tools by remember { mutableStateOf(IntSize.Zero) }
    var foot by remember { mutableStateOf(IntSize.Zero) }
    val covered = with(density) { top + bar.height.toDp() to safe.calculateBottomPadding() + foot.height.toDp() }
    val beside = with(density) { right.roundToPx() } + tools.width
    // Bottom left, where the thumb reaches and no other button stands
    val room = maxHeight - covered.first - covered.second
    // A narrow phone also needs room above them for the label of the chosen section
    val needed = (Touch + Gap) * 4 + Gap + if (maxWidth < 400.dp) 120.dp else 0.dp
    val columns = if (room < needed) 2 else 1
    val steer = DpSize((Touch + Gap) * columns - Gap, (Touch + Gap) * (4 / columns) - Gap)
    val steerTop = maxHeight - covered.second - Gap - steer.height
    LaunchedEffect(overview, covered, beside, left, steer) {
        with(density) { overview?.setInsets(covered.first.roundToPx(), covered.second.roundToPx(), beside, (left + steer.width).roundToPx()) }
    }
    val area = with(density) {
        val corner = tools.width.toDp().value to tools.height.toDp().value
        LabelArea(
            (left - 2.dp).value.toDouble(), covered.first.value + 6.0, (maxWidth - right + 2.dp).value.toDouble(), (maxHeight - covered.second).value - 6.0,
            listOf(
                LabelBox((maxWidth - right).value - corner.first.toDouble(), top.value.toDouble(), corner.first.toDouble(), corner.second.toDouble()),
                LabelBox(left.value.toDouble(), steerTop.value.toDouble(), steer.width.value.toDouble(), steer.height.value.toDouble()),
            ),
        )
    }
    SpotLabels(
        { spots }, state.sections, state.selected, { trek.analysis.samples[it.peak].ele }, area, model::select, model::unselect, model::visit, parts.slots.walkButton,
    )

    Steering(overview, state.flat, model::setFlat, { north.floatValue }, columns, Modifier.offset(left, steerTop))

    Row(Modifier.fillMaxWidth().padding(start = left, end = right, top = top), Arrangement.spacedBy(8.dp)) {
        // Where the panel was. The menu comes with it: a phone held sideways has no room for one more button on the right
        if (onDetails != null) {
            RoundButton(AppIcon.NEXT, stringResource(R.string.pane_show), onDetails, Modifier.panel())
            if (onMenu != null) RoundButton(AppIcon.MENU, stringResource(R.string.menu_open), onMenu, Modifier.panel())
        }
        // Before the buttons in the reading order
        MapBar(state, model, Modifier.weight(1f).onSizeChanged { bar = it })
        // The button that comes and goes is last, so that the others never move
        Column(Modifier.onSizeChanged { tools = it }, Arrangement.spacedBy(Gap)) {
            if (onMenu != null && onDetails == null && !fullscreen) RoundButton(AppIcon.MENU, stringResource(R.string.menu_open), onMenu, Modifier.panel())
            RoundButton(
                if (fullscreen) AppIcon.FULLSCREEN_EXIT else AppIcon.FULLSCREEN,
                stringResource(if (fullscreen) R.string.map_leave_fullscreen else R.string.map_fullscreen), { onFullscreen(!fullscreen) }, Modifier.panel(),
            )
            parts.slots.position?.invoke()
            if (state.move != null && state.move !is MapMove.Whole) RoundButton(AppIcon.WHOLE, stringResource(R.string.map_whole), model::showWhole, Modifier.panel())
        }
    }

    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = safe.calculateBottomPadding()).onSizeChanged { foot = it }) {
        // On a phone held sideways it would cover the last button of the map
        val end = if (this@BoxWithConstraints.maxHeight < 480.dp) with(density) { beside.toDp() } + 6.dp else right
        Box(Modifier.padding(start = left, end = end)) { parts.slots.positionBar?.invoke(trek, scored, state.adjusted) }
        ProfilePanel(state, trek, scored, model, parts.slots.here, this@BoxWithConstraints.maxHeight, Modifier.padding(start = left, end = right, bottom = 6.dp))
        if (ownCredits) Credits(state.layer, trek.analysis.terrain, Modifier.align(Alignment.End))
    }

    val problem = error
    if (problem != null) SceneMessage(problem, { error = null }, Modifier.align(Alignment.Center)) {
        error = null
        attempt++
    } else if (loading) Text(
        stringResource(R.string.map_loading),
        Modifier.align(Alignment.Center).panel().padding(horizontal = 20.dp, vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite },
        fontWeight = FontWeight.SemiBold,
    )
    parts.slots.overMap?.invoke(this, safe, ownCredits)
}

/** Passes each change on to the map. The effects run in this order when the map is new. */
@Composable
private fun Follow(map: Overview?, state: TrekUiState, trek: OpenTrek, scored: ScoredTrek, model: TrekViewModel, attempt: Int) {
    val levels by rememberUpdatedState(scored)
    LaunchedEffect(map, state.layer, attempt) { map?.setLayer(state.layer) }
    LaunchedEffect(map, state.contours) { map?.setContours(state.contours) }
    LaunchedEffect(map, state.plants) { map?.setPlants(state.plants) }
    LaunchedEffect(map, state.flat) { map?.setFlat(state.flat) }
    LaunchedEffect(map, trek, attempt) { map?.setTrek(trek.analysis, levels) }
    LaunchedEffect(map, scored) { map?.setLevels(scored) }
    LaunchedEffect(map, trek, state.move, attempt) {
        when (val move = state.move) {
            null -> Unit
            is MapMove.ToSection -> map?.select(move.section)
            is MapMove.ToSamples -> map?.visit(move.from, move.to)
            is MapMove.Whole -> map?.select(null)
            is MapMove.Stay -> map?.unselect()
        }
    }
    LaunchedEffect(map) { model.hovered.collect { map?.hover(it) } }
}

/** Moves the view with one finger, for those who do not know the gestures or cannot make them. */
@Composable
private fun Steering(map: Overview?, flat: Boolean, onFlat: (Boolean) -> Unit, north: () -> Float, columns: Int, modifier: Modifier) =
    Column(modifier, Arrangement.spacedBy(Gap)) {
        val buttons = listOf<@Composable () -> Unit>(
            { CompassButton(stringResource(R.string.map_north), north) { map?.faceNorth() } },
            // Names the view it leads to
            { WordButton(if (flat) "3D" else "2D", stringResource(if (flat) R.string.map_slanted else R.string.map_flat)) { onFlat(!flat) } },
            { RoundButton(AppIcon.PLUS, stringResource(R.string.map_zoom_in), { map?.zoom(ZOOM) }, Modifier.panel()) },
            { RoundButton(AppIcon.MINUS, stringResource(R.string.map_zoom_out), { map?.zoom(1 / ZOOM) }, Modifier.panel()) },
        )
        for (line in buttons.chunked(columns)) Row(horizontalArrangement = Arrangement.spacedBy(Gap)) { for (button in line) button() }
    }

/** Base map and steps from one section to the next. */
@Composable
private fun MapBar(state: TrekUiState, model: TrekViewModel, modifier: Modifier) =
    FlowRow(modifier, Arrangement.spacedBy(8.dp), Arrangement.spacedBy(6.dp)) {
        val layers = listOf(
            Option(MapLayer.IGN, stringResource(R.string.layer_ign)), Option(MapLayer.PHOTO, stringResource(R.string.layer_photo)),
            Option(MapLayer.OSM, stringResource(R.string.layer_osm)),
        )
        LayersButton(layers, state.layer, model::setLayer, state.contours, model::setContours, state.plants, model::setPlants)

        val count = state.sections.size
        val formats = rememberFormats()
        val changed = stringResource(R.string.settings_changed_short).takeIf { state.adjusted }
        if (count == 0) {
            // Nothing found, maybe only because of a slider moved long ago
            if (changed != null) Box(Modifier.panel().heightIn(min = Touch).padding(horizontal = 12.dp), Alignment.Center) {
                SectionCount(formats.sectionCount(0), changed)
            }
            return@FlowRow
        }
        // A lone section can be reached from here too, as long as it is not the one shown
        val steps = count > 1 || state.selected == null
        Row(Modifier.panel(), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(AppIcon.PREVIOUS, stringResource(R.string.passage_previous), { model.selectNext(-1) }, enabled = steps)
            val whole = formats.sectionCount(count)
            Box(Modifier.weight(1f, fill = false), Alignment.Center) {
                // As wide as the longest words it may hold: the next button must stay under the finger that presses it again
                for (words in listOf(whole, stringResource(R.string.passage_current, count, count))) {
                    SectionCount(words, changed, Modifier.alpha(0f).clearAndSetSemantics {})
                }
                SectionCount(
                    state.selected?.let { stringResource(R.string.passage_current, state.sections.indexOf(it) + 1, count) } ?: whole, changed,
                    Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                )
            }
            RoundButton(AppIcon.NEXT, stringResource(R.string.passage_next), { model.selectNext(1) }, enabled = steps)
        }
    }

/** [changed] tells that the criteria no longer follow the preset: fewer sections may then be found. */
@Composable
private fun SectionCount(words: String, changed: String?, modifier: Modifier = Modifier) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    Text(words, textAlign = TextAlign.Center, style = Type.Small, fontWeight = FontWeight.Bold)
    if (changed != null) Text(changed, textAlign = TextAlign.Center, style = Type.Tiny)
}

@Composable
private fun ProfilePanel(state: TrekUiState, trek: OpenTrek, scored: ScoredTrek, model: TrekViewModel, here: ShownHere?, room: Dp, modifier: Modifier) =
    Column(modifier.fillMaxWidth().panel().padding(start = 8.dp, end = 4.dp, bottom = 4.dp)) {
        // A small phone, or one held sideways, has no room for the map, its buttons and the profile, nor has very large text: it starts folded there
        val tight = room < 700.dp || largeText()
        var shown by rememberSaveable(tight) { mutableStateOf(!tight) }
        val formats = rememberFormats()
        val legend = stringResource(R.string.map_legend)
        Row(verticalAlignment = Alignment.CenterVertically) {
            FlowRow(Modifier.weight(1f).padding(vertical = 4.dp).semantics { contentDescription = legend }, Arrangement.spacedBy(10.dp)) {
                for (level in 4 downTo 1) Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    LevelMark(level)
                    Text(formats.level(level), style = Type.Tiny, fontWeight = FontWeight.SemiBold)
                }
            }
            RoundButton(if (shown) AppIcon.DOWN else AppIcon.UP, stringResource(if (shown) R.string.map_hide_profile else R.string.map_show_profile), { shown = !shown })
        }
        if (shown) ElevationProfile(
            trek, scored, state.selected?.id, model.hovered, model::hover, model::select, { model.visit(it) },
            Modifier.fillMaxWidth().padding(end = 4.dp).height(if (room >= 900.dp) 150.dp else 118.dp), here,
        )
    }

@Composable
internal fun SceneMessage(error: SceneError, onDismiss: () -> Unit, modifier: Modifier, onRetry: () -> Unit) = Column(
    modifier.padding(16.dp).widthIn(max = 352.dp).panel().padding(start = 16.dp, bottom = 16.dp),
) {
    Row {
        Text(
            stringResource(
                when (error) {
                    SceneError.TERRAIN -> R.string.scene_terrain
                    SceneError.TILES -> R.string.scene_tiles
                    SceneError.GRAPHICS -> R.string.scene_graphics
                },
            ),
            Modifier.weight(1f).padding(top = 16.dp).semantics { liveRegion = LiveRegionMode.Assertive },
        )
        RoundButton(AppIcon.CLOSE, stringResource(R.string.scene_dismiss), onDismiss)
    }
    if (error != SceneError.GRAPHICS) AppButton(stringResource(R.string.scene_retry), onRetry, Modifier.padding(top = 12.dp), main = true)
}
