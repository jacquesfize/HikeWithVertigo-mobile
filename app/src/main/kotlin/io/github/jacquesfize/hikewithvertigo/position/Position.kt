package io.github.jacquesfize.hikewithvertigo.position

import android.content.Context
import io.github.jacquesfize.hikewithvertigo.core.Following
import io.github.jacquesfize.hikewithvertigo.core.HikeFollower
import io.github.jacquesfize.hikewithvertigo.core.HikePlan
import io.github.jacquesfize.hikewithvertigo.core.HikeStatus
import io.github.jacquesfize.hikewithvertigo.core.ScoredTrek
import io.github.jacquesfize.hikewithvertigo.state.OpenTrek
import io.github.jacquesfize.hikewithvertigo.state.SavedTexts
import io.github.jacquesfize.hikewithvertigo.ui.OnMap
import io.github.jacquesfize.hikewithvertigo.ui.ShownHere
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val LEAD_KEY = "alert-distance"

internal enum class Problem { REFUSED, BLOCKED, APPROXIMATE, OFF, NO_GPS }
internal val Problem.isPermission get() = this == Problem.REFUSED || this == Problem.BLOCKED || this == Problem.APPROXIMATE

/** [wanted]: the person asked to see where they are. [starting]: about to start a hike, with its warning on screen. */
internal data class PositionState(
    val wanted: Boolean = false, val problem: Problem? = null, val status: HikeStatus = HikeStatus(), val starting: Boolean = false,
    val lead: Double = Following.ALERT_DISTANCE,
)

/** The person's position as the screens show it. In memory only. Main thread. */
internal class Position(private val context: Context, val hikes: Hikes, private val texts: SavedTexts) : ShownHere {
    private val scope: CoroutineScope = MainScope()
    private val _state = MutableStateFlow(PositionState())
    val state: StateFlow<PositionState> = _state.asStateFlow()
    private val _onMap = MutableStateFlow(OnMap())
    override val onMap: StateFlow<OnMap> = _onMap.asStateFlow()

    init {
        scope.launch {
            val saved = texts.read(LEAD_KEY)?.toDoubleOrNull()?.takeIf { it in Following.ALERT_DISTANCES } ?: return@launch
            _state.update { it.copy(lead = saved) }
        }
    }

    override fun onFollowEnd() = _onMap.update { it.copy(follow = false) }

    fun show(follow: Boolean = true) {
        _state.update { it.copy(wanted = true) }
        _onMap.update { it.copy(follow = follow) }
    }

    fun hide() {
        _state.update { it.copy(wanted = false, problem = null, status = HikeStatus()) }
        _onMap.value = OnMap()
    }

    /** The answer to the permission request. [again]: Android will still show its question next time. */
    fun onAnswer(again: Boolean) = _state.update {
        it.copy(problem = when (context.locationAccess()) {
            Access.EXACT -> null
            Access.APPROXIMATE -> if (again) Problem.APPROXIMATE else Problem.BLOCKED
            Access.NONE -> if (again) Problem.REFUSED else Problem.BLOCKED
        })
    }

    fun prepareHike(open: Boolean) = _state.update { it.copy(starting = open) }

    fun setLead(metres: Double) {
        _state.update { it.copy(lead = metres) }
        scope.launch { texts.write(LEAD_KEY, metres.toString()) }
    }

    fun startHike(trek: OpenTrek, scored: ScoredTrek) {
        val plan = trek.analysis.let { HikePlan(trek.name, it.origin, it.samples, scored.sections) }
        hikes.start(Hike(plan, state.value.lead))
        prepareHike(false)
        show()
    }

    private fun publish(status: HikeStatus) {
        _state.update { it.copy(status = status) }
        _onMap.update { it.copy(here = status.here, place = status.place) }
    }

    /** The hike under way is on this trail: its service already knows the position, no need to ask twice. */
    suspend fun mirror(): Unit = coroutineScope {
        _state.update { it.copy(wanted = true, problem = null) }
        launch { hikes.status.collect(::publish) }
        hikes.switchedOff.collect { switched(!it) }
    }

    /** Runs while the map is on screen. Cancelling it stops the receiver. */
    suspend fun watch(plan: HikePlan) = coroutineScope {
        when {
            !context.hasGps() -> return@coroutineScope _state.update { it.copy(problem = Problem.NO_GPS) }
            context.locationAccess() != Access.EXACT -> return@coroutineScope _state.update {
                it.copy(problem = it.problem?.takeIf { p -> p.isPermission } ?: Problem.REFUSED)
            }
        }
        _state.update { it.copy(problem = null) }
        val follower = HikeFollower(plan, start = now())
        publish(follower.status)
        launch {
            while (true) {
                delay(Following.INTERVAL)
                follower.tick(now())
                publish(follower.status)
            }
        }
        try {
            readings(follower)
        } catch (_: SecurityException) {
            _state.update { it.copy(problem = Problem.REFUSED) }
        }
    }

    private suspend fun readings(follower: HikeFollower) = context.readings(Following.SCREEN_INTERVAL).collect { reading ->
        when (reading) {
            is Reading.At -> follower.onFix(reading.fix, now())
            is Reading.Switched -> switched(reading.on)
        }
        publish(follower.status)
    }

    private fun switched(on: Boolean) = _state.update {
        it.copy(problem = if (on) it.problem.takeIf { p -> p != Problem.OFF } else Problem.OFF)
    }
}
