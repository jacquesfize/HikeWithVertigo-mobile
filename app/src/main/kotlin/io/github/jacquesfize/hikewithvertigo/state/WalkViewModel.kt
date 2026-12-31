package io.github.jacquesfize.hikewithvertigo.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import io.github.jacquesfize.hikewithvertigo.core.Section

/**
 * Whether the eye-level view is open, and where the walker stands. Outlives a screen that is built again, but not
 * the process: nobody should come back to a ledge unasked.
 */
class WalkViewModel : ViewModel() {
    enum class Phase { CLOSED, ASKING, OPEN }

    var phase by mutableStateOf(Phase.CLOSED)
        private set
    /** Metres along the trail; null before the terrain is there. */
    var dist by mutableStateOf<Double?>(null)

    private var trek: OpenTrek? = null
    private var section: String? = null
    /** The warning is shown once per visit. */
    private var warned = false

    fun open(trek: OpenTrek, section: Section) {
        this.trek = trek
        this.section = section.id
        dist = null
        phase = if (warned) Phase.OPEN else Phase.ASKING
    }

    fun start() {
        warned = true
        phase = Phase.OPEN
    }

    fun close() {
        phase = Phase.CLOSED
        trek = null
    }

    /** Another hike or section always opens from afar. */
    fun isFor(trek: OpenTrek?, section: Section?) = phase != Phase.CLOSED && this.trek === trek && this.section == section?.id
}
