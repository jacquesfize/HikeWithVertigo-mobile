package io.github.jacquesfize.hikewithvertigo.exports

import androidx.lifecycle.SavedStateHandle
import io.github.jacquesfize.hikewithvertigo.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ExportsModelTest {
    @get:Rule val temporary = TemporaryFolder()
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private var time = 10_000_000_000L
    private val folder by lazy { File(temporary.root, "exports") }
    private val files by lazy { ExportFiles(folder) { time } }
    private val saved = SavedStateHandle()
    private fun model() = ExportsModel(files, saved, dispatcher)
    private fun left() = folder.walk().filter { it.isFile }.map { it.name }.toList()

    @BeforeTest fun before() = Dispatchers.setMain(dispatcher)
    @AfterTest fun after() = Dispatchers.resetMain()

    @Test fun makesTheFileThenSavesItAndLeavesNothingBehind() = scope.runTest {
        val model = model()
        model.start(ExportKind.GPX, share = false, "Dent de Crolles") { it.write("trail".toByteArray()); true }
        assertEquals(R.string.exports_making_gpx, model.state.value.work)
        advanceUntilIdle()
        val ready = assertNotNull(model.state.value.ready)
        assertEquals("dent-de-crolles-vertigo.gpx", ready.file.name)
        model.handed(ready)
        assertFalse(model.state.value.busy)
        val out = ByteArrayOutputStream()
        // The process may have ended behind the picker
        val next = model()
        next.save { out }
        advanceUntilIdle()
        assertEquals("trail", out.toString())
        assertEquals(R.string.exports_saved, next.state.value.message)
        assertEquals(emptyList(), left())
    }

    @Test fun makesOneExportAtATime() = scope.runTest {
        val gate = CompletableDeferred<Unit>()
        val model = model()
        var second = false
        model.start(ExportKind.REPORT, share = true, "a") { gate.await(); true }
        advanceUntilIdle()
        model.start(ExportKind.IMAGE, share = true, "a") { second = true; true }
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(ExportKind.REPORT, model.state.value.ready?.kind)
        assertFalse(second)
    }

    @Test fun tellsWhatFailedAndCanStartAgain() = scope.runTest {
        val model = model()
        for ((kind, message) in listOf(
            ExportKind.GPX to R.string.exports_gpx_failed, ExportKind.REPORT to R.string.exports_report_failed, ExportKind.IMAGE to R.string.exports_image_failed,
        )) {
            model.start(kind, share = false, "a") { it.write(1); throw if (kind == ExportKind.IMAGE) NoMapException() else IOException() }
            advanceUntilIdle()
            assertEquals(ExportsState(message = message, failed = true), model.state.value)
            assertEquals(emptyList(), left())
        }
        model.start(ExportKind.REPORT, share = false, "a") { throw OutOfMemoryError() }
        advanceUntilIdle()
        assertTrue(model.state.value.failed)
    }

    @Test fun saysWhenTheReportHasNoMapEvenOnceSaved() = scope.runTest {
        val model = model()
        model.start(ExportKind.REPORT, share = false, "a") { false }
        advanceUntilIdle()
        model.handed(model.state.value.ready!!)
        assertTrue(model.state.value.withoutMap)
        model.save { ByteArrayOutputStream() }
        advanceUntilIdle()
        assertTrue(model.state.value.withoutMap)
    }

    @Test fun forgetsTheFileWhenThePersonChangesTheirMind() = scope.runTest {
        val model = model()
        model.start(ExportKind.GPX, share = false, "a") { true }
        advanceUntilIdle()
        model.handed(model.state.value.ready!!)
        model.save(null)
        advanceUntilIdle()
        assertEquals(ExportsState(), model.state.value)
        assertEquals(emptyList(), left())
    }

    @Test fun reportsAPlaceThatCannotBeWritten() = scope.runTest {
        for (open in listOf({ null }, { throw SecurityException() })) {
            val model = model()
            model.start(ExportKind.GPX, share = false, "a") { true }
            advanceUntilIdle()
            model.handed(model.state.value.ready!!)
            model.save(open)
            advanceUntilIdle()
            assertEquals(ExportsState(message = R.string.exports_save_failed, failed = true), model.state.value)
        }
    }

    @Test fun keepsASharedFileForAWhileOnly() = scope.runTest {
        val first = files.create("a.gpx") { it.write(1) }
        val second = files.create("a.gpx") { it.write(2) }
        assertNotEquals(first, second)
        assertEquals(1, first.readBytes().single())
        time += 30 * 60_000
        files.clean()
        assertTrue(first.exists())
        time += 31 * 60_000
        model()
        advanceUntilIdle()
        assertEquals(emptyList(), left())
    }

    @Test fun deletesNothingOutsideItsFolder() = scope.runTest {
        val other = File(temporary.newFolder("other"), "kept.txt").apply { writeText("x") }
        files.delete(other)
        assertTrue(other.exists())
        assertFailsWith<IOException> { files.create("a") { throw IOException() } }
        assertNull(folder.listFiles()?.firstOrNull())
    }
}
