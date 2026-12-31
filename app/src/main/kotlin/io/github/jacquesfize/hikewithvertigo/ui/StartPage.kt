package io.github.jacquesfize.hikewithvertigo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.jacquesfize.hikewithvertigo.R
import io.github.jacquesfize.hikewithvertigo.state.TrekUiState

/** The name stands on a ledge, and Vertigo is what lies beyond it. */
@Composable
internal fun Wordmark(small: Boolean = false) {
    val name = stringResource(R.string.app_name)
    // A drawing more than a text: it keeps its size, so that it always fits
    val size = with(LocalDensity.current) { (if (small) 20.dp else 25.dp).toSp() }
    val style = Type.Hero.copy(fontSize = size, lineHeight = size)
    val line = if (small) 27.dp else 33.dp
    Row(Modifier.clearAndSetSemantics { contentDescription = name; heading() }) {
        Box(
            Modifier.drawBehind {
                val w = 5.dp.toPx()
                val y = line.toPx()
                drawLine(Palette.Ink, Offset(0f, y), Offset(this.size.width, y), w)
                drawLine(Palette.Ink, Offset(this.size.width - w / 2, y - w / 2), Offset(this.size.width - w / 2, y * 2), w)
            }.padding(end = 6.dp),
        ) { Text("HikeWith", style = style, softWrap = false) }
        Text("Vertigo", Modifier.padding(start = 7.dp).offset(y = line + 4.dp).padding(bottom = line), style = style, softWrap = false)
    }
}

@Composable
internal fun StartPage(
    state: TrekUiState, slots: Slots, onChoose: () -> Unit, onExample: () -> Unit, onRetry: () -> Unit, onMenu: () -> Unit,
) =
    BoxWithConstraints(Modifier.fillMaxSize().background(Palette.Ground).safeDrawingPadding()) {
        val height = maxHeight
        val wide = maxWidth >= 600.dp
        // The drawing fills what the texts leave, and disappears first when they need the room
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Wordmark()
                AppButton(stringResource(R.string.menu_open), onMenu, icon = AppIcon.MENU)
            }
            Box(Modifier.fillMaxWidth().heightIn(min = height - 112.dp).panel()) {
                Column(Modifier.heightIn(min = height - 112.dp)) {
                    if (wide) Row(Modifier.padding(24.dp), Arrangement.spacedBy(32.dp)) {
                        Welcome(Modifier.weight(1f))
                        Actions(state, slots, onChoose, onExample, onRetry, Modifier.weight(1f))
                    } else Column(Modifier.padding(20.dp), Arrangement.spacedBy(18.dp)) {
                        Welcome()
                        Actions(state, slots, onChoose, onExample, onRetry)
                    }
                    EmptyTrail(Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
    }

@Composable
private fun Welcome(modifier: Modifier = Modifier) = Column(modifier, Arrangement.spacedBy(10.dp)) {
    Text(stringResource(R.string.map_empty_title), Modifier.semantics { heading() }, style = Type.Hero)
    Text(stringResource(R.string.map_empty_text), fontWeight = FontWeight.Medium)
    Text(stringResource(R.string.brand_caution), style = Type.Small)
}

@Composable
private fun Actions(
    state: TrekUiState, slots: Slots, onChoose: () -> Unit, onExample: () -> Unit, onRetry: () -> Unit, modifier: Modifier = Modifier,
) = Column(modifier) {
    if (state.loading != null) return@Column LoadingBar(state.loading)
    if (state.error != null) ErrorBox(state.error, previousKept = false, onRetry, Modifier.padding(bottom = 12.dp))
    AppButton(stringResource(R.string.upload_choose), onChoose, Modifier.fillMaxWidth(), AppIcon.FILE, main = true)
    LinkButton(stringResource(R.string.upload_example), onExample, Modifier.align(Alignment.CenterHorizontally))
    slots.savedHikes?.invoke()
    Text(stringResource(R.string.upload_privacy), color = Palette.InkSoft, style = Type.Tiny)
}
