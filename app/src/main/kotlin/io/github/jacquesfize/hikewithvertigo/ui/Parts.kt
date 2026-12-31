package io.github.jacquesfize.hikewithvertigo.ui

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import io.github.jacquesfize.hikewithvertigo.core.Section
import io.github.jacquesfize.hikewithvertigo.state.Explainer
import io.github.jacquesfize.hikewithvertigo.state.Scorer
import io.github.jacquesfize.hikewithvertigo.state.TrekLoader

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
    val exports: (@Composable () -> Unit)? = null,
    /** GPS: last button in the column on the right of the map. */
    val position: (@Composable () -> Unit)? = null,
    /** Walk view: button inside the label of the chosen section. */
    val walkButton: (@Composable (Section) -> Unit)? = null,
    /**
     * Walk view: covers the whole map, its labels and its buttons. Given the room to keep clear of system bars and
     * of the sheet, and whether it must show the credits of the map itself.
     */
    val overMap: (@Composable BoxScope.(PaddingValues, Boolean) -> Unit)? = null,
)
