package io.github.jacquesfize.hikewithvertigo.exports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PaperTest {
    private fun tops(pages: List<List<Placed>>) = pages.map { page -> page.map { it.top } }

    @Test fun goesToTheNextPageRatherThanCutABlock() =
        assertEquals(listOf(listOf(0f, 45f), listOf(0f)), tops(paginate(listOf(Block(40f, before = 5f), Block(40f, before = 5f), Block(40f, before = 5f)), 100f)))

    @Test fun fillsAPageToItsLastPoint() = assertEquals(1, paginate(List(4) { Block(25f) }, 100f).size)

    @Test fun neverLeavesATitleAtTheFootOfAPage() {
        val title = Block(10f, before = 5f, keepWithNext = true)
        val pages = paginate(listOf(Block(70f), title, Block(30f)), 100f)
        assertEquals(listOf(1, 2), pages.map { it.size })
        assertSame(title, pages[1][0].block)
    }

    @Test fun repeatsTheHeadOfATable() {
        val head = Block(10f, keepWithNext = true)
        val rows = List(10) { Block(30f, header = head) }
        val pages = paginate(listOf(head) + rows, 100f)
        assertEquals(listOf(4, 4, 4, 2), pages.map { it.size })
        for (page in pages) assertSame(head, page.first().block)
        assertEquals(listOf(0f, 10f, 40f, 70f), pages[1].map { it.top })
        // Every row once, in order
        assertEquals(rows, pages.flatten().map { it.block }.filter { it !== head })
    }

    @Test fun keepsABlockTallerThanThePage() {
        val pages = paginate(listOf(Block(10f), Block(300f), Block(10f)), 100f)
        assertEquals(listOf(1, 1, 1), pages.map { it.size })
    }

    @Test fun neverMakesAnEmptyPage() = assertTrue(paginate(List(50) { Block(99f, before = 9f, keepWithNext = it % 2 == 0) }, 100f).all { it.isNotEmpty() })
}
