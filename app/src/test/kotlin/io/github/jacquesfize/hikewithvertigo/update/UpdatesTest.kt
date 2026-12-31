package io.github.jacquesfize.hikewithvertigo.update

import io.github.jacquesfize.hikewithvertigo.state.SavedTexts
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import java.io.File
import java.io.IOException
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class UpdatesTest {
    private val texts = object : SavedTexts {
        val map = mutableMapOf<String, String>()
        override suspend fun read(key: String) = map[key]
        override suspend fun write(key: String, value: String) { map[key] = value }
    }
    private val releases = object : Releases {
        var last: AppVersion? = version("0.4.0")
        var broken = false
        var checks = 0
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun latest(): AppVersion? {
            checks++
            if (broken) throw IOException()
            return last
        }
        override suspend fun download(version: AppVersion, to: File) {
            gate?.await()
            if (broken) throw IOException()
        }
    }
    private var hiking = false
    private var day = LocalDate.of(2027, 1, 1)
    private fun version(name: String) = AppVersion(name, "https://example.org/$name.apk", "00")
    private fun TestScope.updates() = Updates(releases, texts, File("updates"), "0.3.0", { hiking }, { false }, backgroundScope) { day }
    private fun Updates.step() = state.value.step

    @Test fun proposesANewVersionOnOpening() = runTest {
        val updates = updates()
        updates.onOpen()
        testScheduler.runCurrent()
        assertTrue(updates.state.value.shown)
        assertEquals(UpdateStep.Available(version("0.4.0")), updates.step())
    }

    @Test fun looksOnceADayAndSaysNothingWhenUpToDate() = runTest {
        releases.last = version("0.3.0")
        repeat(2) {
            val updates = updates()
            updates.onOpen()
            testScheduler.runCurrent()
            assertFalse(updates.state.value.shown)
        }
        assertEquals(1, releases.checks)
        day = day.plusDays(1)
        updates().onOpen()
        testScheduler.runCurrent()
        assertEquals(2, releases.checks)
    }

    @Test fun neverLooksByItselfDuringAHikeOrWhenTurnedOff() = runTest {
        hiking = true
        updates().onOpen()
        testScheduler.runCurrent()
        hiking = false
        updates().setDaily(false)
        testScheduler.runCurrent()
        updates().onOpen()
        testScheduler.runCurrent()
        assertEquals(0, releases.checks)
    }

    @Test fun aDeclinedVersionIsOnlyShownWhenAskedFor() = runTest {
        updates().run { onOpen(); testScheduler.runCurrent(); close() }
        testScheduler.runCurrent()
        day = day.plusDays(1)
        val updates = updates()
        updates.onOpen()
        testScheduler.runCurrent()
        assertFalse(updates.state.value.shown)
        updates.open()
        assertTrue(updates.state.value.shown)
        assertIs<UpdateStep.Available>(updates.step())
        // The next one is proposed again
        releases.last = version("0.5.0")
        day = day.plusDays(1)
        val later = updates()
        later.onOpen()
        testScheduler.runCurrent()
        assertTrue(later.state.value.shown)
    }

    @Test fun downloadsThenHandsOverOnce() = runTest {
        val updates = updates()
        updates.open()
        testScheduler.runCurrent()
        updates.download(version("0.4.0"))
        testScheduler.runCurrent()
        val ready = assertIs<UpdateStep.Ready>(updates.step())
        assertFalse(ready.handed)
        updates.handed(ready, opened = true)
        assertTrue(assertIs<UpdateStep.Ready>(updates.step()).handed)
    }

    @Test fun closingStopsTheDownload() = runTest {
        releases.gate = CompletableDeferred()
        val updates = updates()
        updates.open()
        testScheduler.runCurrent()
        updates.download(version("0.4.0"))
        testScheduler.runCurrent()
        updates.close()
        releases.gate!!.complete(Unit)
        testScheduler.runCurrent()
        assertIs<UpdateStep.Available>(updates.step())
        assertFalse(updates.state.value.shown)
    }

    @Test fun triesAgainWhatFailed() = runTest {
        releases.broken = true
        val updates = updates()
        updates.open()
        testScheduler.runCurrent()
        assertEquals(UpdateStep.Failed(), updates.step())
        assertNull(texts.map[CHECKED_KEY])
        releases.broken = false
        updates.retry()
        testScheduler.runCurrent()
        assertIs<UpdateStep.Available>(updates.step())
    }

    @Test fun comparesVersionsAsNumbers() {
        assertTrue(isNewer("0.10.0", "0.9.0"))
        assertTrue(isNewer("1.0", "0.9.9"))
        assertTrue(isNewer("0.3.1", "0.3"))
        assertFalse(isNewer("0.3.0", "0.3.0"))
        assertFalse(isNewer("0.2.9", "0.3.0"))
        assertFalse(isNewer("beta", "0.3.0"))
    }

    private val downloads = "https://github.com/jacquesfize/HikeWithVertigo-mobile/releases/download/v0.4.0"
    private fun release(url: String = "$downloads/a.apk", digest: String = "\"sha256:AB\"") = """{"tag_name":"v0.4.0","assets":[
        {"name":"a.apk.sha256","browser_download_url":"$downloads/a.apk.sha256","digest":"sha256:cd"},
        {"name":"a.apk","browser_download_url":"$url","digest":$digest}]}"""

    @Test fun readsTheAnswerOfGitHub() {
        assertEquals(AppVersion("0.4.0", "$downloads/a.apk", "ab"), readRelease(release()))
        // The APK is not built yet, comes from elsewhere, or cannot be checked
        assertNull(readRelease("""{"tag_name":"v0.4.0","assets":[]}"""))
        assertNull(readRelease(release(url = "https://example.org/a.apk")))
        assertNull(readRelease(release(digest = "null")))
        assertFailsWith<IOException> { readRelease("<html>") }
    }

    @Test fun hashesAsGitHubDoes() =
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", sha256("abc".toByteArray()))
}
