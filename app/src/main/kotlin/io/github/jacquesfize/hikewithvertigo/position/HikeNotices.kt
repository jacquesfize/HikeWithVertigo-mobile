package io.github.jacquesfize.hikewithvertigo.position

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.getSystemService
import io.github.jacquesfize.hikewithvertigo.MainActivity
import io.github.jacquesfize.hikewithvertigo.R
import io.github.jacquesfize.hikewithvertigo.core.HikeEvent
import io.github.jacquesfize.hikewithvertigo.core.HikeStatus
import io.github.jacquesfize.hikewithvertigo.ui.Formats

/** What the service says: a notification that stays, and alerts that vibrate. */
internal class HikeNotices(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)
    private val words get() = HikeWords(context.resources, Formats(context.resources))
    private fun text(id: Int) = context.getString(id)
    /** Whether the last alert still holds: "in 80 m" is wrong once there. */
    private var holds: ((HikeStatus) -> Boolean)? = null
    private var last: String? = null

    init {
        manager.createNotificationChannelsCompat(
            listOf(
                NotificationChannelCompat.Builder(QUIET, NotificationManagerCompat.IMPORTANCE_LOW).setName(text(R.string.hike_channel_ongoing)).build(),
                // The vibration comes from [vibrate], or refusing notifications would silence it too
                NotificationChannelCompat.Builder(ALERTS, NotificationManagerCompat.IMPORTANCE_HIGH).setName(text(R.string.hike_channel_alerts))
                    .setDescription(text(R.string.hike_channel_alerts_text)).setVibrationEnabled(false).build(),
            ),
        )
    }

    private fun open() = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun builder(channel: String, title: String, text: String) = NotificationCompat.Builder(context, channel)
        .setSmallIcon(R.drawable.ic_hike).setColor(0xFF3F7429.toInt()).setContentTitle(title).setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(open())
        // No place name in any of them: they may be read on the locked screen, where they are needed
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

    fun ongoing(status: HikeStatus, off: Boolean): Notification {
        val title = words.state(status, off)
        last = title
        val stop = PendingIntent.getService(context, 0, Intent(context, HikeService::class.java).setAction(HikeService.STOP), PendingIntent.FLAG_IMMUTABLE)
        return builder(QUIET, title, text(R.string.hike_caution)).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE).addAction(0, text(R.string.hike_stop), stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE).build()
    }

    fun update(status: HikeStatus, off: Boolean) {
        if (holds?.invoke(status) == false) {
            holds = null
            manager.cancel(SECTION)
        }
        if (words.state(status, off) != last) show(ONGOING, ongoing(status, off))
    }

    fun tell(event: HikeEvent, status: HikeStatus, off: Boolean) {
        val (title, text) = words.alert(event, status, off)
        when (event) {
            is HikeEvent.Ahead -> event.sections.map { it.id }.let { ids -> section(title, text) { it.inside == null && it.next?.id in ids } }
            is HikeEvent.Inside -> section(title, text) { it.inside?.id == event.section.id }
            is HikeEvent.SignalBad, is HikeEvent.OffTrail -> trouble(title, text, WARNING)
            HikeEvent.SignalBack, HikeEvent.BackOnTrail -> trouble(title, text, GOOD, minutes = 5)
        }
    }

    private fun section(title: String, text: String, whileTrue: (HikeStatus) -> Boolean) {
        holds = whileTrue
        show(SECTION, builder(ALERTS, title, text).setCategory(NotificationCompat.CATEGORY_ALARM).setPriority(NotificationCompat.PRIORITY_MAX).build())
        vibrate(DANGER)
    }

    private fun trouble(title: String, text: String, pattern: LongArray, minutes: Int = 0) {
        val notice = builder(ALERTS, title, text).setCategory(NotificationCompat.CATEGORY_STATUS).setPriority(NotificationCompat.PRIORITY_HIGH)
        if (minutes > 0) notice.setTimeoutAfter(minutes * 60_000L)
        show(TROUBLE, notice.build())
        vibrate(pattern)
    }

    fun saver() = trouble(text(R.string.hike_saver_title), text(R.string.hike_saver_text), WARNING)
    fun stopped() {
        show(STOPPED, builder(ALERTS, text(R.string.hike_interrupted_title), text(R.string.hike_interrupted_text)).setAutoCancel(true).build())
        vibrate(WARNING)
    }

    /** Alerts of a hike that is over would mislead. */
    fun clear() {
        manager.cancel(SECTION)
        manager.cancel(TROUBLE)
    }

    @SuppressLint("MissingPermission") // Without the permission nothing is shown, and the vibration remains
    private fun show(id: Int, notification: Notification) = manager.notify(id, notification)

    /** As an alarm: the person asked for it, and it must pass the silent mode and the battery saver. */
    private fun vibrate(pattern: LongArray) {
        val vibrator = context.getSystemService<Vibrator>() ?: return
        val effect = VibrationEffect.createWaveform(pattern, -1)
        if (Build.VERSION.SDK_INT >= 33) vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        else @Suppress("DEPRECATION") vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
    }

    companion object {
        const val ONGOING = 1
        private const val SECTION = 2
        private const val TROUBLE = 3
        const val STOPPED = 4
        private const val QUIET = "hike"
        private const val ALERTS = "alerts"
        /** Told apart without looking: three long for a section, two short for a problem, one short when it is over. */
        private val DANGER = longArrayOf(0, 700, 250, 700, 250, 700)
        private val WARNING = longArrayOf(0, 200, 150, 200)
        private val GOOD = longArrayOf(0, 200)
    }
}
