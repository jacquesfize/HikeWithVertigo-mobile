package io.github.jacquesfize.hikewithvertigo.state

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LastDocumentTest {
    private val folder = createTempDirectory().toFile()
    private val last = LastDocument(File(folder, "last"))

    @AfterTest fun clean() { folder.deleteRecursively() }

    @Test fun `gives back the last document only`() {
        assertNull(last.read("content://a"))
        last.write("content://a", GpxFile("a.gpx", byteArrayOf(1)))
        last.write("content://b", GpxFile("b\n.gpx", byteArrayOf(2, 3)))
        assertNull(last.read("content://a"))
        assertEquals("b\n.gpx", last.read("content://b")?.name)
        assertContentEquals(byteArrayOf(2, 3), last.read("content://b")?.bytes)
        last.forget()
        assertNull(last.read("content://b"))
        assertEquals(emptyList(), File(folder, "last").list()?.toList())
    }
}
