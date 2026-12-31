package io.github.jacquesfize.hikewithvertigo.ui

import android.content.Context
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ViewCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.jacquesfize.hikewithvertigo.R
import io.github.jacquesfize.hikewithvertigo.core.MapLayer
import io.github.jacquesfize.hikewithvertigo.core.ScoredTrek
import io.github.jacquesfize.hikewithvertigo.core.Section
import io.github.jacquesfize.hikewithvertigo.render.EquipmentTip
import io.github.jacquesfize.hikewithvertigo.render.SceneError
import io.github.jacquesfize.hikewithvertigo.render.Walk
import io.github.jacquesfize.hikewithvertigo.render.WalkListener
import io.github.jacquesfize.hikewithvertigo.state.OpenTrek
import io.github.jacquesfize.hikewithvertigo.state.TrekViewModel
import io.github.jacquesfize.hikewithvertigo.state.WalkViewModel
import io.github.jacquesfize.hikewithvertigo.state.WalkViewModel.Phase
import kotlin.math.roundToInt

private val Margin = 10.dp
/** From the middle of an icon to its name. */
private val TipGap = 18.dp

/** The eye-level view, for the places kept on the map. [view] must also be a `Walk`. */
fun walkSlots(view: (Context) -> View) = Slots(
    walkButton = { WalkButton(it) },
    overMap = { safe, ownCredits -> WalkLayer(view, safe, ownCredits) },
    walking = {
        val state by trekModel().state.collectAsStateWithLifecycle()
        val walk = walkModel()
        walk.phase == Phase.OPEN && state.loading == null && walk.isFor(state.trek, state.selected)
    },
)

/** The one made by the activity: the places on the map are not given the state of the app. */
@Composable
private fun trekModel() = viewModel<TrekViewModel>()
@Composable
private fun walkModel() = viewModel { WalkViewModel() }

/** Inside the label of the chosen section. */
@Composable
private fun WalkButton(section: Section) {
    val treks = trekModel()
    val walk = walkModel()
    Box(
        Modifier.size(Touch).clip(Corners).background(Palette.Primary)
            .clickable(role = Role.Button) { treks.state.value.trek?.let { walk.open(it, section) } },
        contentAlignment = Alignment.Center,
    ) { AppIcon(AppIcon.WALK, tint = Color.White) }
}

@Composable
private fun BoxScope.WalkLayer(view: (Context) -> View, safe: PaddingValues, ownCredits: Boolean) {
    val treks = trekModel()
    val state by treks.state.collectAsStateWithLifecycle()
    val walk = walkModel()
    val trek = state.trek ?: return
    val scored = state.scored ?: return
    val section = state.selected
    // Another hike being computed needs the memory, and would end the walk anyway
    if (state.loading != null || !walk.isFor(trek, section)) {
        LaunchedEffect(walk.phase) { walk.close() }
        // Labels are hidden from screen readers, and the button with them: this one is for them only
        val label = section?.let { stringResource(R.string.walk_open, state.sections.indexOf(it) + 1) } ?: return
        Box(Modifier.align(Alignment.Center).size(Touch).semantics {
            role = Role.Button
            contentDescription = label
            onClick { walk.open(trek, section); true }
        })
        return
    }
    BackHandler { walk.close() }
    if (walk.phase == Phase.ASKING) Notice(walk, Modifier.align(Alignment.Center).padding(safe))
    else WalkScreen(view, trek, scored, section!!, state.sections, state.layer, state.plants, treks::setPlants, walk, safe, ownCredits)
}

/** This view may upset the very people the app is for: it says so first. */
@Composable
private fun Notice(walk: WalkViewModel, modifier: Modifier) = Column(
    modifier.padding(12.dp).widthIn(max = 384.dp).panel()
        // Touches between the buttons must not move the map
        .pointerInput(Unit) { detectTapGestures {} }.verticalScroll(rememberScrollState()).padding(20.dp),
) {
    Text(stringResource(R.string.walk_notice_title), Modifier.semantics { heading() }, fontWeight = FontWeight.Bold)
    Text(stringResource(R.string.walk_notice_text), Modifier.padding(top = 4.dp, bottom = 16.dp), style = Type.Small)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        AppButton(stringResource(R.string.walk_notice_start), walk::start, icon = AppIcon.WALK, main = true)
        LinkButton(stringResource(R.string.walk_notice_stay), walk::close)
    }
}

/** The chosen section seen while walking on it. Lies over the map, which waits underneath. */
@Composable
private fun WalkScreen(
    create: (Context) -> View, trek: OpenTrek, scored: ScoredTrek, section: Section, sections: List<Section>, layer: MapLayer,
    plants: Boolean, onPlants: (Boolean) -> Unit,
    walk: WalkViewModel, safe: PaddingValues, ownCredits: Boolean,
) = BoxWithConstraints(Modifier.fillMaxSize().background(Palette.Ground)) {
    var scene by remember { mutableStateOf<Walk?>(null) }
    var playing by remember { mutableStateOf(false) }
    var atEnd by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<SceneError?>(null) }
    var tip by remember { mutableStateOf<EquipmentTip?>(null) }
    val title = stringResource(R.string.walk_title)
    val steps = listOf(1 to stringResource(R.string.walk_forward), -1 to stringResource(R.string.walk_backward))

    AndroidView(
        factory = { context ->
            create(context).also { view ->
                (view as Walk).listener = object : WalkListener {
                    override fun onWalk(dist: Double, playing: Boolean, atEnd: Boolean) { walked(dist, playing, atEnd) }
                    override fun onEquipment(tip: EquipmentTip?) { named(tip) }
                    override fun onLoading(loading: Boolean) { loads(loading) }
                    override fun onError(error: SceneError) { fails(error) }
                    private fun walked(d: Double, p: Boolean, e: Boolean) { walk.dist = d; playing = p; atEnd = e }
                    private fun named(value: EquipmentTip?) { tip = value }
                    private fun loads(value: Boolean) { loading = value }
                    private fun fails(value: SceneError) { error = value }
                }
                scene = view
                // On the view itself: screen readers get the view, never what Compose would say of the place it takes.
                // The arrows are drawn in the scene, so they need their own way to make a few steps.
                view.contentDescription = title
                for ((way, label) in steps) ViewCompat.addAccessibilityAction(view, label) { _, _ ->
                    error = null
                    view.move(way)
                    view.move(0)
                    true
                }
            }
        },
        modifier = Modifier.fillMaxSize(),
        onRelease = { view ->
            (view as Walk).listener = null
            scene = null
        },
    )
    val bottom = with(LocalDensity.current) { safe.calculateBottomPadding().roundToPx() }
    LaunchedEffect(scene, bottom) { scene?.setInsets(bottom) }
    LaunchedEffect(scene, layer) { scene?.setLayer(layer) }
    LaunchedEffect(scene, plants) { scene?.setPlants(plants) }
    LaunchedEffect(scene, scored) {
        // A screen built again goes on from the same place
        val from = (walk.dist ?: section.startDist).coerceIn(section.startDist, section.endDist)
        scene?.show(trek.analysis, scored, section, from)
    }

    tip?.let { Tip(it, constraints.maxWidth) }
    Column(Modifier.fillMaxSize().padding(safe)) {
        Row(Modifier.fillMaxWidth().padding(Margin), Arrangement.SpaceBetween) {
            AppButton(stringResource(R.string.walk_back), walk::close, icon = AppIcon.PREVIOUS)
            PlantsButton(plants, onPlants)
        }
        Box(Modifier.weight(1f))
        Controls({ scene }, walk, section, sections, { playing }, { atEnd }, Modifier.padding(start = Margin, end = Margin, bottom = 6.dp))
        if (ownCredits) Credits(layer, trek.analysis.terrain, Modifier.align(Alignment.End))
    }

    val problem = error
    if (problem != null) SceneMessage(problem, { error = null }, Modifier.align(Alignment.Center).padding(safe)) {
        error = null
        scene?.retry()
    } else if (loading) Text(
        stringResource(R.string.map_loading),
        Modifier.align(Alignment.Center).panel().padding(horizontal = 20.dp, vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite },
        fontWeight = FontWeight.SemiBold,
    )
}

/** The scenery may hide the drop, or make it easier to bear: the person chooses on the spot. */
@Composable
private fun PlantsButton(shown: Boolean, onShown: (Boolean) -> Unit) {
    val name = stringResource(R.string.map_plants)
    Box(
        Modifier.panel(if (shown) Palette.PrimaryDark else Palette.Line, if (shown) 2.dp else 1.dp).size(Touch).toggleable(shown, role = Role.Switch, onValueChange = onShown)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) { AppIcon(AppIcon.PLANTS, tint = if (shown) Palette.PrimaryDark else Palette.InkSoft) }
}

/** Play button, and the place in the chosen section. Reads the place itself, so that only this part changes at each step. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Controls(
    scene: () -> Walk?, walk: WalkViewModel, section: Section, sections: List<Section>, playing: () -> Boolean, atEnd: () -> Boolean, modifier: Modifier,
) = BoxWithConstraints(modifier.fillMaxWidth().panel().pointerInput(Unit) { detectTapGestures {} }) {
    val formats = rememberFormats()
    val dist = walk.dist
    val ready = dist != null
    val ratio = if (dist == null || section.length <= 0) 0f else ((dist - section.startDist) / section.length).toFloat().coerceIn(0f, 1f)
    val place = dist?.let { d ->
        // The walk may go past the chosen section, even into another one
        val inside = section.takeIf { d in it.startDist..it.endDist } ?: sections.find { d in it.startDist..it.endDist }
        val where = if (inside == null) stringResource(R.string.walk_outside, formats.km(d)) else stringResource(
            R.string.walk_in_section, sections.indexOfFirst { it.id == inside.id } + 1, formats.length(d - inside.startDist), formats.length(inside.length),
        )
        if (atEnd()) "$where · ${stringResource(R.string.walk_trail_end)}" else where
    }.orEmpty()

    val button = @Composable {
        RoundButton(
            if (playing()) AppIcon.PAUSE else AppIcon.PLAY, stringResource(if (playing()) R.string.walk_pause else R.string.walk_play),
            { scene()?.run { if (playing()) pause() else play() } }, enabled = ready,
        )
    }
    val name = stringResource(R.string.walk_position)
    val slider = remember(section.id) { SliderState(ratio) }
    slider.value = ratio
    val bar = @Composable { m: Modifier ->
        Slider(
            slider, { scene()?.seek(section.startDist + it * section.length) },
            m.height(Touch).semantics {
                contentDescription = name
                stateDescription = place
            },
            enabled = ready,
            thumb = { Box(Modifier.size(16.dp, 24.dp).panel(if (ready) Palette.PrimaryDark else Palette.Line, 2.dp)) },
            track = {
                Box(Modifier.fillMaxWidth().height(6.dp).background(Palette.Line, Corners)) {
                    Box(Modifier.fillMaxWidth(ratio).fillMaxHeight().background(Palette.Primary, Corners))
                }
            },
        )
    }
    // Said by the slider
    val text = @Composable { m: Modifier -> Text(place, m.clearAndSetSemantics {}, style = Type.Small, fontWeight = FontWeight.SemiBold) }
    if (maxWidth < 560.dp) Column {
        text(Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            button()
            bar(Modifier.weight(1f).padding(end = 12.dp))
        }
    } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        button()
        bar(Modifier.weight(1f))
        text(Modifier.padding(end = 16.dp))
    }
}

/** Name of the touched equipment, on the side that has room. Hidden from screen readers: the equipment list says the same. */
@Composable
private fun Tip(tip: EquipmentTip, width: Int) = Text(
    rememberFormats().equipment(tip.kind).capitalised(),
    Modifier.layout { measurable, constraints ->
        val gap = TipGap.roundToPx()
        val left = tip.x > width / 2
        val room = ((if (left) tip.x else width - tip.x) - gap).roundToInt().coerceAtLeast(0)
        val p = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0, maxWidth = room))
        layout(0, 0) { p.place((if (left) tip.x - gap - p.width else tip.x + gap).roundToInt(), (tip.y - p.height / 2f).roundToInt()) }
    }.background(Palette.Ink, Corners).padding(horizontal = 10.dp, vertical = 4.dp).clearAndSetSemantics {},
    Color.White, style = Type.Small, fontWeight = FontWeight.SemiBold,
)
