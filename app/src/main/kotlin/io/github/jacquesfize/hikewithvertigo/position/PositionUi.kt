package io.github.jacquesfize.hikewithvertigo.position

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.jacquesfize.hikewithvertigo.R
import io.github.jacquesfize.hikewithvertigo.core.Following
import io.github.jacquesfize.hikewithvertigo.core.HikePlan
import io.github.jacquesfize.hikewithvertigo.core.ScoredTrek
import io.github.jacquesfize.hikewithvertigo.core.Signal
import io.github.jacquesfize.hikewithvertigo.state.OpenTrek
import io.github.jacquesfize.hikewithvertigo.ui.AppButton
import io.github.jacquesfize.hikewithvertigo.ui.AppDialog
import io.github.jacquesfize.hikewithvertigo.ui.AppIcon
import io.github.jacquesfize.hikewithvertigo.ui.Corners
import io.github.jacquesfize.hikewithvertigo.ui.LinkButton
import io.github.jacquesfize.hikewithvertigo.ui.Option
import io.github.jacquesfize.hikewithvertigo.ui.Palette
import io.github.jacquesfize.hikewithvertigo.ui.RoundButton
import io.github.jacquesfize.hikewithvertigo.ui.SegmentedControl
import io.github.jacquesfize.hikewithvertigo.ui.Touch
import io.github.jacquesfize.hikewithvertigo.ui.Type
import io.github.jacquesfize.hikewithvertigo.ui.largeText
import io.github.jacquesfize.hikewithvertigo.ui.panel
import io.github.jacquesfize.hikewithvertigo.ui.rememberFormats

private fun Context.open(intent: Intent) {
    try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        // Some systems have no such page
    }
}
private fun Context.openAppSettings() = open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))

/** Asks for the exact position when it is missing; what follows runs only if it is granted. */
@Composable
private fun rememberLocationRequest(position: Position): (then: () -> Unit) -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var then by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
        position.onAnswer(again = activity?.mayAskAgain() == true)
        // Also after a refusal: the bar then says what is missing
        position.show()
        if (context.locationAccess() == Access.EXACT) then?.invoke()
        then = null
    }
    return { next ->
        if (context.locationAccess() == Access.EXACT || !context.hasGps()) next()
        else {
            then = next
            launcher.launch(LOCATION_PERMISSIONS)
        }
    }
}
private fun Activity.mayAskAgain() = LOCATION_PERMISSIONS.any { shouldShowRequestPermissionRationale(it) }

/** Last button of the map: shows the position and follows it, then hides it. */
@Composable
internal fun PositionButton(position: Position) {
    val state by position.state.collectAsStateWithLifecycle()
    val map by position.onMap.collectAsStateWithLifecycle()
    val hike by position.hikes.current.collectAsStateWithLifecycle()
    val ask = rememberLocationRequest(position)
    val following = state.wanted && map.follow && state.problem?.isPermission != true
    val label = stringResource(
        when {
            !state.wanted -> R.string.position_show
            !following -> R.string.position_follow
            // The service goes on: the position stays on the map with it
            hike != null -> R.string.position_unfollow
            else -> R.string.position_hide
        },
    )
    val edge = if (state.wanted) Palette.PrimaryDark else Palette.Line
    Box(
        Modifier.size(Touch).clip(Corners).background(if (following) Palette.Primary else Palette.Panel).border(1.dp, edge, Corners)
            .clickable(role = Role.Button) {
                if (!following) ask { position.show() } else if (hike != null) position.onFollowEnd() else position.hide()
            }.semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { AppIcon(AppIcon.LOCATE, tint = if (following) Color.White else if (state.wanted) Palette.PrimaryDark else Palette.Ink) }
}

/** In the detail, for those who look for it there. */
@Composable
internal fun HikeButton(position: Position) {
    val hike by position.hikes.current.collectAsStateWithLifecycle()
    AppButton(
        stringResource(if (hike == null) R.string.hike_start else R.string.hike_stop_long),
        { if (hike == null) position.prepareHike(true) else position.hikes.stop() }, Modifier.fillMaxWidth().padding(top = 8.dp), AppIcon.LOCATE,
    )
}

/** One or two lines above the profile, and the work behind them: it follows the position while the trek is on screen. */
@Composable
internal fun PositionBar(position: Position, trek: OpenTrek, scored: ScoredTrek, adjusted: Boolean) {
    val context = LocalContext.current
    val state by position.state.collectAsStateWithLifecycle()
    val hike by position.hikes.current.collectAsStateWithLifecycle()
    val interrupted by position.hikes.interrupted.collectAsStateWithLifecycle()
    val ask = rememberLocationRequest(position)
    val here = hike?.let { sameTrail(it.plan.samples, trek.analysis.samples) } == true
    // The permission may have been granted in the settings of the phone
    var visit by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        visit++
        onPauseOrDispose {}
    }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(trek, here, state.wanted, if (state.problem?.isPermission == true) visit else 0, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (here) position.mirror()
            else if (state.wanted) position.watch(HikePlan(null, trek.analysis.origin, trek.analysis.samples, emptyList()))
        }
    }
    // New settings change what there is to announce
    LaunchedEffect(scored, here) { if (here) position.hikes.setSections(scored.sections) }

    if (state.starting) HikeDialog(position, state, trek, scored, adjusted, ask)

    val running = hike
    val formats = rememberFormats()
    val words = HikeWords(LocalResources.current, formats)
    val s = state.status
    when {
        interrupted -> Bar(stringResource(R.string.hike_interrupted_title), stringResource(R.string.hike_interrupted_here), warning = true) {
            RoundButton(AppIcon.CLOSE, stringResource(R.string.scene_dismiss), position.hikes::forget)
        }
        running != null && !here -> Bar(
            stringResource(R.string.hike_elsewhere, running.plan.name.orEmpty()), stringResource(R.string.hike_elsewhere_text), warning = true,
        ) { AppButton(stringResource(R.string.hike_stop), position.hikes::stop) }
        running != null -> {
            val off = state.problem == Problem.OFF
            Bar(words.state(s, off), stringResource(R.string.hike_caution), warning = off || s.signal != Signal.GOOD || s.away != null) {
                AppButton(stringResource(R.string.hike_stop), position.hikes::stop)
            }
        }
        !state.wanted -> Unit
        state.problem != null -> ProblemBar(state.problem!!, { ask {} }, context)
        else -> {
            val place = s.place
            val old = s.here?.fresh == false
            val (title, text) = when {
                s.here == null -> stringResource(R.string.position_searching) to stringResource(R.string.position_searching_text)
                old -> stringResource(R.string.position_old) to null
                s.here!!.accuracy > Following.MAX_ACCURACY -> stringResource(R.string.position_vague) to
                    stringResource(R.string.position_accuracy, formats.length(s.here!!.accuracy))
                place != null -> stringResource(R.string.position_at, formats.km(place.dist)) to
                    stringResource(R.string.position_accuracy, formats.metres(s.here!!.accuracy))
                else -> stringResource(R.string.position_away, formats.length(roundDistance(s.away ?: 0.0))) to null
            }
            Bar(title, text) { AppButton(stringResource(R.string.hike_start), { position.prepareHike(true) }, main = true) }
        }
    }
}

@Composable
private fun ProblemBar(problem: Problem, onAsk: () -> Unit, context: Context) {
    val text = stringResource(
        when (problem) {
            Problem.REFUSED -> R.string.position_refused
            Problem.BLOCKED -> R.string.position_blocked
            Problem.APPROXIMATE -> R.string.position_approximate
            Problem.OFF -> R.string.position_off
            Problem.NO_GPS -> R.string.position_no_gps
        },
    )
    Bar(null, text, warning = true) {
        when (problem) {
            Problem.REFUSED, Problem.APPROXIMATE -> AppButton(stringResource(R.string.position_allow), onAsk)
            Problem.BLOCKED -> AppButton(stringResource(R.string.position_settings), context::openAppSettings)
            Problem.OFF -> AppButton(stringResource(R.string.position_turn_on), { context.open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) })
            Problem.NO_GPS -> Unit
        }
    }
}

@Composable
private fun Bar(title: String?, text: String?, warning: Boolean = false, action: @Composable () -> Unit) {
    val box = Modifier.padding(bottom = 6.dp).fillMaxWidth().then(if (warning) Modifier.panel(Palette.level(2), 2.dp) else Modifier.panel())
        .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
    val words = @Composable { modifier: Modifier ->
        Column(modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
            if (title != null) Text(title, style = Type.Small, fontWeight = FontWeight.Bold)
            if (text != null) Text(text, style = Type.Tiny)
        }
    }
    if (largeText()) Column(box, Arrangement.spacedBy(6.dp)) {
        words(Modifier)
        action()
    } else Row(box, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        words(Modifier.weight(1f))
        action()
    }
}

/** What to know before counting on the alerts. Opens each time: the warning matters more than the tap it costs. */
@Composable
private fun HikeDialog(
    position: Position, state: PositionState, trek: OpenTrek, scored: ScoredTrek, adjusted: Boolean, ask: (() -> Unit) -> Unit,
) {
    val context = LocalContext.current
    fun mayNotify() = NotificationManagerCompat.from(context).areNotificationsEnabled()
    var notified by remember { mutableStateOf(mayNotify()) }
    var saver by remember { mutableStateOf(context.saverStopsGps()) }
    LifecycleResumeEffect(Unit) {
        notified = mayNotify()
        saver = context.saverStopsGps()
        onPauseOrDispose {}
    }
    // Before Android 13 there is nothing to ask: notifications are allowed until the person refuses them in the settings
    var asked by remember { mutableStateOf(Build.VERSION.SDK_INT < 33) }
    val start = { position.startHike(trek, scored) }
    val notifications = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        asked = true
        notified = mayNotify()
        // After a refusal, the dialog says what it costs before starting
        if (granted) start()
    }
    AppDialog(stringResource(R.string.hike_start), { position.prepareHike(false) }) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(if (scored.sections.isEmpty()) R.string.hike_what_none else R.string.hike_what), style = Type.Small)
            if (adjusted) Text(stringResource(R.string.hike_changed), style = Type.Small, fontWeight = FontWeight.Bold)
            Column(Modifier.fillMaxWidth().panel(Palette.level(3), 2.dp).padding(12.dp)) {
                Text(stringResource(R.string.hike_caution), fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.hike_caution_text), style = Type.Small)
            }
            if (scored.sections.isNotEmpty()) {
                val formats = rememberFormats()
                val legend = stringResource(R.string.hike_lead)
                Text(legend, style = Type.Small, fontWeight = FontWeight.SemiBold)
                SegmentedControl(legend, Following.ALERT_DISTANCES.map { Option(it, formats.metres(it)) }, state.lead, position::setLead, Modifier.fillMaxWidth())
            }
            Text(stringResource(R.string.hike_vibrations), style = Type.Small)
            Text(stringResource(R.string.hike_alive), style = Type.Small)
            Text(stringResource(R.string.hike_privacy), style = Type.Small)
            if (saver) Column {
                Text(stringResource(R.string.hike_saver_title), style = Type.Small, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.hike_saver_text), style = Type.Small)
            }
            if (!notified && asked) {
                Text(stringResource(R.string.hike_no_notifications), style = Type.Small, fontWeight = FontWeight.Bold)
                LinkButton(stringResource(R.string.position_settings), context::openAppSettings)
            }
            val problem = state.problem
            if (problem != null) ProblemBar(problem, { ask {} }, context)
            AppButton(
                stringResource(if (!notified && asked) R.string.hike_start_anyway else R.string.hike_start),
                {
                    ask {
                        if (asked || mayNotify()) start() else notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                },
                Modifier.fillMaxWidth(), main = true,
            )
        }
    }
}
