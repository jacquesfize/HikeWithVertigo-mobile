package io.github.jacquesfize.hikewithvertigo.data

import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class HttpException(val status: Int) : IOException("HTTP $status")

/** Parallel requests allowed per service. Waiting jobs leave the queue when cancelled. */
internal class Limits {
    val ignHeights = Semaphore(6)
    val terrarium = Semaphore(4)
    val ignMaps = Semaphore(6)
    /** Run by volunteers: https://operations.osmfoundation.org/policies/tiles/ */
    val osmTiles = Semaphore(2)
}

private const val RETRY_DELAY = 400L

/**
 * The only way to the network. Create one for the whole app: the limits and the disk cache are shared by its users.
 * Cancelling the calling coroutine closes the connection.
 */
class Http internal constructor(
    private val version: String,
    private val offline: () -> Boolean,
    private val store: AnswerStore,
    private val recorder: AnswerRecorder?,
    private val client: OkHttpClient,
    internal val limits: Limits,
) {
    private val userAgent = "HikeWithVertigo-Android/$version"

    /**
     * @param offline true when the device surely has no network: trying again would only delay the message.
     * @param cacheDir OkHttp's own cache, which honours the cache headers as the OpenStreetMap tile policy asks.
     *   Not the saved hikes: the system may clear it. Only one [Http] may use a given directory.
     */
    constructor(
        version: String,
        offline: () -> Boolean = { false },
        store: AnswerStore = NoAnswers,
        cacheDir: File? = null,
        cacheBytes: Long = 50L * 1024 * 1024,
    ) : this(version, offline, store, null, defaultClient(cacheDir?.let { Cache(it, cacheBytes) }), Limits())

    /**
     * Same connections and limits, but every answer also goes to the recorder. Build new loaders over it:
     * those already in use answer from memory, and the recorder would miss these answers.
     */
    fun recording(recorder: AnswerRecorder) = Http(version, offline, store, recorder, client, limits)

    /**
     * Reads a map or terrain answer, looked up in the saved hikes first, fully within [timeout] milliseconds
     * per try. Faults that may pass get one more try.
     * @param absent statuses meaning "nothing here", which is an answer worth saving, not a fault.
     *   They still throw [HttpException].
     */
    suspend fun <T> get(
        url: String, timeout: Long, retry: Boolean = true, absent: Set<Int> = emptySet(), read: (ByteArray) -> T,
    ): T = request(Request.Builder().url(url), timeout, retry, absent, url, read)

    /** Sends a form. Never read from the saved hikes, nor recorded. */
    suspend fun <T> post(
        url: String, form: Map<String, String>, timeout: Long, retry: Boolean = true, read: (ByteArray) -> T,
    ): T {
        val body = FormBody.Builder().apply { form.forEach { (name, value) -> add(name, value) } }.build()
        return request(Request.Builder().url(url).post(body), timeout, retry, emptySet(), null, read)
    }

    /** [saved]: address in the saved hikes, null to go straight to the network. */
    private suspend fun <T> request(
        builder: Request.Builder, timeout: Long, retry: Boolean, absent: Set<Int>, saved: String?, read: (ByteArray) -> T,
    ): T {
        val request = builder.header("User-Agent", userAgent).build()
        var triesLeft = if (retry) 2 else 1
        var lookUp = saved != null
        while (true) {
            triesLeft--
            var answer: StoredAnswer? = null
            val kept = if (lookUp) readSaved(saved!!) else null
            val outcome = attempt {
                val found = kept ?: fetch(request, timeout)
                answer = found
                if (found.status !in 200..299) throw HttpException(found.status)
                withContext(Dispatchers.Default) { read(found.body) }
            }
            val fault = outcome.exceptionOrNull()
            val status = (fault as? HttpException)?.status
            if (kept != null && fault != null && status == null) {
                // A saved answer that cannot be read counts as none, and not as a try
                attempt { store.forget(saved!!) }
                lookUp = false
                triesLeft++
                continue
            }
            // Only once read: an unreadable answer must not be saved
            if (saved != null && (fault == null || status in absent)) recorder?.keep(saved, answer!!)
            if (fault == null) return outcome.getOrThrow()
            val permanent = status != null && status < 500 && status != 429
            if (triesLeft == 0 || permanent || offline()) {
                if (saved != null && status !in absent) recorder?.fail(saved)
                throw fault
            }
            delay(RETRY_DELAY)
        }
    }

    /** A broken storage must never prevent the download. */
    private suspend fun readSaved(url: String) = attempt { store.read(url) }.getOrNull()

    private suspend fun fetch(request: Request, timeout: Long): StoredAnswer = suspendCancellableCoroutine { waiting ->
        val call = client.newCall(request)
        // Covers the whole call, reading included
        call.timeout().timeout(timeout, TimeUnit.MILLISECONDS)
        waiting.invokeOnCancellation { call.cancel() }
        call.enqueue(Answering(waiting))
    }

    private class Answering(private val waiting: CancellableContinuation<StoredAnswer>) : Callback {
        override fun onFailure(call: Call, e: IOException) = waiting.resumeWithException(e)
        override fun onResponse(call: Call, response: Response) {
            val answer = try {
                response.use { StoredAnswer(it.code, it.body.bytes()) }
            } catch (e: IOException) {
                return waiting.resumeWithException(e)
            }
            waiting.resume(answer)
        }
    }
}

/** Like runCatching, but lets cancellation through. */
internal inline fun <T> attempt(job: () -> T): Result<T> = try {
    Result.success(job())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

internal fun defaultClient(cache: Cache? = null): OkHttpClient = OkHttpClient.Builder()
    .cache(cache)
    // [Limits] decides. The default of 5 per host would make maps wait for terrain, both on the same IGN host
    .dispatcher(Dispatcher().apply { maxRequestsPerHost = maxRequests })
    // Each call has its own total limit. The default of 10 s without data would give up on a busy IGN
    .connectTimeout(0, TimeUnit.MILLISECONDS)
    .readTimeout(0, TimeUnit.MILLISECONDS)
    .writeTimeout(0, TimeUnit.MILLISECONDS)
    .build()
