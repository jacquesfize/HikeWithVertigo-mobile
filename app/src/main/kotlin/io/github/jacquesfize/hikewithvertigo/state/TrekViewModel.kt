package io.github.jacquesfize.hikewithvertigo.state

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.jacquesfize.hikewithvertigo.core.AnalysisStep
import io.github.jacquesfize.hikewithvertigo.core.FactorKey
import io.github.jacquesfize.hikewithvertigo.core.GpxErrorCode
import io.github.jacquesfize.hikewithvertigo.core.GpxException
import io.github.jacquesfize.hikewithvertigo.core.MapLayer
import io.github.jacquesfize.hikewithvertigo.core.PRESETS
import io.github.jacquesfize.hikewithvertigo.core.PresetKey
import io.github.jacquesfize.hikewithvertigo.core.ScoredTrek
import io.github.jacquesfize.hikewithvertigo.core.Section
import io.github.jacquesfize.hikewithvertigo.core.TrekAnalysis
import io.github.jacquesfize.hikewithvertigo.core.VertigoSettings
import io.github.jacquesfize.hikewithvertigo.core.equipmentStretches
import io.github.jacquesfize.hikewithvertigo.core.presetSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class TrekError { INVALID, EMPTY, TOO_SHORT, TOO_LONG, SIZE, UNREADABLE, NETWORK, MEMORY }

/** [step] is null while the file is read. [ratio] covers all steps, 0-1. */
data class Loading(val step: AnalysisStep? = null, val ratio: Double = 0.0)

class OpenTrek(
    val analysis: TrekAnalysis, val fileName: String,
    /** The file as it came, to save it with the hike. */
    val gpx: ByteArray,
) {
    val name: String get() = analysis.name ?: fileName
    /** Everything OpenStreetMap knows on the trail, inside difficult sections or not. */
    internal val equipment = equipmentStretches(analysis.samples, analysis.metrics)
}

/** Where the camera was last sent. A new object each time, so that the same place can be asked for again. */
sealed interface MapMove {
    class ToSection(val section: Section) : MapMove
    /** A stretch of the trail outside any section choice; often a single point. */
    class ToSamples(val from: Int, val to: Int) : MapMove
    class Whole : MapMove
    /** The section is no longer chosen, and the camera stays where it is. */
    class Stay : MapMove
}

data class TrekUiState(
    val loading: Loading? = null,
    val error: TrekError? = null,
    /** On failure the previous trek, if any, stays on screen. */
    val trek: OpenTrek? = null,
    val scored: ScoredTrek? = null,
    val settings: VertigoSettings = presetSettings(),
    val selectedId: String? = null,
    /** Moving a slider may resize the selected section: keep the one holding its peak. */
    val selectedPeak: Int? = null,
    /** Null until a section or a place is picked: the map opens on the whole trail. */
    val move: MapMove? = null,
    val layer: MapLayer = MapLayer.IGN,
    val contours: Boolean = false,
    /** Trees, bushes and rocks up close. */
    val plants: Boolean = true,
    /** The map is seen from straight above. */
    val flat: Boolean = false,
    val fullscreen: Boolean = false,
    val news: News? = null,
) {
    val sections: List<Section> = scored?.sections.orEmpty()
    val selected: Section? = selectedId?.let { id ->
        sections.find { it.id == id } ?: sections.find { selectedPeak != null && selectedPeak in it.start..it.end }
    }
    val exposedLength: Double get() = sections.sumOf { it.length }
    /** Part of the trail that is exposed, 0-1. */
    val exposedShare: Double get() = trek?.analysis?.stats?.length?.takeIf { it > 0 }?.let { exposedLength / it } ?: 0.0
    /** The sliders no longer stand where the preset puts them. */
    val adjusted: Boolean get() = settings.weights != PRESETS.getValue(settings.preset).weights
}

private const val PLANTS_KEY = "plants"

class TrekViewModel(
    private val documents: Documents,
    private val loader: TrekLoader,
    private val scorer: Scorer,
    val explainer: Explainer,
    private val texts: SavedTexts,
    /** Outlives the process: which document was open, and what was chosen on the map. */
    private val saved: SavedStateHandle,
    private val computing: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    private val _state = MutableStateFlow(
        TrekUiState(
            layer = saved.get<String>(LAYER)?.let { name -> MapLayer.entries.find { it.name == name } } ?: MapLayer.IGN,
            contours = saved[CONTOURS] ?: false,
            flat = saved[FLAT] ?: false,
            fullscreen = saved[FULLSCREEN] ?: false,
        ),
    )
    val state: StateFlow<TrekUiState> = _state.asStateFlow()

    /** Sample touched in the profile. Apart from the rest, as it changes with every move of the finger. */
    private val _hovered = MutableStateFlow<Int?>(null)
    val hovered: StateFlow<Int?> = _hovered.asStateFlow()

    private var running: Job? = null
    private var retried: () -> Unit = {}
    private val restored: Job

    init {
        restored = viewModelScope.launch {
            val settings = readVertigo(texts.read(VERTIGO_KEY))
            // Kept for the next hikes too: someone who wants a clear view of the drop wants it each time
            val plants = texts.read(PLANTS_KEY) != "off"
            _state.update { it.copy(settings = settings, plants = plants) }
        }
        viewModelScope.launch {
            restored.join()
            val settings = state.map { it.settings }.distinctUntilChanged()
            launch { settings.drop(1).conflate().collect { texts.write(VERTIGO_KEY, writeVertigo(it)) } }
            settings.collectLatest(::rescore)
        }
        viewModelScope.launch {
            val seen = texts.read(NEWS_KEY)
            val news = unseenReleases(seen)
            // A first visit is remembered at once; news only when the person closes them
            if (news.isNotEmpty()) _state.update { it.copy(news = News(news, updated = true)) } else markNewsSeen()
        }
        when (val uri = saved.get<String>(SOURCE)) {
            null -> Unit
            EXAMPLE -> open(TrekSource.Example, restoring = true)
            else -> open(TrekSource.Document(uri), restoring = true)
        }
    }

    fun open(source: TrekSource) {
        // Another app may send a hike at any time: its name, its progress and its sections must be seen
        setFullscreen(false)
        open(source, restoring = false)
    }

    /** The last hike asked for, once more. */
    fun retry() = retried()

    private fun open(source: TrekSource, restoring: Boolean) {
        running?.cancel()
        retried = { open(source, restoring) }
        _state.update { it.copy(loading = Loading(), error = null) }
        running = viewModelScope.launch {
            val run = coroutineContext.job
            try {
                restored.join()
                val file = documents.read(source)
                val analysis = loader.load(file.bytes) { p ->
                    val ratio = (p.step.ordinal + p.ratio.coerceIn(0.0, 1.0)) / AnalysisStep.entries.size
                    // A cancelled run may still report for a moment
                    _state.update { if (run.isActive && it.loading != null) it.copy(loading = Loading(p.step, ratio)) else it }
                }
                val (settings, scored) = scoreNow(analysis)
                show(OpenTrek(analysis, file.name, file.bytes), scored, restoring)
                if (state.value.settings != settings) rescore(state.value.settings)
                saved[SOURCE] = (source as? TrekSource.Document)?.uri ?: EXAMPLE
                documents.keep(source, file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A document that cannot be reopened must not come back at each start
                if (restoring) saved.remove<String>(SOURCE)
                _state.update { it.copy(loading = null, error = errorOf(e)) }
            } catch (_: OutOfMemoryError) {
                // Small phones give little. Opened again at the next start, the same hike would fail each time
                if (restoring) saved.remove<String>(SOURCE)
                _state.update { it.copy(loading = null, error = TrekError.MEMORY) }
            }
        }
    }

    private suspend fun scoreNow(analysis: TrekAnalysis): Pair<VertigoSettings, ScoredTrek> {
        val settings = state.value.settings
        return settings to withContext(computing) { scorer.score(analysis, settings) }
    }

    private suspend fun rescore(settings: VertigoSettings) {
        val trek = state.value.trek ?: return
        val scored = withContext(computing) { scorer.score(trek.analysis, settings) }
        _state.update { if (it.trek === trek && it.settings == settings) it.copy(scored = scored) else it }
    }

    private fun show(trek: OpenTrek, scored: ScoredTrek, restoring: Boolean) {
        // Nothing is chosen for the person: a hike opens on the whole trail
        val chosen = saved.get<String>(SELECTED).takeIf { restoring }?.let { id -> scored.sections.find { it.id == id } }
        _hovered.value = null
        _state.update {
            it.copy(
                loading = null, trek = trek, scored = scored, selectedId = chosen?.id, selectedPeak = chosen?.peak,
                move = chosen?.let(MapMove::ToSection),
            )
        }
        if (!restoring) saved.remove<String>(SELECTED)
    }

    private fun errorOf(e: Exception) = when (e) {
        is GpxException -> when (e.code) {
            GpxErrorCode.INVALID -> TrekError.INVALID
            GpxErrorCode.EMPTY -> TrekError.EMPTY
            GpxErrorCode.TOO_SHORT -> TrekError.TOO_SHORT
            GpxErrorCode.TOO_LONG -> TrekError.TOO_LONG
        }
        is FileTooBigException -> TrekError.SIZE
        is UnreadableFileException -> TrekError.UNREADABLE
        else -> TrekError.NETWORK
    }

    fun select(id: String) {
        val section = state.value.sections.find { it.id == id } ?: return
        saved[SELECTED] = id
        _state.update { it.copy(selectedId = id, selectedPeak = section.peak, move = MapMove.ToSection(section)) }
    }

    /** Back to the whole trail. */
    fun showWhole() = unselect(MapMove.Whole())

    /** Leaves the section without moving the map: the person may be looking around it. */
    fun unselect() {
        if (state.value.selectedId != null) unselect(MapMove.Stay())
    }

    private fun unselect(move: MapMove) {
        saved.remove<String>(SELECTED)
        _state.update { it.copy(selectedId = null, selectedPeak = null, move = move) }
    }

    /** [step] is 1 or -1. Goes round at both ends. */
    fun selectNext(step: Int) {
        val (sections, selected) = state.value.let { it.sections to it.selected }
        if (sections.isEmpty()) return
        val i = sections.indexOf(selected)
        val next = if (i < 0) (if (step > 0) 0 else sections.lastIndex) else (i + step).mod(sections.size)
        select(sections[next].id)
    }

    /** Sends the map to a stretch of the trail, without choosing a section. */
    fun visit(from: Int, to: Int = from) = _state.update { it.copy(move = MapMove.ToSamples(from, to)) }

    fun hover(sample: Int?) {
        _hovered.value = sample
    }

    fun applyPreset(preset: PresetKey) = _state.update { it.copy(settings = presetSettings(preset)) }

    fun setWeight(factor: FactorKey, weight: Double) = _state.update {
        it.copy(settings = it.settings.copy(weights = it.settings.weights + (factor to weight.coerceIn(0.0, 1.0))))
    }

    fun setLayer(layer: MapLayer) {
        saved[LAYER] = layer.name
        _state.update { it.copy(layer = layer) }
    }

    fun setContours(shown: Boolean) {
        saved[CONTOURS] = shown
        _state.update { it.copy(contours = shown) }
    }

    fun setPlants(shown: Boolean) {
        _state.update { it.copy(plants = shown) }
        viewModelScope.launch { texts.write(PLANTS_KEY, if (shown) "on" else "off") }
    }

    fun setFlat(flat: Boolean) {
        saved[FLAT] = flat
        _state.update { it.copy(flat = flat) }
    }

    fun setFullscreen(on: Boolean) {
        saved[FULLSCREEN] = on
        _state.update { it.copy(fullscreen = on) }
    }

    fun showNews() = _state.update { it.copy(news = News(RELEASES, updated = false)) }

    fun closeNews() {
        _state.update { it.copy(news = null) }
        viewModelScope.launch { markNewsSeen() }
    }

    private suspend fun markNewsSeen() = texts.write(NEWS_KEY, RELEASES.first().id.toString())

    private companion object {
        const val SOURCE = "source"
        const val EXAMPLE = "example"
        const val SELECTED = "selected"
        const val LAYER = "layer"
        const val CONTOURS = "contours"
        const val FLAT = "flat"
        const val FULLSCREEN = "fullscreen"
    }
}
