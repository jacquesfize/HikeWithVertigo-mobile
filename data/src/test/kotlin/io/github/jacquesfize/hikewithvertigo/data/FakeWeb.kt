package io.github.jacquesfize.hikewithvertigo.data

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okio.Buffer
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream

class Asked(val url: HttpUrl, val request: RecordedRequest)

/** Every host leads to one local server, so that the real addresses are tested. */
class FakeWeb(private val answer: (Asked) -> MockResponse) : AutoCloseable {
    val asked: MutableList<Asked> = Collections.synchronizedList(mutableListOf())
    val urls get() = synchronized(asked) { asked.map { it.url.toString() } }
    private val active = AtomicInteger()
    private val most = AtomicInteger()
    val mostParallel get() = most.get()

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                most.accumulateAndGet(active.incrementAndGet(), ::maxOf)
                try {
                    val one = Asked(request.headers["X-Address"]!!.toHttpUrl(), request)
                    asked += one
                    return answer(one)
                } finally {
                    active.decrementAndGet()
                }
            }
        }
        start()
    }
    val client: OkHttpClient = defaultClient().newBuilder().addInterceptor { chain ->
        val url = chain.request().url
        val local = url.newBuilder().scheme("http").host(server.hostName).port(server.port).build()
        chain.proceed(chain.request().newBuilder().url(local).header("X-Address", url.toString()).build())
    }.build()

    fun http(offline: Boolean = false, store: AnswerStore = NoAnswers) = Http("1.2", { offline }, store, null, client, Limits())

    override fun close() {
        client.dispatcher.cancelAll()
        server.close()
    }
}

fun status(code: Int) = MockResponse(code = code)
fun text(body: String) = MockResponse(body = body)
fun bytes(body: ByteArray): MockResponse = MockResponse.Builder().body(Buffer().write(body)).build()

/** Minimal PNG with transparency: [rgba] gives 0xRRGGBBAA for each pixel. */
fun png(width: Int, height: Int, rgba: (x: Int, y: Int) -> Long): ByteArray {
    val out = ByteArrayOutputStream()
    val file = DataOutputStream(out)
    fun chunk(name: String, content: ByteArray) {
        val body = name.toByteArray() + content
        file.writeInt(content.size)
        file.write(body)
        file.writeInt(CRC32().apply { update(body) }.value.toInt())
    }
    fun content(write: DataOutputStream.() -> Unit) = ByteArrayOutputStream().also { DataOutputStream(it).write() }.toByteArray()
    file.write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10))
    chunk("IHDR", content { writeInt(width); writeInt(height); write(byteArrayOf(8, 6, 0, 0, 0)) })
    val pixels = content {
        for (y in 0 until height) {
            write(0)
            for (x in 0 until width) writeInt(rgba(x, y).toInt())
        }
    }
    chunk("IDAT", ByteArrayOutputStream().also { o -> DeflaterOutputStream(o).use { it.write(pixels) } }.toByteArray())
    chunk("IEND", ByteArray(0))
    return out.toByteArray()
}
