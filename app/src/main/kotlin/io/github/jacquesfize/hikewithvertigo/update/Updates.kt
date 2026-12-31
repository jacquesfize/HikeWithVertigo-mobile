package io.github.jacquesfize.hikewithvertigo.update

import io.github.jacquesfize.hikewithvertigo.state.SavedTexts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.time.LocalDate

internal sealed interface UpdateStep {
    data object Idle : UpdateStep
    data object Checking : UpdateStep
    /** Nothing newer. */
    data object UpToDate : UpdateStep
    data class Available(val version: AppVersion) : UpdateStep
    data class Downloading(val version: AppVersion) : UpdateStep
    /** [handed]: Android's installer was opened with it. It can be again, as the person may have refused there. */
    data class Ready(val version: AppVersion, val file: File, val handed: Boolean = false) : UpdateStep
    /** [version] is null when looking for one failed. */
    data class Failed(val version: AppVersion? = null) : UpdateStep
}

internal data class UpdateState(val step: UpdateStep = UpdateStep.Idle, val shown: Boolean = false, val daily: Boolean = true)

internal const val DAILY_KEY = "update_daily"
internal const val CHECKED_KEY = "update_checked"
internal const val DECLINED_KEY = "update_declined"

/** Looks for a newer version of the app and downloads it. One for the whole app; [scope] is on the main thread. */
internal class Updates(
    private val releases: Releases,
    private val texts: SavedTexts,
    /** In the cache: the system may clear it, and one file at most stays there. */
    private val folder: File,
    private val installed: String,
    /** Installing ends the app, and its alerts with it. */
    private val hiking: () -> Boolean,
    private val offline: () -> Boolean,
    private val scope: CoroutineScope,
    private val today: () -> LocalDate = LocalDate::now,
) {
    private val _state = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    private var running: Job? = null

    private val restored = scope.launch {
        if (texts.read(DAILY_KEY) == "false") _state.update { it.copy(daily = false) }
    }

    /** The app opens: looks for a version once a day at most, and says nothing unless there is one. */
    fun onOpen() {
        scope.launch {
            restored.join()
            if (!state.value.daily || hiking() || offline() || texts.read(CHECKED_KEY) == today().toString()) return@launch
            if (state.value.step == UpdateStep.Idle) check()
        }
    }

    /** Asked for by the person: every answer is shown. */
    fun open() {
        _state.update { it.copy(shown = true) }
        when (state.value.step) {
            UpdateStep.Idle, UpdateStep.UpToDate, is UpdateStep.Failed -> check()
            else -> Unit
        }
    }

    private fun check() = run(UpdateStep.Checking, UpdateStep.Failed()) {
        val latest = releases.latest()
        texts.write(CHECKED_KEY, today().toString())
        if (latest == null || !isNewer(latest.name, installed)) UpdateStep.UpToDate
        else {
            // Declined once, a version is no longer proposed by itself. It stays in the menu
            val declined = texts.read(DECLINED_KEY) == latest.name
            if (!declined) _state.update { it.copy(shown = true) }
            UpdateStep.Available(latest)
        }
    }

    fun download(version: AppVersion) = run(UpdateStep.Downloading(version), UpdateStep.Failed(version)) {
        val file = File(folder, "HikeWithVertigo.apk")
        releases.download(version, file)
        UpdateStep.Ready(version, file)
    }

    private fun run(during: UpdateStep, failure: UpdateStep, job: suspend () -> UpdateStep) {
        if (running?.isActive == true) return
        _state.update { it.copy(step = during) }
        running = scope.launch {
            val step = try {
                job()
            } catch (_: IOException) {
                failure
            }
            _state.update { it.copy(step = step) }
        }
    }

    fun retry() {
        val failed = state.value.step as? UpdateStep.Failed ?: return
        if (failed.version == null) check() else download(failed.version)
    }

    /** Android's installer was opened, or could not be. */
    fun handed(ready: UpdateStep.Ready, opened: Boolean) = _state.update {
        it.copy(step = if (opened) ready.copy(handed = true) else UpdateStep.Failed(ready.version))
    }

    fun close() {
        val version = when (val step = state.value.step) {
            is UpdateStep.Available -> step.version
            is UpdateStep.Downloading -> {
                running?.cancel()
                running = null
                _state.update { it.copy(step = UpdateStep.Available(step.version)) }
                step.version
            }
            is UpdateStep.Ready -> step.version
            is UpdateStep.Failed -> step.version
            else -> null
        }
        _state.update { it.copy(shown = false) }
        if (version != null) scope.launch { texts.write(DECLINED_KEY, version.name) }
    }

    fun setDaily(on: Boolean) {
        _state.update { it.copy(daily = on) }
        scope.launch { texts.write(DAILY_KEY, on.toString()) }
    }
}
