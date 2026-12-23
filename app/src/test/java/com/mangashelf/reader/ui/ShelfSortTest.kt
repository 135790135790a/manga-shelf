package com.mangashelf.reader.ui

import com.mangashelf.reader.data.Book
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.6.7：排序必须有确定的全序；固定模式只能被“主动操作”改变。 */
class ShelfSortTest {

    private fun book(
        id: Long,
        createdAt: Long = 1_000L,
        lastReadAt: Long = 0L,
        pageCount: Int = 10,
        title: String = "书$id"
    ) = Book(
        id = id,
        title = title,
        folder = "folder$id",
        pageCount = pageCount,
        createdAt = createdAt,
        lastReadAt = lastReadAt
    )

    private fun ids(order: ShelfOrder, books: List<Book>) = order.apply(books).map { it.id }

    @Test
    fun `最近阅读默认倒序且相同时间按 ID 升序兜底`() {
        // 刻意乱序输入：主键完全相同，结果不能随原始顺序抖动，也不能在倒序时把 ID 翻成降序。
        val books = listOf(
            book(5, createdAt = 100L, lastReadAt = 500L),
            book(2, createdAt = 100L, lastReadAt = 500L),
            book(9, createdAt = 900L, lastReadAt = 0L),
            book(4, createdAt = 100L, lastReadAt = 800L)
        )
        val order = ShelfOrder(ShelfSort.RECENT, asc = false)
        // 书 9 没读过，用 createdAt=900 当最近键，排在 4 的 lastReadAt=800 之前。
        assertEquals(listOf(9L, 4L, 2L, 5L), ids(order, books))
        // 同一批书换一个输入顺序，结果必须完全一致。
        assertEquals(listOf(9L, 4L, 2L, 5L), ids(order, books.reversed()))
    }

    @Test
    fun `页数倒序时并列项按 ID 升序而不是跟着输入反序`() {
        val books = listOf(
            book(3, pageCount = 20),
            book(1, pageCount = 20),
            book(2, pageCount = 30)
        )
        val order = ShelfOrder(ShelfSort.PAGES, asc = false)
        assertEquals(listOf(2L, 1L, 3L), ids(order, books))
        assertEquals(listOf(2L, 1L, 3L), ids(order, books.reversed()))
    }

    @Test
    fun `正序和倒序只影响主键，相同书名的 ID 兜底恒为升序`() {
        val books = listOf(book(8, title = "Same"), book(3, title = "Same"), book(4, title = "Zeta"))
        val asc = ShelfOrder(ShelfSort.TITLE, asc = true)
        val desc = ShelfOrder(ShelfSort.TITLE, asc = false)
        assertEquals(listOf(3L, 8L, 4L), ids(asc, books))
        // 倒序时 Zeta 在最前，同名的两本仍按 ID 升序（不是 8,3）。
        assertEquals(listOf(4L, 3L, 8L), ids(desc, books))
    }

    @Test
    fun `固定快照保持原顺序，阅读进度更新不会把书顶到前面`() {
        val original = listOf(book(1), book(2), book(3))
        val pinned = listOf(2L, 1L, 3L)
        val before = ShelfOrder(ShelfSort.RECENT, asc = false).applyPinned(original, pinned)
        assertEquals(pinned, before.ids)

        // 读第 3 本：lastReadAt 变了、lastPage 也变了，但位置必须不动。
        val afterReading = original.map {
            if (it.id == 3L) it.copy(lastReadAt = 9_999L, lastPage = 6) else it
        }
        val after = ShelfOrder(ShelfSort.RECENT, asc = false).applyPinned(afterReading, pinned)
        assertEquals(pinned, after.ids)
        assertEquals(6, after.books.last().lastPage)
    }

    @Test
    fun `固定快照清理已删除 ID 和重复 ID`() {
        val books = listOf(book(1), book(2), book(3))
        val result = ShelfOrder().applyPinned(books, listOf(99L, 3L, 3L, 7L, 1L))
        // 3、1 按快照保留并去重；书 2 不在快照里，按“新书”规则排在冻结部分前面。
        assertEquals(listOf(2L, 3L, 1L), result.ids)
        assertEquals(result.ids, result.books.map { it.id })
    }

    @Test
    fun `新加入的书按基础排序放到最前，其余保持冻结`() {
        val books = listOf(
            book(1, createdAt = 100L),
            book(2, createdAt = 200L),
            book(3, createdAt = 300L),
            book(4, createdAt = 400L)
        )
        val result = ShelfOrder().applyPinned(books, listOf(2L, 1L, 3L))
        // 新书 4 最前；冻结的 2、1、3 相对位置不动。
        assertEquals(listOf(4L, 2L, 1L, 3L), result.ids)
    }

    @Test
    fun `空书架与空快照都不会抛异常`() {
        assertTrue(ShelfOrder().applyPinned(emptyList(), listOf(1L, 2L)).books.isEmpty())
        val books = listOf(book(2, createdAt = 200L), book(1, createdAt = 100L))
        assertEquals(listOf(2L, 1L), ShelfOrder().applyPinned(books, emptyList()).ids)
    }

    @Test
    fun `排序设置损坏时回退最近阅读默认方向`() {
        assertEquals(ShelfOrder(), ShelfOrder.fromStorage(null))
        assertEquals(ShelfOrder(), ShelfOrder.fromStorage("BAD:true"))
        assertEquals(ShelfOrder(ShelfSort.TITLE, true), ShelfOrder.fromStorage("TITLE:notbool"))
    }
}
