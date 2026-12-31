package io.github.jacquesfize.hikewithvertigo.position

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.getSystemService
import io.github.jacquesfize.hikewithvertigo.HikeApplication
import io.github.jacquesfize.hikewithvertigo.core.Following
import io.github.jacquesfize.hikewithvertigo.core.HikeEvent
import io.github.jacquesfize.hikewithvertigo.core.HikeFollower
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Follows the hike and gives the alerts, screen on or off, with or without the app on screen. Started by the person
 * only, from the visible app: that is why the permission "while in use" is enough.
 */
class HikeService : Service() {
    private val scope = MainScope()
    private val hikes by lazy { (application as HikeApplication).hikes }
    private val notices by lazy { HikeNotices(this) }
    private var running: Job? = null
    private var saverTold = false
    /** Without it, the phone sleeps between two positions, and nothing would notice that they stopped coming. */
    private val awake by lazy {
        getSystemService<PowerManager>()!!.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "HikeWithVertigo:hike").apply { setReferenceCounted(false) }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            hikes.stop()
            return START_NOT_STICKY
        }
        // Without an intent, Android starts the service again after killing the app
        val hike = hikes.current.value ?: hikes.restore()
        if (hike == null || !enterForeground()) {
            if (hike != null) giveUp()
            stopSelf()
            return START_NOT_STICKY
        }
        running?.cancel()
        running = scope.launch { follow(hike) }
        return START_STICKY
    }

    private fun enterForeground(): Boolean {
        if (locationAccess() != Access.EXACT) return false
        return try {
            val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
            ServiceCompat.startForeground(this, HikeNotices.ONGOING, notices.ongoing(hikes.status.value, hikes.switchedOff.value), type)
            true
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            // Started again by Android while the app is out of sight: some versions refuse it
            false
        }
    }

    private suspend fun follow(hike: Hike) = coroutineScope {
        val f = HikeFollower(hike.plan, hike.lead, now())
        hikes.switchedOff.value = false
        // The screen where the hike starts says it already
        saverTold = saverStopsGps()
        launch {
            try {
                readings(Following.INTERVAL).collect {
                    when (it) {
                        is Reading.At -> tell(f, f.onFix(it.fix, now()))
                        is Reading.Switched -> {
                            hikes.switchedOff.value = !it.on
                            tell(f, if (it.on) f.tick(now()) else f.onSwitchedOff())
                        }
                    }
                }
            } catch (_: SecurityException) {
                giveUp()
            }
        }
        launch {
            while (true) {
                // Ends by itself, should anything here ever hang
                awake.acquire(Following.INTERVAL * 6)
                if (locationAccess() != Access.EXACT) giveUp()
                val saver = saverStopsGps()
                if (saver && !saverTold) notices.saver()
                saverTold = saver
                tell(f, f.tick(now()))
                delay(Following.INTERVAL)
            }
        }
        launch {
            hikes.current.collect {
                if (it == null) return@collect
                f.setSections(it.plan.sections)
                f.setLead(it.lead)
                tell(f, emptyList())
            }
        }
    }

    private fun tell(f: HikeFollower, events: List<HikeEvent>) {
        // Stopped a moment ago: a last position must not bring the notification back
        if (hikes.current.value == null) return
        hikes.status.value = f.status
        val off = hikes.switchedOff.value
        for (e in events) notices.tell(e, f.status, off)
        notices.update(f.status, off)
    }

    /** Never in silence: the person counts on the alerts. */
    private fun giveUp() {
        running?.cancel()
        hikes.interrupt()
        notices.stopped()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        if (awake.isHeld) awake.release()
        notices.clear()
        super.onDestroy()
    }

    companion object {
        const val STOP = "stop"
    }
}
