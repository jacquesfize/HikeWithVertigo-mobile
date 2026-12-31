package io.github.jacquesfize.hikewithvertigo.ui

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import io.github.jacquesfize.hikewithvertigo.core.Here
import io.github.jacquesfize.hikewithvertigo.core.ScoredTrek
import io.github.jacquesfize.hikewithvertigo.core.Section
import io.github.jacquesfize.hikewithvertigo.core.TrailPlace
import io.github.jacquesfize.hikewithvertigo.state.Explainer
import io.github.jacquesfize.hikewithvertigo.state.OpenTrek
import io.github.jacquesfize.hikewithvertigo.state.Scorer
import io.github.jacquesfize.hikewithvertigo.state.TrekLoader
import io.github.jacquesfize.hikewithvertigo.state.TrekUiState
import kotlinx.coroutines.flow.StateFlow

/** What the screens get from the other modules. Chosen in MainActivity. */
class AppParts(
    val loader: TrekLoader,
    val scorer: Scorer,
    val explainer: Explainer,
    /** The view must also be an `Overview`. If it is AutoCloseable too, it is closed once it leaves the screen. */
    val overview: (Context) -> View,
    val slots: Slots = Slots(),
)

/** Places kept for features to come. Nothing is shown where a slot is null. */
class Slots(
    /** Offline hikes: under the buttons of the start page, and under "Change track" in the detail. */
    val savedHikes: (@Composable () -> Unit)? = null,
    /** Exports: after the list of sections and equipment. */
    val exports: (@Composable (TrekUiState) -> Unit)? = null,
    /** GPS: last button in the column on the right of the map. */
    val position: (@Composable () -> Unit)? = null,
    /**
     * GPS: what there is to say about it, above the profile. Always on screen with a trek, even when it shows nothing.
     * Told whether the criteria were changed by hand.
     */
    val positionBar: (@Composable (OpenTrek, ScoredTrek, Boolean) -> Unit)? = null,
    /** GPS: starts and stops the alerts, under "Change track" in the detail. */
    val hike: (@Composable () -> Unit)? = null,
    /** GPS: the person on the map and on the profile. */
    val here: ShownHere? = null,
    /** Walk view: button inside the label of the chosen section. */
    val walkButton: (@Composable (Section) -> Unit)? = null,
    /**
     * Walk view: covers the whole map, its labels and its buttons. Given the room to keep clear of system bars and
     * of the sheet, and whether it must show the credits of the map itself.
     */
    val overMap: (@Composable BoxScope.(PaddingValues, Boolean) -> Unit)? = null,
    /** Walk view: whether it is open. The details of the hike then leave it the room. */
    val walking: (@Composable () -> Boolean)? = null,
    /** Updates of the app: in the menu. */
    val updateRows: (@Composable () -> Unit)? = null,
    /** Updates of the app: over everything. Always there, even when it shows nothing. */
    val updateDialog: (@Composable () -> Unit)? = null,
)

/** Where the person is, for the open trek. [place] is null away from the trail. */
data class OnMap(val here: Here? = null, val place: TrailPlace? = null, val follow: Boolean = false)

interface ShownHere {
    val onMap: StateFlow<OnMap>
    /** The person moved the map away. */
    fun onFollowEnd()
}
