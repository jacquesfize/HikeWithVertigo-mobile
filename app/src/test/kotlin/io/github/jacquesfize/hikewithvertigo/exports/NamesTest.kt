package io.github.jacquesfize.hikewithvertigo.exports

import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NamesTest {
    @Test fun namesFilesAfterTheHike() {
        assertEquals("dent-de-crolles-oeille-vertigo.gpx", exportName("Dent de Crolles / Œille.gpx", ExportKind.GPX))
        assertEquals("col-de-l-arc-2024-vertigo.pdf", exportName("  Col de l'Arc (2024) ", ExportKind.REPORT))
        assertEquals("東京-vertigo.png", exportName("東京", ExportKind.IMAGE))
    }

    @Test fun neverKeepsAnUnsafeCharacter() {
        assertEquals("etc-passwd", slug("../../etc/passwd"))
        assertEquals("a-b-c", slug("a\\b:c\u0000*?\"<>|\n"))
        assertEquals("hike", slug("///"))
        assertEquals("hike", slug("🏔"))
        assertTrue(slug("a".repeat(59) + " bcd").endsWith("a"))
        // A letter written as two units is never cut in half
        assertEquals("a".repeat(59), slug("a".repeat(59) + "\uD840\uDC00"))
    }
}

class ExportStringsTest {
    private fun read(folder: String): Map<String, String> {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$folder/strings_exports.xml")).getElementsByTagName("string")
        return List(nodes.length) { nodes.item(it) as Element }.filter { it.getAttribute("translatable") != "false" }
            .associate { it.getAttribute("name") to it.textContent }
    }

    @Test fun matchInBothLanguages() {
        fun holes(s: String) = Regex("%\\d\\$[sd]").findAll(s).map { it.value }.toSet()
        assertEquals(read("values").mapValues { holes(it.value) }, read("values-en").mapValues { holes(it.value) })
    }
}
