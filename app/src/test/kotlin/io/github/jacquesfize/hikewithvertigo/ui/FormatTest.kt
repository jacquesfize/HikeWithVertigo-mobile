package io.github.jacquesfize.hikewithvertigo.ui

import io.github.jacquesfize.hikewithvertigo.R
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FormatTest {
    private val fr = Numbers("fr")
    private val en = Numbers("en")
    /** Non-breaking spaces read as ordinary ones here. */
    private fun plain(s: String) = s.replace('\u00a0', ' ').replace('\u202f', ' ')

    @Test fun writesNumbersForEachLanguage() {
        assertEquals("3,1 km", plain(fr.length(3110.0)))
        assertEquals("3.1 km", plain(en.length(3110.0)))
        assertEquals("999 m", plain(fr.length(999.0)))
        assertEquals("2 062 m", plain(fr.metres(2062.4)))
        assertEquals("2,062 m", plain(en.metres(2062.4)))
        assertEquals("3,24", fr.km(3240.0))
        assertEquals("3.24", en.km(3240.0))
        assertEquals("55°", fr.degrees(-54.6))
        assertEquals("0 m", plain(fr.metres(-0.2)))
        assertEquals("0,5", fr.plain(0.5))
        assertEquals("2", fr.plain(2.0))
    }

    @Test fun neverShowsASmallShareAsZeroNorAnUnknownHeightAsANumber() {
        assertEquals("< 1 %", plain(fr.percent(0.004)))
        assertEquals("< 1%", plain(en.percent(0.004)))
        assertEquals("0 %", plain(fr.percent(0.0)))
        assertEquals("19 %", plain(fr.percent(0.193)))
        assertEquals("– m", plain(fr.metres(Double.NaN)))
    }

    @Test fun neverBreaksANumberFromItsUnit() {
        for (n in listOf(fr, en)) assertFalse(' ' in n.metres(12345.0) + n.length(12345.0) + n.percent(0.004))
    }

    @Test fun putsWeightsIntoWords() = assertEquals(
        listOf(R.string.strength_none, R.string.strength_little, R.string.strength_some, R.string.strength_much, R.string.strength_extreme),
        listOf(0.0, 0.05, 0.4, 0.8, 1.0).map(::strength),
    )
}

class StringsTest {
    private class Entry(val text: String, val shared: Boolean)

    private fun read(folder: String): Map<String, Entry> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$folder/strings.xml")).documentElement
        val nodes = root.childNodes
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }.associate {
            it.getAttribute("name") to Entry(it.textContent, it.getAttribute("translatable") == "false")
        }
    }
    private val fr = read("values")
    private val en = read("values-en")

    @Test fun haveTheSameKeysInBothLanguages() {
        assertEquals(fr.filterValues { !it.shared }.keys, en.filterValues { !it.shared }.keys)
        assertTrue(fr.keys.containsAll(en.keys))
    }

    @Test fun useTheSamePlaceholdersInBothLanguages() {
        fun holes(e: Entry) = Regex("%\\d\\$[sd]").findAll(e.text).map { it.value }.toSet()
        for ((key, entry) in en) assertEquals(holes(fr.getValue(key)), holes(entry), key)
    }
}
