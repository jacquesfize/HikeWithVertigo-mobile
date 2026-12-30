package io.github.jacquesfize.hikewithvertigo.data

import io.github.jacquesfize.hikewithvertigo.core.OsmElement
import io.github.jacquesfize.hikewithvertigo.core.OsmSource
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException

private val SERVERS = listOf("https://overpass-api.de/api/interpreter", "https://overpass.private.coffee/api/interpreter")
private const val TIMEOUT = 15_000L

private val json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

@Serializable
private class OverpassAnswer(val elements: List<OsmElement>? = null, val remark: String? = null)

class OverpassClient(private val http: Http) : OsmSource {
    override suspend fun query(overpassQl: String): List<OsmElement>? =
        SERVERS.firstNotNullOfOrNull { server ->
            attempt { http.post(server, mapOf("data" to overpassQl), TIMEOUT, retry = false, read = ::readOverpass) }.getOrNull()
        }
}

internal fun readOverpass(body: ByteArray): List<OsmElement> {
    val answer = json.decodeFromString<OverpassAnswer>(body.decodeToString())
    // Overpass reports its own timeouts inside a normal answer
    if (answer.remark?.contains("error", ignoreCase = true) == true) throw IOException(answer.remark)
    return answer.elements ?: throw IOException("Unexpected Overpass answer")
}
