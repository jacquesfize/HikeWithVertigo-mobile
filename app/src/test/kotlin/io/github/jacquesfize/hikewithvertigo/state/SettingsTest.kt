package io.github.jacquesfize.hikewithvertigo.state

import io.github.jacquesfize.hikewithvertigo.core.FactorKey
import io.github.jacquesfize.hikewithvertigo.core.PRESETS
import io.github.jacquesfize.hikewithvertigo.core.PresetKey
import io.github.jacquesfize.hikewithvertigo.core.VertigoSettings
import io.github.jacquesfize.hikewithvertigo.core.presetSettings
import kotlin.test.Test
import kotlin.test.assertEquals

class SettingsTest {
    @Test fun comeBackOnTheNextVisit() {
        val settings = presetSettings(PresetKey.VERY).let { it.copy(weights = it.weights + (FactorKey.DROP to 0.0)) }
        assertEquals(settings, readVertigo(writeVertigo(settings)))
    }

    @Test fun fallBackToThePresetWhenWhatWasSavedIsUnusable() {
        val unusable = listOf(null, "", "{", "null", "3", "[]", "{\"preset\":\"toString\"}", "{\"preset\":3}", "{\"weights\":null}", "{\"weights\":{\"drop\":null}}")
        for (saved in unusable) assertEquals(presetSettings(), readVertigo(saved), saved)
        assertEquals(
            VertigoSettings(PresetKey.UNEASY, PRESETS.getValue(PresetKey.UNEASY).weights + (FactorKey.RIDGE to 0.2)),
            readVertigo("""{"preset":"uneasy","weights":{"drop":7,"slope":"1","ridge":0.2}}"""),
        )
    }
}

class NewsTest {
    private val releases = listOf(3, 2, 1).map { Release(it, "2026-01-01", emptyList()) }
    private fun ids(seen: String?) = unseenReleases(seen, releases).map { it.id }

    @Test fun showsEveryVersionMissedButNothingOnAFirstVisit() {
        assertEquals(listOf(3, 2), ids("1"))
        assertEquals(emptyList(), ids("3"))
        assertEquals(emptyList(), ids(null))
    }

    @Test fun listsVersionsNewestFirst() {
        RELEASES.forEachIndexed { i, r ->
            assertEquals(RELEASES.size - i, r.id)
            assertEquals(r.date, java.time.LocalDate.parse(r.date).toString())
        }
        assertEquals(RELEASES.sortedByDescending { it.date }, RELEASES)
    }
}
