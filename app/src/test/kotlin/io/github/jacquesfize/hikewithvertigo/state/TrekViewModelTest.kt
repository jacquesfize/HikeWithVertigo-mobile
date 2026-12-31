package io.github.jacquesfize.hikewithvertigo.state

import androidx.lifecycle.SavedStateHandle
import io.github.jacquesfize.hikewithvertigo.core.AnalysisProgress
import io.github.jacquesfize.hikewithvertigo.core.AnalysisStep
import io.github.jacquesfize.hikewithvertigo.core.FactorKey
import io.github.jacquesfize.hikewithvertigo.core.GpxErrorCode
import io.github.jacquesfize.hikewithvertigo.core.GpxException
import io.github.jacquesfize.hikewithvertigo.core.MapLayer
import io.github.jacquesfize.hikewithvertigo.core.PresetKey
import io.github.jacquesfize.hikewithvertigo.core.ScoredTrek
import io.github.jacquesfize.hikewithvertigo.core.explainPoint
import io.github.jacquesfize.hikewithvertigo.core.fixtureTrek
import io.github.jacquesfize.hikewithvertigo.core.presetSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame

/** Invented trek: a section disappears once nothing that makes it hard bothers the person any more. */
private val fakeScorer = Scorer { _, settings ->
    val all = fixtureTrek().second
    ScoredTrek(all.scores, all.levels, all.sections.filter { s -> s.reasons.any { settings.weights.getValue(it.factor) > 0 } })
}

@OptIn(ExperimentalCoroutinesApi::class)
class TrekViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)

    @BeforeTest fun before() = Dispatchers.setMain(dispatcher)
    @AfterTest fun after() = Dispatchers.resetMain()

    private class Texts(val map: MutableMap<String, String> = mutableMapOf()) : SavedTexts {
        override suspend fun read(key: String) = map[key]
        override suspend fun write(key: String, value: String) { map[key] = value }
    }
    private class Files : Documents {
        val read = mutableListOf<TrekSource>()
        var kept: TrekSource? = null
        var fault: Exception? = null
        override suspend fun read(source: TrekSource): GpxFile {
            read += source
            fault?.let { throw it }
            return GpxFile("trail.gpx", "<gpx/>".toByteArray())
        }
        override suspend fun keep(source: TrekSource, file: GpxFile) { kept = source }
    }

    private val texts = Texts()
    private val files = Files()
    private val document = TrekSource.Document("content://some/trail")
    private fun model(
        saved: SavedStateHandle = SavedStateHandle(), loader: TrekLoader = TrekLoader { _, _ -> fixtureTrek().first }, scorer: Scorer = fakeScorer,
    ) = TrekViewModel(files, loader, scorer, ::explainPoint, texts, saved, dispatcher)

    @Test fun opensATrekOnTheWholeTrailWithNothingSelected() = scope.runTest {
        val model = model()
        assertNull(model.state.value.trek)
        model.open(document)
        assertNotNull(model.state.value.loading)
        advanceUntilIdle()
        val state = model.state.value
        assertNull(state.loading)
        assertEquals("Fixture", state.trek?.name)
        assertNull(state.selected)
        assertNull(state.move)
        assertEquals(420.0, state.exposedLength)
        assertEquals(document, files.kept)
    }

    @Test fun reportsTheStepAndTheShareOfTheWholeWork() = scope.runTest {
        val gate = CompletableDeferred<Unit>()
        val model = model(loader = { _, onProgress ->
            onProgress(AnalysisProgress(AnalysisStep.OSM, 0.5))
            gate.await()
            fixtureTrek().first
        })
        model.open(document)
        advanceUntilIdle()
        assertEquals(Loading(AnalysisStep.OSM, 0.5), model.state.value.loading)
        gate.complete(Unit)
        advanceUntilIdle()
        assertNull(model.state.value.loading)
    }

    @Test fun keepsThePreviousTrekWhenTheNextOneFails() = scope.runTest {
        var fault: Throwable? = null
        val model = model(loader = { _, _ -> fault?.let { throw it } ?: fixtureTrek().first })
        model.open(document)
        advanceUntilIdle()
        val trek = model.state.value.trek
        val expected = mapOf(
            GpxException(GpxErrorCode.TOO_LONG) to TrekError.TOO_LONG, IOException() to TrekError.NETWORK, IllegalStateException() to TrekError.NETWORK,
            OutOfMemoryError() to TrekError.MEMORY,
        )
        for ((thrown, error) in expected) {
            fault = thrown
            model.open(TrekSource.Example)
            advanceUntilIdle()
            assertEquals(error, model.state.value.error)
            assertSame(trek, model.state.value.trek)
            assertEquals(document, files.kept)
        }
        files.fault = FileTooBigException()
        model.open(TrekSource.Example)
        advanceUntilIdle()
        assertEquals(TrekError.SIZE, model.state.value.error)
    }

    @Test fun triesTheSameHikeAgain() = scope.runTest {
        var fault: Exception? = IOException()
        val saved = SavedStateHandle()
        val model = model(saved, loader = { _, _ -> fault?.let { throw it } ?: fixtureTrek().first })
        model.retry()
        model.open(document)
        advanceUntilIdle()
        assertEquals(TrekError.NETWORK, model.state.value.error)
        fault = null
        model.retry()
        advanceUntilIdle()
        assertNull(model.state.value.error)
        assertEquals("Fixture", model.state.value.trek?.name)
        assertEquals(List(2) { document }, files.read.toList<TrekSource>())
    }

    @Test fun leavesFullScreenForAnotherHikeOnly() = scope.runTest {
        val saved = SavedStateHandle()
        val model = model(saved)
        model.open(document)
        advanceUntilIdle()
        model.setFullscreen(true)
        assertEquals(true, model(saved).also { advanceUntilIdle() }.state.value.fullscreen)
        model.open(TrekSource.Example)
        assertEquals(false, model.state.value.fullscreen)
    }

    @Test fun onlyTheLastFileChosenIsShown() = scope.runTest {
        val gates = List(2) { CompletableDeferred<Unit>() }
        var calls = 0
        val model = model(loader = { _, onProgress ->
            val call = calls++
            try {
                gates[call].await()
            } finally {
                // As a request that ends late would do
                onProgress(AnalysisProgress(AnalysisStep.METRICS, 1.0))
            }
            fixtureTrek().first.copy(name = "Trek $call")
        })
        model.open(document)
        advanceUntilIdle()
        model.open(TrekSource.Example)
        advanceUntilIdle()
        assertEquals(Loading(), model.state.value.loading)
        gates.forEach { it.complete(Unit) }
        advanceUntilIdle()
        assertEquals("Trek 1", model.state.value.trek?.name)
    }

    @Test fun savesTheSettingsAndScoresAgain() = scope.runTest {
        val model = model()
        model.open(document)
        advanceUntilIdle()
        model.applyPreset(PresetKey.VERY)
        model.setWeight(FactorKey.RIDGE, 0.0)
        advanceUntilIdle()
        assertEquals(listOf("120-150"), model.state.value.sections.map { it.id })
        assertEquals(true, model.state.value.adjusted)
        assertEquals(model.state.value.settings, readVertigo(texts.map[VERTIGO_KEY]))
        assertEquals(model.state.value.settings, model().also { advanceUntilIdle() }.state.value.settings)
    }

    @Test fun usesTheSavedSettingsForTheFirstScore() = scope.runTest {
        texts.map[VERTIGO_KEY] = writeVertigo(presetSettings(PresetKey.UNEASY))
        val used = mutableListOf<PresetKey>()
        val model = model(scorer = { trek, settings ->
            used += settings.preset
            fakeScorer.score(trek, settings)
        })
        model.open(document)
        advanceUntilIdle()
        assertEquals(setOf(PresetKey.UNEASY), used.toSet())
    }

    @Test fun keepsTheSectionHoldingThePeakWhenASliderResizesIt() = scope.runTest {
        val all = fixtureTrek().second
        val model = model(scorer = { _, settings ->
            if (settings.preset == PresetKey.SENSITIVE) all
            else ScoredTrek(all.scores, all.levels, all.sections.map { it.copy(id = "wider ${it.id}", start = it.start - 5) })
        })
        model.open(document)
        advanceUntilIdle()
        model.select("220-232")
        model.applyPreset(PresetKey.VERY)
        advanceUntilIdle()
        assertEquals("wider 220-232", model.state.value.selected?.id)
    }

    @Test fun goesRoundTheSectionsAndMovesTheMapEachTime() = scope.runTest {
        val model = model()
        model.selectNext(1)
        assertNull(model.state.value.selected)
        model.open(document)
        advanceUntilIdle()
        model.selectNext(1)
        assertEquals("120-150", model.state.value.selected?.id)
        model.selectNext(1)
        assertEquals("220-232", model.state.value.selected?.id)
        model.selectNext(1)
        assertEquals("120-150", model.state.value.selected?.id)
        val move = assertIs<MapMove.ToSection>(model.state.value.move)
        model.select("120-150")
        assertNotSame<MapMove?>(move, model.state.value.move)
        model.showWhole()
        assertNull(model.state.value.selected)
        assertIs<MapMove.Whole>(model.state.value.move)
        model.selectNext(-1)
        assertEquals("220-232", model.state.value.selected?.id)
    }

    @Test fun leavesASectionWithoutMovingTheMap() = scope.runTest {
        val model = model()
        model.open(document)
        advanceUntilIdle()
        // Tapping beside the trail with nothing chosen changes nothing
        model.unselect()
        assertNull(model.state.value.move)
        model.select("220-232")
        model.unselect()
        assertNull(model.state.value.selected)
        assertIs<MapMove.Stay>(model.state.value.move)
    }

    @Test fun opensTheSameDocumentAgainAfterTheSystemStoppedTheApp() = scope.runTest {
        val saved = SavedStateHandle()
        val first = model(saved)
        first.open(document)
        advanceUntilIdle()
        first.select("220-232")
        first.setLayer(MapLayer.PHOTO)
        first.setContours(true)
        first.setFlat(true)
        files.read.clear()

        val second = model(saved)
        advanceUntilIdle()
        assertEquals(listOf<TrekSource>(document), files.read)
        val state = second.state.value
        assertEquals("220-232", state.selected?.id)
        assertIs<MapMove.ToSection>(state.move)
        assertEquals(MapLayer.PHOTO to true, state.layer to state.contours)
        assertEquals(true, state.flat)

        second.unselect()
        assertNull(model(saved).also { advanceUntilIdle() }.state.value.selected)
    }

    @Test fun remembersWhetherTreesAreWanted() = scope.runTest {
        val model = model().also { advanceUntilIdle() }
        assertEquals(true, model.state.value.plants)
        model.setPlants(false)
        advanceUntilIdle()
        assertEquals(false, model().also { advanceUntilIdle() }.state.value.plants)
    }

    @Test fun doesNotInsistOnADocumentThatIsGone() = scope.runTest {
        val saved = SavedStateHandle()
        model(saved).open(document)
        advanceUntilIdle()
        files.fault = UnreadableFileException()
        assertEquals(TrekError.UNREADABLE, model(saved).also { advanceUntilIdle() }.state.value.error)
        files.read.clear()
        assertNull(model(saved).also { advanceUntilIdle() }.state.value.error)
        assertEquals(emptyList(), files.read)
    }

    @Test fun showsNewsOnceAfterAnUpdateAndNeverOnAFirstVisit() = scope.runTest {
        assertNull(model().also { advanceUntilIdle() }.state.value.news)
        assertEquals(RELEASES.first().id.toString(), texts.map[NEWS_KEY])
        texts.map[NEWS_KEY] = "0"
        val model = model()
        advanceUntilIdle()
        assertEquals(true, model.state.value.news?.updated)
        model.closeNews()
        advanceUntilIdle()
        assertNull(model().also { advanceUntilIdle() }.state.value.news)
    }
}
