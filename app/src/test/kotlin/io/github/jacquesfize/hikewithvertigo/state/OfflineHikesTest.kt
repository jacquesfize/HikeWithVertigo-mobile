package io.github.jacquesfize.hikewithvertigo.state

import io.github.jacquesfize.hikewithvertigo.data.SaveFault
import io.github.jacquesfize.hikewithvertigo.data.SavedHike
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class OfflineHikesTest {
    private fun hike(missing: Int, fault: SaveFault? = null) = SavedHike("a", "A path", 0, 3000.0, 600.0, 5_000_000, missing, fault)

    @Test fun onlyTheFilesTellThatAHikeIsComplete() {
        assertEquals(HikeStatus.Complete, statusOf(hike(0), Download.NONE, null))
        assertEquals(HikeStatus.Incomplete(3, null), statusOf(hike(3), Download.NONE, null))
        assertEquals(HikeStatus.Incomplete(3, SaveFault.STORAGE), statusOf(hike(3, SaveFault.STORAGE), Download.NONE, 0.5))
        assertEquals(HikeStatus.Waiting, statusOf(hike(3), Download.WAITING, null))
        assertEquals(HikeStatus.Downloading(0.5), statusOf(hike(3), Download.RUNNING, 0.5))
        assertEquals(HikeStatus.Downloading(0.0), statusOf(hike(3), Download.RUNNING, null), "waiting for its turn")
    }

    @Test fun savedHikesOpenLikeDocuments() = runTest {
        val kept = mutableListOf<TrekSource>()
        val others = object : Documents {
            override suspend fun read(source: TrekSource) = GpxFile("other", ByteArray(0))
            override suspend fun keep(source: TrekSource, file: GpxFile) { kept += source }
        }
        val documents = SavedDocuments(others) { id -> GpxFile("saved $id", ByteArray(0)).takeIf { id == "abc" } }
        assertEquals("saved abc", documents.read(savedSource("abc")).name)
        assertFailsWith<UnreadableFileException> { documents.read(savedSource("gone")) }
        assertEquals("other", documents.read(TrekSource.Document("content://x/hike:abc")).name)
        assertEquals("other", documents.read(TrekSource.Example).name)
        val document = TrekSource.Document("content://x")
        documents.keep(savedSource("abc"), GpxFile("", ByteArray(0)))
        documents.keep(document, GpxFile("", ByteArray(0)))
        assertEquals(listOf(TrekSource.Example, document), kept)
    }
}
