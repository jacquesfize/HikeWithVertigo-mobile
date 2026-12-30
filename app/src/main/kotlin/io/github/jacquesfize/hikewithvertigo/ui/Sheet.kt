package io.github.jacquesfize.hikewithvertigo.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.max

/** Speed from which a flick decides, whatever the place where it ends, pixels per second. */
private const val FLICK = 600f

@Stable
internal class SheetState(expanded: Boolean) {
    var expanded by mutableStateOf(expanded)
        private set
    /** 0 folded, 1 open. */
    val position = Animatable(if (expanded) 1f else 0f)
    /** Distance between the two, pixels. */
    var travel by mutableFloatStateOf(1f)

    suspend fun move(open: Boolean) {
        expanded = open
        position.animateTo(if (open) 1f else 0f)
    }
    suspend fun drag(dy: Float) = position.snapTo((position.value - dy / travel).coerceIn(0f, 1f))
    suspend fun settle(velocity: Float) = move(if (velocity < -FLICK) true else if (velocity > FLICK) false else position.value > 0.5f)

    companion object {
        val Saver = Saver<SheetState, Boolean>({ it.expanded }, { SheetState(it) })
    }
}

@Composable
internal fun rememberSheetState() = rememberSaveable(saver = SheetState.Saver) { SheetState(false) }

/**
 * Panel that slides over the map. Folded, it shows [header] only. [above] stands on its edge and moves with it.
 * [onFolded] gives the height covered when folded, pixels, [bottomInset] included.
 */
@Composable
internal fun Sheet(
    state: SheetState, bottomInset: Dp, onFolded: (Int) -> Unit, modifier: Modifier = Modifier,
    above: @Composable () -> Unit, header: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    var height by remember { mutableIntStateOf(0) }
    var aboveHeight by remember { mutableIntStateOf(0) }
    var headerHeight by remember { mutableIntStateOf(0) }
    val drag = rememberDraggableState { scope.launch { state.drag(it) } }
    // Pulling the list first opens the sheet, and folds it once back at its top
    val nested = remember(state) {
        object : NestedScrollConnection {
            private fun take(dy: Float): Offset {
                scope.launch { state.drag(dy) }
                return Offset(0f, dy)
            }
            override fun onPreScroll(available: Offset, source: NestedScrollSource) =
                if (source == NestedScrollSource.UserInput && available.y < 0 && state.position.value < 1f) take(available.y) else Offset.Zero
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
                if (source == NestedScrollSource.UserInput && available.y > 0) take(available.y) else Offset.Zero
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (state.position.value.let { it <= 0f || it >= 1f }) return Velocity.Zero
                state.settle(available.y)
                return available
            }
        }
    }
    val shape = RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp)
    Box(modifier.fillMaxSize().onSizeChanged { height = it.height }) {
        val folded = aboveHeight + headerHeight + with(androidx.compose.ui.platform.LocalDensity.current) { bottomInset.roundToPx() }
        androidx.compose.runtime.SideEffect {
            state.travel = max(1f, (height - folded).toFloat())
            if (headerHeight > 0) onFolded(folded)
        }
        Column(Modifier.fillMaxSize().offset { IntOffset(0, ((1 - state.position.value) * state.travel).toInt()) }) {
            Box(Modifier.align(Alignment.End).onSizeChanged { aboveHeight = it.height }) { above() }
            Column(Modifier.weight(1f).fillMaxWidth().clip(shape).background(Palette.Panel).border(1.dp, Palette.Line, shape).nestedScroll(nested)) {
                Column(
                    Modifier.fillMaxWidth().onSizeChanged { headerHeight = it.height }
                        .draggable(drag, Orientation.Vertical, onDragStopped = { state.settle(it) }),
                ) {
                    Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp).size(36.dp, 4.dp).background(Palette.Line, Corners))
                    header()
                }
                // Hidden when folded, or its first line would show behind the navigation bar. Never scrolls under that bar.
                Column(
                    Modifier.weight(1f).padding(bottom = bottomInset).graphicsLayer { alpha = (state.position.value * 6).coerceAtMost(1f) }
                        .verticalScroll(rememberScrollState()),
                    content = content,
                )
            }
        }
    }
}
