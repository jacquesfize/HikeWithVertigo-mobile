package io.github.jacquesfize.hikewithvertigo.render

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Only the newest job of a slot survives: starting one cancels the previous. For one thread, the one of [scope]. */
internal class Jobs(private val scope: CoroutineScope, private val onLoading: (Boolean) -> Unit) {
    private val slots = mutableMapOf<String, Job>()
    private var running = 0

    fun active(slot: String) = slot in slots
    fun cancel(slot: String) { slots.remove(slot)?.cancel() }
    fun cancelAll() = slots.keys.toList().forEach(::cancel)

    /** [onError] is skipped for cancelled jobs. */
    fun run(slot: String, onError: () -> Unit = {}, work: suspend CoroutineScope.() -> Unit): Job {
        if (running++ == 0) onLoading(true)
        cancel(slot)
        // Started at once even when cancelled early, so that the count always comes back to zero
        val job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                work()
            } catch (e: CancellationException) {
                // A source may cancel itself, for instance on a timeout: that is a failure for us
                ensureActive()
                fail(slot, e, onError)
            } catch (e: Exception) {
                ensureActive()
                fail(slot, e, onError)
            } catch (e: OutOfMemoryError) {
                // One big array too many on a small phone: what is already on screen can stay
                ensureActive()
                fail(slot, e, onError)
            } finally {
                if (--running == 0) onLoading(false)
            }
        }
        if (job.isActive) {
            slots[slot] = job
            job.invokeOnCompletion { if (slots[slot] === job) slots.remove(slot) }
        }
        return job
    }

    private fun fail(slot: String, e: Throwable, onError: () -> Unit) {
        Log.w("Overview", "3D $slot failed", e)
        onError()
    }
}
