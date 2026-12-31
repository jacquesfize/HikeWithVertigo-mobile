package io.github.jacquesfize.hikewithvertigo.data

/** An answer of a map or terrain service, kept as it came. "Nothing here" (404) is an answer too. */
class StoredAnswer(val status: Int, val body: ByteArray)

/** Answers kept on the device. Read before the network. */
fun interface AnswerStore {
    suspend fun read(url: String): StoredAnswer?
    /** This answer turned out to be unreadable: it must not hide the network any more. */
    suspend fun forget(url: String) {}
}

object NoAnswers : AnswerStore {
    override suspend fun read(url: String): StoredAnswer? = null
}

/** Receives what goes through [Http] while a hike is being saved. Called from several threads. */
interface AnswerRecorder {
    /**
     * Only called with answers that could be read. When it throws, the request fails without another try.
     * Loaders survive a few failed requests, so on a full storage the recorder must also stop the saving itself.
     */
    suspend fun keep(url: String, answer: StoredAnswer)
    /** The address could not be loaded: the saved hike has a gap, unless a later try succeeds. */
    fun fail(url: String)
}

/** Keeps answers in memory, for tests and previews. */
class MemoryAnswers : AnswerStore, AnswerRecorder {
    private val kept = mutableMapOf<String, StoredAnswer>()
    private val failed = mutableSetOf<String>()

    val stored get() = synchronized(this) { kept.size }
    val missing get() = synchronized(this) { failed.size }
    val bytes get() = synchronized(this) { kept.values.sumOf { it.body.size.toLong() } }

    override suspend fun read(url: String) = synchronized(this) { kept[url] }

    override suspend fun keep(url: String, answer: StoredAnswer): Unit = synchronized(this) {
        failed -= url
        if (url !in kept) kept[url] = answer
    }

    override fun fail(url: String): Unit = synchronized(this) {
        if (url !in kept) failed += url
    }
}
