package io.github.jacquesfize.hikewithvertigo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import io.github.jacquesfize.hikewithvertigo.R

/** Smallest height of anything to touch. */
internal val Touch = 48.dp

/** Texts set much larger than usual need another arrangement, not only more room. */
@Composable
internal fun largeText() = LocalDensity.current.fontScale >= 1.4f

/** Opaque box with a thin edge. */
internal fun Modifier.panel(edge: Color = Palette.Line, width: Dp = 1.dp) =
    clip(Corners).background(Palette.Panel).border(width, edge, Corners)

@Composable
internal fun AppButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: AppIcon? = null, main: Boolean = false, end: AppIcon? = null) {
    val ink = if (main) Color.White else Palette.Ink
    Row(
        modifier.clip(Corners).background(if (main) Palette.Primary else Palette.Panel)
            .then(if (main) Modifier else Modifier.border(1.dp, Palette.Line, Corners))
            .clickable(role = Role.Button, onClick = onClick).heightIn(min = Touch).padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) AppIcon(icon, tint = ink)
        Text(
            text, Modifier.weight(1f, fill = false), ink, textAlign = TextAlign.Center,
            style = if (main) Type.Body else Type.Small, fontWeight = if (main) FontWeight.Bold else FontWeight.SemiBold,
        )
        if (end != null) AppIcon(end, tint = ink)
    }
}

@Composable
internal fun LinkButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) = Box(
    modifier.clip(Corners).clickable(role = Role.Button, onClick = onClick).heightIn(min = Touch), contentAlignment = Alignment.CenterStart,
) {
    Text(text, color = Palette.PrimaryDark, style = Type.Small, fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline)
}

/** An icon alone; [label] says it to screen readers. */
@Composable
internal fun RoundButton(icon: AppIcon, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Palette.Ink, enabled: Boolean = true) = Box(
    modifier.size(Touch).clip(Corners).clickable(enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
    contentAlignment = Alignment.Center,
) { AppIcon(icon, tint = if (enabled) tint else tint.copy(alpha = 0.4f)) }

internal class Option<T>(val value: T, val label: String)

private val Inner = RoundedCornerShape(3.dp)

@Composable
private fun <T> OptionBox(option: Option<T>, chosen: Boolean, onChoose: (T) -> Unit, modifier: Modifier, align: Alignment, padding: PaddingValues) = Box(
    modifier.clip(Inner).background(if (chosen) Palette.Primary else Palette.Panel)
        .selectable(chosen, role = Role.RadioButton) { onChoose(option.value) }.heightIn(min = Touch - 6.dp).padding(padding),
    contentAlignment = align,
) {
    Text(
        option.label, color = if (chosen) Color.White else Palette.Ink, style = Type.Small, textAlign = TextAlign.Center,
        fontWeight = if (chosen) FontWeight.Bold else FontWeight.SemiBold,
    )
}

/** Choices side by side, as wide as their words need. With very large text they go one below the other. */
@Composable
internal fun <T> SegmentedControl(legend: String, options: List<Option<T>>, chosen: T, onChoose: (T) -> Unit, modifier: Modifier = Modifier) {
    val group = modifier.panel().padding(3.dp).selectableGroup().semantics { contentDescription = legend }
    val padding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
    if (largeText()) Column(group) {
        for (o in options) OptionBox(o, o.value == chosen, onChoose, Modifier.fillMaxWidth(), Alignment.Center, padding)
    } else Row(group.height(IntrinsicSize.Min), Arrangement.spacedBy(2.dp)) {
        for (o in options) OptionBox(o, o.value == chosen, onChoose, Modifier.weight(1f).fillMaxHeight(), Alignment.Center, padding)
    }
}

/** A button that shows the current choice and opens the others under itself. */
@Composable
internal fun <T> DropdownButton(legend: String, options: List<Option<T>>, chosen: T, onChoose: (T) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val current = options.first { it.value == chosen }
    Box(modifier) {
        Row(
            Modifier.panel().clickable(role = Role.DropdownList) { open = true }.heightIn(min = Touch).padding(start = 12.dp, end = 8.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = legend
                    stateDescription = current.label
                },
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
        ) {
            Text(current.label, Modifier.weight(1f, fill = false), style = Type.Small, fontWeight = FontWeight.Bold)
            AppIcon(AppIcon.DOWN, size = 16.dp)
        }
        if (open) Popup(
            offset = IntOffset(0, with(LocalDensity.current) { (Touch + 4.dp).roundToPx() }),
            onDismissRequest = { open = false }, properties = PopupProperties(focusable = true),
        ) {
            Column(Modifier.widthIn(min = 160.dp, max = 280.dp).width(IntrinsicSize.Max).panel(Palette.Ink).padding(3.dp).selectableGroup()) {
                for (o in options) OptionBox(
                    o, o.value == chosen, { onChoose(it); open = false }, Modifier.fillMaxWidth().heightIn(min = Touch),
                    Alignment.CenterStart, PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

/** Base map, and what is drawn over it. Stays open, so that each choice is seen on the map behind. */
@Composable
internal fun <T> LayersButton(
    maps: List<Option<T>>, chosen: T, onChoose: (T) -> Unit, contours: Boolean, onContours: (Boolean) -> Unit,
    plants: Boolean, onPlants: (Boolean) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val name = stringResource(R.string.map_layers)
    val current = maps.first { it.value == chosen }.label
    Box {
        Row(
            Modifier.panel().clickable(role = Role.DropdownList) { open = true }.heightIn(min = Touch).padding(horizontal = 8.dp)
                .semantics(mergeDescendants = true) { stateDescription = current },
            Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
        ) {
            AppIcon(AppIcon.LAYERS)
            Text(name, style = Type.Small, fontWeight = FontWeight.Bold)
        }
        if (open) Popup(
            offset = IntOffset(0, with(LocalDensity.current) { (Touch + 4.dp).roundToPx() }),
            onDismissRequest = { open = false }, properties = PopupProperties(focusable = true),
        ) {
            Column(Modifier.widthIn(min = 200.dp, max = 280.dp).width(IntrinsicSize.Max).panel(Palette.Ink).padding(3.dp)) {
                val padding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                val legend = stringResource(R.string.map_base)
                Text(legend, Modifier.padding(start = 12.dp, top = 6.dp).clearAndSetSemantics {}, Palette.InkSoft, style = Type.Tiny, fontWeight = FontWeight.SemiBold)
                Column(Modifier.selectableGroup().semantics { contentDescription = legend }) {
                    for (o in maps) OptionBox(o, o.value == chosen, onChoose, Modifier.fillMaxWidth().heightIn(min = Touch), Alignment.CenterStart, padding)
                }
                Separator(Modifier.padding(vertical = 3.dp))
                LayerSwitch(AppIcon.CONTOURS, stringResource(R.string.map_contours), contours, onContours, padding)
                LayerSwitch(AppIcon.PLANTS, stringResource(R.string.map_plants), plants, onPlants, padding, stringResource(R.string.map_plants_help))
            }
        }
    }
}

/** One thing drawn over the map, shown or not. */
@Composable
private fun LayerSwitch(icon: AppIcon, name: String, shown: Boolean, onShown: (Boolean) -> Unit, padding: PaddingValues, help: String? = null) = Row(
    Modifier.fillMaxWidth().clip(Inner).toggleable(shown, role = Role.Switch, onValueChange = onShown).heightIn(min = Touch).padding(padding),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    AppIcon(icon)
    Column(Modifier.weight(1f)) {
        Text(name, style = Type.Small, fontWeight = FontWeight.SemiBold)
        if (help != null) Text(help, color = Palette.InkSoft, style = Type.Tiny)
    }
    AppSwitch(shown)
}

/** Only shows its state: the row around it is what one touches, and what screen readers read. */
@Composable
internal fun AppSwitch(on: Boolean) = Switch(
    on, null,
    colors = SwitchDefaults.colors(
        checkedTrackColor = Palette.PrimaryDark, uncheckedTrackColor = Palette.Panel,
        uncheckedThumbColor = Palette.InkSoft, uncheckedBorderColor = Palette.InkSoft,
    ),
)

/** Button of the map with a word for a picture; [label] says it to screen readers. */
@Composable
internal fun WordButton(word: String, label: String, onClick: () -> Unit) = Box(
    Modifier.panel().size(Touch).clickable(role = Role.Button, onClick = onClick).clearAndSetSemantics {
        contentDescription = label
        role = Role.Button
        onClick { onClick(); true }
    },
    contentAlignment = Alignment.Center,
) {
    // The button keeps its size, so the word must too
    Text(word, style = Type.Body.copy(fontSize = with(LocalDensity.current) { 16.dp.toSp() }), fontWeight = FontWeight.Bold)
}

/** Needle whose red end points north. [north] is read while drawing only. */
@Composable
internal fun CompassButton(label: String, north: () -> Float, onClick: () -> Unit) = Box(
    Modifier.panel().size(Touch).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
    contentAlignment = Alignment.Center,
) {
    Canvas(Modifier.size(28.dp).graphicsLayer { rotationZ = north() }) {
        val (x, y) = center
        val half = 5.dp.toPx()
        fun end(tip: Float) = Path().apply { moveTo(x, tip); lineTo(x + half, y); lineTo(x - half, y); close() }
        drawPath(end(0f), Palette.level(3))
        drawPath(end(size.height), Palette.InkSoft)
    }
}
