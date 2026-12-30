package io.github.jacquesfize.hikewithvertigo.ui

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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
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

/** Button of the map that stays pressed. */
@Composable
internal fun ToggleButton(icon: AppIcon, label: String, pressed: Boolean, onChange: (Boolean) -> Unit) = Box(
    Modifier.size(Touch).clip(Corners).background(if (pressed) Palette.Primary else Palette.Panel)
        .border(1.dp, if (pressed) Palette.PrimaryDark else Palette.Line, Corners)
        .toggleable(pressed, role = Role.Switch, onValueChange = onChange).semantics { contentDescription = label },
    contentAlignment = Alignment.Center,
) { AppIcon(icon, tint = if (pressed) Color.White else Palette.Ink) }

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
