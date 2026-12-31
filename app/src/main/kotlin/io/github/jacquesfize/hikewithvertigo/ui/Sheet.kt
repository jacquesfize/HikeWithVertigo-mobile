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
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import io.github.jacquesfize.hikewithvertigo.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Way that shows what the finger wants, dp. A single short swipe must do: the rest of the way is made by the sheet. */
private const val ENOUGH = 12f

/** What stays of a hidden sheet, to bring it back. */
private val Strip = 32.dp

/** Where the sheet can rest: only a strip of it, its header, or all of it. */
internal enum class Stop(val position: Float) { HIDDEN(-1f), FOLDED(0f), OPEN(1f) }

/** The next stop the way the finger went; [from] when it did not say. */
internal fun stopAfter(position: Float, opens: Boolean?, from: Stop): Stop {
    val target = when (opens) {
        null -> return from
        true -> ceil(position)
        false -> floor(position)
    }
    return Stop.entries.first { it.position == target }
}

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
internal class SheetState(stop: Stop, private val density: Float) {
    /** Where it rests, or is going. */
    var stop by mutableStateOf(stop)
        private set
    /** See [Stop]. */
    var position by mutableFloatStateOf(stop.position)
        private set
    /** From folded to open, pixels. */
    var travel by mutableFloatStateOf(1f)
    /** From hidden to folded, pixels. */
    var hiding by mutableFloatStateOf(1f)
    /** From open down to where it stands, pixels. */
    val offset: Float get() = if (position >= 0) (1 - position) * travel else travel - position * hiding
    private var pull = Pull(ENOUGH * density)
    private var moving: Job? = null

    suspend fun move(to: Stop): Unit = coroutineScope {
        stop = to
        pull = Pull(ENOUGH * density)
        moving?.cancel()
        moving = launch { animate(position, to.position) { value, _ -> position = value } }
    }
    /** At once, and not in a coroutine: a late one would stop the move that follows the finger. */
    fun drag(dy: Float) {
        moving?.cancel()
        pull.add(dy)
        // One stop at most for each swipe: a long one that folds the sheet must not hide it too
        val next = position - dy / if (position > 0 || position == 0f && dy < 0) travel else hiding
        position = next.coerceIn(max(-1f, stop.position - 1), min(1f, stop.position + 1))
    }
    suspend fun settle() = move(stopAfter(position, pull.opens, stop))
    /** What a tap does. */
    suspend fun toggle() = move(if (stop == Stop.FOLDED) Stop.OPEN else Stop.FOLDED)

    companion object {
        fun saver(density: Float) = Saver<SheetState, Int>({ it.stop.ordinal }, { SheetState(Stop.entries[it], density) })
    }
}

@Composable
internal fun rememberSheetState(): SheetState {
    val density = LocalDensity.current.density
    return rememberSaveable(saver = SheetState.saver(density)) { SheetState(Stop.FOLDED, density) }
}

/**
 * Panel that slides over the map. Folded, it shows [header] only, and hidden, only a strip. [above] stands on its
 * edge and moves with it. [onCovered] gives the height it takes from the map, pixels, [bottomInset] included: as when
 * folded if it is open.
 */
@Composable
internal fun Sheet(
    state: SheetState, scroll: ScrollState, bottomInset: Dp, onCovered: (Int) -> Unit, modifier: Modifier = Modifier,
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
                    state.move(if (at >= 1f) Stop.OPEN else Stop.FOLDED)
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
        val strip = with(LocalDensity.current) { Strip.toPx() }
        SideEffect {
            state.travel = max(1f, (height - folded).toFloat())
            state.hiding = max(1f, headerHeight - strip)
            if (headerHeight > 0) onCovered(if (state.stop == Stop.HIDDEN) folded - state.hiding.toInt() else folded)
        }
        Column(Modifier.fillMaxSize().offset { IntOffset(0, state.offset.toInt()) }) {
            Box(Modifier.align(Alignment.End).onSizeChanged { aboveHeight = it.height }) { above() }
            Column(Modifier.weight(1f).fillMaxWidth().clip(shape).background(Palette.Panel).border(1.dp, Palette.Line, shape).nestedScroll(nested)) {
                Column(
                    Modifier.fillMaxWidth().onSizeChanged { headerHeight = it.height }
                        .draggable(drag, Orientation.Vertical, onDragStopped = { state.settle() })
                        // For screen readers the button of the header does the same
                        .pointerInput(state) { detectTapGestures { scope.launch { state.toggle() } } },
                ) {
                    val hidden = state.stop == Stop.HIDDEN
                    val label = stringResource(if (hidden) R.string.sheet_show else R.string.sheet_hide)
                    Box(
                        Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp).size(36.dp, 4.dp).background(Palette.Line, Corners).semantics {
                            role = Role.Button
                            contentDescription = label
                            onClick { scope.launch { state.move(if (hidden) Stop.FOLDED else Stop.HIDDEN) }; true }
                        },
                    )
                    // Its top would show in the strip
                    Box(Modifier.graphicsLayer { alpha = (1 + state.position).coerceIn(0f, 1f) }) { header() }
                }
                // Hidden when folded, or its first line would show behind the navigation bar. Never scrolls under that bar.
                Column(
                    Modifier.weight(1f).padding(bottom = bottomInset).graphicsLayer { alpha = (state.position * 6).coerceIn(0f, 1f) }
                        .verticalScroll(scroll),
                    content = content,
                )
            }
        }
    }
}
