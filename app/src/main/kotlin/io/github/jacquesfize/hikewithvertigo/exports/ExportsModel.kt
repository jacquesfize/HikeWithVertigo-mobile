package io.github.jacquesfize.hikewithvertigo.exports

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.jacquesfize.hikewithvertigo.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream

/** A finished file, to be handed once to the file picker or to the share sheet. */
internal class Ready(val file: File, val kind: ExportKind, val share: Boolean)

/** [work] and [message] are texts to show. */
internal data class ExportsState(
    @param:StringRes val work: Int? = null, val ready: Ready? = null, @param:StringRes val message: Int? = null, val failed: Boolean = false,
    val withoutMap: Boolean = false,
) {
    val busy get() = work != null || ready != null
}

internal class NoMapException : Exception()

/**
 * Makes one export at a time. Outlives a rotation; the file waiting for the picker outlives the process.
 * The file is made before a place is asked for: the map cannot be drawn behind the picker, and a failure leaves no empty document.
 */
internal class ExportsModel(
    private val files: ExportFiles, private val saved: SavedStateHandle, private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val _state = MutableStateFlow(ExportsState())
    val state: StateFlow<ExportsState> = _state.asStateFlow()

    init {
        viewModelScope.launch(io) { files.clean() }
    }

    /** [write] runs off the main thread and returns false when it had to do without the map. */
    fun start(kind: ExportKind, share: Boolean, hike: String, write: suspend (OutputStream) -> Boolean) {
        if (state.value.busy) return
        val work = when (kind) {
            ExportKind.GPX -> R.string.exports_making_gpx
            ExportKind.REPORT -> R.string.exports_making_report
            ExportKind.IMAGE -> R.string.exports_making_image
        }
        val failure = when (kind) {
            ExportKind.GPX -> R.string.exports_gpx_failed
            ExportKind.REPORT -> R.string.exports_report_failed
            ExportKind.IMAGE -> R.string.exports_image_failed
        }
        run(work, failure) {
            var whole = true
            val file = files.create(exportName(hike, kind)) { whole = write(it) }
            ExportsState(ready = Ready(file, kind, share), withoutMap = !whole)
        }
    }

    /** The picker or the share sheet has opened. */
    fun handed(ready: Ready) {
        if (!ready.share) saved[WAITING] = ready.file.path
        _state.update { it.copy(ready = null) }
    }

    /** Nothing on this device can take the file. */
    fun refused(ready: Ready) {
        discard(ready.file)
        _state.value = ExportsState(message = R.string.exports_no_app, failed = true)
    }

    /** Answer of the picker. [open] is null when the person changed their mind. */
    fun save(open: (() -> OutputStream?)?) {
        val file = saved.remove<String>(WAITING)?.let(::File) ?: return
        if (open == null) {
            discard(file)
            _state.value = ExportsState()
            return
        }
        val withoutMap = state.value.withoutMap
        run(R.string.exports_saving, R.string.exports_save_failed) {
            try {
                file.inputStream().use { from -> checkNotNull(open()).use { from.copyTo(it) } }
            } finally {
                files.delete(file)
            }
            ExportsState(message = R.string.exports_saved, withoutMap = withoutMap)
        }
    }

    private fun discard(file: File) {
        viewModelScope.launch(io) { files.delete(file) }
    }

    private fun run(@StringRes work: Int, @StringRes failure: Int, task: suspend () -> ExportsState) {
        _state.value = ExportsState(work = work)
        viewModelScope.launch {
            _state.value = try {
                withContext(io) { task() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ExportsState(message = failure, failed = true)
            } catch (_: OutOfMemoryError) {
                // Pictures are large and some phones are small: better a message than a crash
                ExportsState(message = failure, failed = true)
            }
        }
    }

    private companion object {
        const val WAITING = "waiting"
    }
}
