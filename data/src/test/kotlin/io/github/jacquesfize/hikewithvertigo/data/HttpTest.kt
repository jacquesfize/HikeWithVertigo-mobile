package io.github.jacquesfize.hikewithvertigo.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val TILE = "https://maps.test/1/2/3.png"

class HttpTest {
    private var web: FakeWeb? = null
    private fun web(answer: (Asked) -> MockResponse) = FakeWeb(answer).also { web = it }
    /** Gives these answers in turn, the last one for ever. */
    private fun web(vararg answers: MockResponse): FakeWeb {
        var next = 0
        return web { answers[minOf(next++, answers.lastIndex)] }
    }
    private suspend fun Http.load(url: String = TILE, retry: Boolean = false, absent: Set<Int> = emptySet()) =
        get(url, 2000, retry, absent) { it.decodeToString() }

    @AfterTest fun close() { web?.close() }

    @Test fun namesTheAppAndNothingElse() = runBlocking {
        val web = web(text("ok"))
        web.http().load()
        web.http().post("https://osm.test/api", mapOf("data" to "a b"), 2000) { }
        for (one in web.asked) {
            assertEquals(listOf("HikeWithVertigo-Android/1.2"), one.request.headers.values("User-Agent"))
            assertNull(one.request.headers["Referer"])
            assertNull(one.request.headers["From"])
        }
        assertEquals("data=a%20b", web.asked[1].request.body!!.utf8().replace("+", "%20"))
    }

    @Test fun retriesOnceForFaultsThatMayPass() = runBlocking {
        for (code in listOf(500, 503, 429)) {
            web(status(code), text("ok")).use { assertEquals("ok", it.http().load(retry = true)) }
            web(status(code)).use {
                assertEquals(code, assertFailsWith<HttpException> { it.http().load(retry = true) }.status)
                assertEquals(2, it.asked.size)
            }
        }
    }

    @Test fun doesNotRetryWhatIsLasting() = runBlocking {
        for (code in listOf(400, 403, 404)) web(status(code)).use {
            assertFailsWith<HttpException> { it.http().load(retry = true) }
            assertEquals(1, it.asked.size)
        }
        val offline = web(status(503))
        assertFailsWith<HttpException> { offline.http(offline = true).load(retry = true) }
        assertEquals(1, offline.asked.size)
    }

    @Test fun retriesAfterANetworkFault() = runBlocking {
        val web = web(text("ok"))
        val http = web.http()
        web.close()
        val start = System.nanoTime()
        assertFailsWith<IOException> { http.load(retry = true) }
        assertTrue(System.nanoTime() - start >= 400_000_000)
    }

    @Test fun limitsEachTryReadingIncluded() = runBlocking {
        val slow = MockResponse.Builder().body("too late").bodyDelay(5, TimeUnit.SECONDS).build()
        val web = web(slow, text("ok"))
        assertEquals("ok", web.http().get(TILE, 300) { it.decodeToString() })
        web.close()
        val always = web(slow)
        withTimeout(3000) {
            assertFailsWith<InterruptedIOException> { always.http().get(TILE, 300) { } }
        }
        assertEquals(2, always.asked.size)
    }

    @Test fun cancellingClosesTheCall() = runBlocking {
        val asked = CompletableDeferred<Unit>()
        val web = web { asked.complete(Unit); MockResponse.Builder().headersDelay(5, TimeUnit.SECONDS).build() }
        val job = async(Dispatchers.Default) { web.http().get(TILE, 60_000) { } }
        asked.await()
        assertEquals(1, web.client.dispatcher.runningCallsCount())
        withTimeout(2000) {
            job.cancelAndJoin()
            while (web.client.dispatcher.runningCallsCount() > 0) delay(5)
        }
        assertFailsWith<CancellationException> { job.await() }
        assertEquals(1, web.asked.size)
    }

    @Test fun keepsADiskCacheWhenAsked() = runBlocking {
        val dir = File.createTempFile("http", "").apply { delete() }
        try {
            val web = web(MockResponse.Builder().body("tile").addHeader("Cache-Control: max-age=3600").build())
            val client = web.client.newBuilder().cache(okhttp3.Cache(dir, 1_000_000)).build()
            val http = Http("1.2", { false }, NoAnswers, null, client, Limits())
            repeat(2) { assertEquals("tile", http.load()) }
            assertEquals(1, web.asked.size)
            client.cache!!.close()
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun answersFromTheSavedHikeWithoutNetwork() = runBlocking {
        var up = true
        val web = web { if (up) text("tile") else status(503) }
        val saved = MemoryAnswers()
        val http = web.http(store = saved)
        assertEquals("tile", http.load())
        assertEquals(0, saved.stored, "never saved while only viewing")
        assertEquals("tile", http.recording(saved).load())
        up = false
        val before = web.asked.size
        assertEquals("tile", http.load())
        assertEquals(before, web.asked.size)
        assertFailsWith<HttpException> { http.load("$TILE?other") }
        assertEquals(listOf(1, 0, 4), listOf(saved.stored, saved.missing, saved.bytes.toInt()))
    }

    @Test fun remembersAbsentTilesButCountsRealFaults() = runBlocking {
        val web = web(status(404), status(503))
        val saved = MemoryAnswers()
        val recording = web.http(store = saved).recording(saved)
        assertFailsWith<HttpException> { recording.load(absent = setOf(404)) }
        assertFailsWith<HttpException> { recording.load("$TILE?busy", absent = setOf(404)) }
        assertEquals(listOf(1, 1), listOf(saved.stored, saved.missing))
        // Answered by the saved 404, not by the 503 of the server
        assertEquals(404, assertFailsWith<HttpException> { web.http(store = saved).load(absent = setOf(404)) }.status)
        assertEquals(2, web.asked.size)
    }

    @Test fun doesNotSaveWhatCannotBeRead() = runBlocking {
        val saved = MemoryAnswers()
        val http = web(text("<error/>")).http().recording(saved)
        assertFailsWith<IllegalStateException> { http.get(TILE, 1000, retry = false) { error("bad") } }
        assertEquals(listOf(0, 1), listOf(saved.stored, saved.missing))
    }

    @Test fun reportsAFullStorageAndSurvivesABrokenOne() = runBlocking {
        val web = web(text("tile"))
        val full = object : AnswerRecorder {
            override suspend fun keep(url: String, answer: StoredAnswer) = throw IOException("full")
            override fun fail(url: String) = Unit
        }
        assertEquals("full", assertFailsWith<IOException> { web.http().recording(full).load(retry = true) }.message)
        assertEquals(1, web.asked.size)
        assertEquals("tile", web.http(store = { throw IOException("broken") }).load())
    }
}
