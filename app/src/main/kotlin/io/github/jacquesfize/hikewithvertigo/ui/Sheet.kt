package io.github.jacquesfize.hikewithvertigo.ui

import androidx.compose.animation.core.animate
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.max

/** Way that shows what the finger wants, dp. A single short swipe must do: the rest of the way is made by the sheet. */
private const val ENOUGH = 12f

/**
 * Where the finger was last heading, whatever the speed: that one is measured against the sheet, which moves
 * along with the finger, so it says little.
 */
internal class Pull(private val enough: Float) {
    private var way = 0f
    /** Follows [way] with some play, so that trembling changes nothing. */
    private var anchor = 0f
    /** Null until it is clear. */
    var opens: Boolean? = null
        private set

    /** [dy] is negative upwards. */
    fun add(dy: Float) {
        way += dy
        if (way < anchor - enough) {
            anchor = way + enough
            opens = true
        } else if (way > anchor + enough) {
            anchor = way - enough
            opens = false
        }
    }
}

@Stable
internal class SheetState(expanded: Boolean, private val density: Float) {
    var expanded by mutableStateOf(expanded)
        private set
    /** 0 folded, 1 open. */
    var position by mutableFloatStateOf(if (expanded) 1f else 0f)
        private set
    /** Distance between the two, pixels. */
    var travel by mutableFloatStateOf(1f)
    private var pull = Pull(ENOUGH * density)
    private var moving: Job? = null

    suspend fun move(open: Boolean): Unit = coroutineScope {
        expanded = open
        pull = Pull(ENOUGH * density)
        moving?.cancel()
        moving = launch { animate(position, if (open) 1f else 0f) { value, _ -> position = value } }
    }
    /** At once, and not in a coroutine: a late one would stop the move that follows the finger. */
    fun drag(dy: Float) {
        moving?.cancel()
        pull.add(dy)
        position = (position - dy / travel).coerceIn(0f, 1f)
    }
    suspend fun settle() = move(pull.opens ?: expanded)

    companion object {
        fun saver(density: Float) = Saver<SheetState, Boolean>({ it.expanded }, { SheetState(it, density) })
    }
}

@Composable
internal fun rememberSheetState(): SheetState {
    val density = LocalDensity.current.density
    return rememberSaveable(saver = SheetState.saver(density)) { SheetState(false, density) }
}

/**
 * Panel that slides over the map. Folded, it shows [header] only. [above] stands on its edge and moves with it.
 * [onFolded] gives the height covered when folded, pixels, [bottomInset] included.
 */
@Composable
internal fun Sheet(
    state: SheetState, scroll: ScrollState, bottomInset: Dp, onFolded: (Int) -> Unit, modifier: Modifier = Modifier,
    above: @Composable () -> Unit, header: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    var height by remember { mutableIntStateOf(0) }
    var aboveHeight by remember { mutableIntStateOf(0) }
    var headerHeight by remember { mutableIntStateOf(0) }
    val drag = rememberDraggableState { state.drag(it) }
    // Pulling the list first opens the sheet, and folds it once back at its top
    val nested = remember(state) {
        object : NestedScrollConnection {
            private fun take(dy: Float): Offset {
                state.drag(dy)
                return Offset(0f, dy)
            }
            override fun onPreScroll(available: Offset, source: NestedScrollSource) =
                if (source == NestedScrollSource.UserInput && available.y < 0 && state.position < 1f) take(available.y) else Offset.Zero
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
                if (source == NestedScrollSource.UserInput && available.y > 0) take(available.y) else Offset.Zero
            override suspend fun onPreFling(available: Velocity): Velocity {
                val at = state.position
                if (at <= 0f || at >= 1f) {
                    // Pulled all the way by hand: it stands there now
                    state.move(at >= 1f)
                    return Velocity.Zero
                }
                state.settle()
                return available
            }
        }
    }
    val shape = RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp)
    Box(modifier.fillMaxSize().onSizeChanged { height = it.height }) {
        val folded = aboveHeight + headerHeight + with(LocalDensity.current) { bottomInset.roundToPx() }
        androidx.compose.runtime.SideEffect {
            state.travel = max(1f, (height - folded).toFloat())
            if (headerHeight > 0) onFolded(folded)
        }
        Column(Modifier.fillMaxSize().offset { IntOffset(0, ((1 - state.position) * state.travel).toInt()) }) {
            Box(Modifier.align(Alignment.End).onSizeChanged { aboveHeight = it.height }) { above() }
            Column(Modifier.weight(1f).fillMaxWidth().clip(shape).background(Palette.Panel).border(1.dp, Palette.Line, shape).nestedScroll(nested)) {
                Column(
                    Modifier.fillMaxWidth().onSizeChanged { headerHeight = it.height }
                        .draggable(drag, Orientation.Vertical, onDragStopped = { state.settle() })
                        // For screen readers the button of the header does the same
                        .pointerInput(state) { detectTapGestures { scope.launch { state.move(!state.expanded) } } },
                ) {
                    Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp).size(36.dp, 4.dp).background(Palette.Line, Corners))
                    header()
                }
                // Hidden when folded, or its first line would show behind the navigation bar. Never scrolls under that bar.
                Column(
                    Modifier.weight(1f).padding(bottom = bottomInset).graphicsLayer { alpha = (state.position * 6).coerceAtMost(1f) }
                        .verticalScroll(scroll),
                    content = content,
                )
            }
        }
    }
}
