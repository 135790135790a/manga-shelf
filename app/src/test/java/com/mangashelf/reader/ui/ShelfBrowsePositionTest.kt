package com.mangashelf.reader.ui

import com.mangashelf.reader.data.Book
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.6.7：浏览锚点要能跨「继续阅读」头和排序变化找回同一本书，边界永远夹在有效范围内。 */
class ShelfBrowsePositionTest {

    private fun book(id: Long) = Book(id = id, title = "书$id", folder = "folder$id", pageCount = 10)

    private fun anchor(
        layout: ShelfLayout = ShelfLayout.GRID,
        index: Int = 0,
        offset: Int = 0,
        topBookId: Long? = null,
        onContinueCard: Boolean = false,
        loadedCount: Int = 0
    ) = ShelfScrollAnchor(layout, index, offset, topBookId, onContinueCard, loadedCount)

    @Test
    fun `按书 ID 恢复并计入继续阅读头`() {
        val books = listOf(book(1), book(2), book(3), book(4))
        val saved = anchor(index = 4, offset = 37, topBookId = 3, loadedCount = 20)
        // 书 3 在 books 中下标为 2，前面多一张「继续阅读」头后是第 3 项。
        assertEquals(ShelfScrollTarget(3, 37), saved.resolveScrollTarget(ShelfLayout.GRID, books, true))
        assertEquals(ShelfScrollTarget(2, 37), saved.resolveScrollTarget(ShelfLayout.GRID, books, false))
    }

    @Test
    fun `排序改变后仍按书 ID 找到新索引`() {
        val books = listOf(book(8), book(7), book(6), book(5), book(4), book(3), book(2), book(1))
        val saved = anchor(layout = ShelfLayout.LIST, index = 4, offset = 123, topBookId = 7)
        // 书 7 在新顺序的 books 下标为 1；加继续阅读头后为 2。offset 原样保留。
        assertEquals(ShelfScrollTarget(2, 123), saved.resolveScrollTarget(ShelfLayout.LIST, books, true))
    }

    @Test
    fun `继续阅读卡片消失后回退到原索引`() {
        val saved = anchor(index = 0, offset = 12, onContinueCard = true, loadedCount = 3)
        val books = listOf(book(1), book(2), book(3))
        assertEquals(ShelfScrollTarget(0, 12), saved.resolveScrollTarget(ShelfLayout.GRID, books, false))
    }

    @Test
    fun `顶端书已删除时回退原索引并夹住`() {
        val books = listOf(book(1), book(2), book(3))
        val saved = anchor(index = 9, offset = 55, topBookId = 99, loadedCount = 3)
        // items = 3 本书 + 继续阅读头 = 4 → 最大合法 index 是 3。
        assertEquals(ShelfScrollTarget(3, 55), saved.resolveScrollTarget(ShelfLayout.GRID, books, true))
        // 损坏的负偏移兜底为 0。
        val negativeOffset = saved.copy(offset = -5)
        assertEquals(ShelfScrollTarget(3, 0), negativeOffset.resolveScrollTarget(ShelfLayout.GRID, books, true))
    }

    @Test
    fun `布局不匹配或列表为空时不恢复`() {
        val saved = anchor(layout = ShelfLayout.GRID, index = 1, offset = 20, topBookId = 1)
        // 稳定 key 优先于原始 index：书 1 在列表下标 0，所以返回 0 而不是 index=1。
        assertEquals(ShelfScrollTarget(0, 20), saved.resolveScrollTarget(ShelfLayout.GRID, listOf(book(1), book(2)), false))
        assertNull(saved.resolveScrollTarget(ShelfLayout.LIST, listOf(book(1), book(2)), false))
        assertNull(saved.resolveScrollTarget(ShelfLayout.GRID, emptyList(), false))
    }

    @Test
    fun `滚动采样识别书名 Long 与继续阅读项`() {
        val bookAnchor = scrollAnchorFrom(ShelfLayout.GRID, 2, 17, 42L, 9)
        assertEquals(ShelfScrollAnchor(ShelfLayout.GRID, 2, 17, 42L, false, 9), bookAnchor)

        val header = scrollAnchorFrom(ShelfLayout.LIST, 0, 0, CONTINUE_READING_ITEM_KEY, 4)
        assertTrue(header!!.onContinueCard)
        assertNull(header.topBookId)
        assertEquals(0, header.index)

        val unknown = scrollAnchorFrom(ShelfLayout.GRID, 1, -3, "unexpected-key", 4)
        assertFalse(unknown!!.onContinueCard)
        assertNull(unknown.topBookId)
        assertEquals(0, unknown.offset)
    }

    @Test
    fun `非法滚动采样直接丢弃`() {
        assertNull(scrollAnchorFrom(ShelfLayout.GRID, -1, 0, 1L, 2))
        assertNull(scrollAnchorFrom(ShelfLayout.GRID, 0, 0, 1L, -2))
    }

    @Test
    fun `锚点序列化可无损往返`() {
        val byBook = anchor(
            layout = ShelfLayout.STAGGERED,
            index = 7,
            offset = 256,
            topBookId = 12,
            loadedCount = 45
        )
        val raw = byBook.toStorageString()
        assertEquals("v1|STAGGERED|7|256|B12|45", raw)
        assertEquals(byBook, parseShelfScrollAnchor(raw))

        val onHeader = anchor(layout = ShelfLayout.GRID, index = 0, offset = 33, onContinueCard = true, loadedCount = 8)
        assertEquals(onHeader, parseShelfScrollAnchor(onHeader.toStorageString()))

        val fallback = anchor(layout = ShelfLayout.LIST, index = 3, offset = 0, loadedCount = 5)
        assertEquals(fallback, parseShelfScrollAnchor(fallback.toStorageString()))
    }

    @Test
    fun `损坏的锚点字符串一律忽略并从顶部开始`() {
        val badValues = listOf(
            null,
            "",
            "garbage",
            "v1|GRID|1|2|B3",
            "v2|GRID|1|2|B3|4",
            "v1|GRID|1|2|B3|4|extra",
            "v1|NOT_A_LAYOUT|1|2|B3|4",
            "v1|GRID|-1|2|B3|4",
            "v1|GRID|1|2|Bnot-a-number|4",
            "v1|GRID|1|2|X3|4",
            "v1|GRID|1|-1|B3|4",
            "v1|GRID|1|2|B3|-4",
            "v1|GRID|abc|2|B3|4"
        )
        badValues.forEach { raw ->
            assertNull("应忽略非法锚点：$raw", parseShelfScrollAnchor(raw))
        }
    }
}
