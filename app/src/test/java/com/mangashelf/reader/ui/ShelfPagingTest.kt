package com.mangashelf.reader.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.6.7 改版：切页模式固定 2×2 四本的页码/分页边界纯逻辑，不依赖 Android。 */
class ShelfPagingTest {

    @Test
    fun `容量常量固定为两列两行共四本`() {
        assertEquals(2, ShelfPaging.PAGED_COLUMNS)
        assertEquals(2, ShelfPaging.PAGED_ROWS)
        assertEquals(4, ShelfPaging.ITEMS_PER_PAGE)
        assertEquals(ShelfPaging.PAGED_COLUMNS * ShelfPaging.PAGED_ROWS, ShelfPaging.ITEMS_PER_PAGE)
    }

    @Test
    fun `总页数按每页四本计算且空书架也返回一页`() {
        // 空书架也必须返回 1：UI 走空态，绝不出现 0 页或拿 0 做除数。
        assertEquals(1, ShelfPaging.totalPages(0))
        assertEquals(1, ShelfPaging.totalPages(-3))
        assertEquals(1, ShelfPaging.totalPages(1))
        assertEquals(1, ShelfPaging.totalPages(2))
        assertEquals(1, ShelfPaging.totalPages(3))
        assertEquals(1, ShelfPaging.totalPages(4))
        assertEquals(2, ShelfPaging.totalPages(5))
        assertEquals(2, ShelfPaging.totalPages(8))
        assertEquals(3, ShelfPaging.totalPages(9))
        assertEquals(3, ShelfPaging.totalPages(10))
        assertEquals(3, ShelfPaging.totalPages(12))
        assertEquals(1, ShelfPaging.totalPages(5, 0))
        assertEquals(1, ShelfPaging.totalPages(5, -1))
        assertTrue(ShelfPaging.totalPages(Int.MAX_VALUE) > 0)
    }

    @Test
    fun `当前页索引在空数据和越界时被夹回安全范围`() {
        assertEquals(0, ShelfPaging.clampPage(5, 0))
        assertEquals(0, ShelfPaging.clampPage(-1, 0))
        assertEquals(0, ShelfPaging.clampPage(Int.MAX_VALUE, 0))
        assertEquals(0, ShelfPaging.clampPage(-8, 3))
        assertEquals(2, ShelfPaging.clampPage(8, 3))
        assertEquals(1, ShelfPaging.clampPage(1, 3))
    }

    @Test
    fun `分页范围随数量变化，最后一页只包含实际剩余的书`() {
        val expected = mapOf(
            1 to listOf(0..0),
            2 to listOf(0..1),
            3 to listOf(0..2),
            4 to listOf(0..3),
            5 to listOf(0..3, 4..4),
            8 to listOf(0..3, 4..7),
            9 to listOf(0..3, 4..7, 8..8)
        )
        for ((count, pages) in expected) {
            assertEquals("$count 本的总页数", pages.size, ShelfPaging.totalPages(count))
            pages.forEachIndexed { index, range ->
                assertEquals("$count 本第 ${index + 1} 页", range, ShelfPaging.pageBounds(count, index))
            }
        }
    }

    @Test
    fun `所有页覆盖全部书且每页不超过四本`() {
        for (count in 0..40) {
            val seen = mutableListOf<Int>()
            for (page in 0 until ShelfPaging.totalPages(count)) {
                val bounds = ShelfPaging.pageBounds(count, page)
                val size = if (bounds.isEmpty()) 0 else bounds.last - bounds.first + 1
                assertTrue("$count 本第 ${page + 1} 页不应超过四本", size in 0..ShelfPaging.ITEMS_PER_PAGE)
                if (!bounds.isEmpty()) seen += bounds.toList()
            }
            assertEquals("$count 本应恰好覆盖全部条目", (0 until count).toList(), seen)
        }
    }

    @Test
    fun `越界、负数或空书架的取页范围为空`() {
        assertTrue(ShelfPaging.pageBounds(0, 0).isEmpty())
        assertTrue(ShelfPaging.pageBounds(-1, 0).isEmpty())
        assertTrue(ShelfPaging.pageBounds(9, -1).isEmpty())
        assertTrue(ShelfPaging.pageBounds(9, 3).isEmpty())
        assertTrue(ShelfPaging.pageBounds(8, 2).isEmpty())
        assertTrue(ShelfPaging.pageBounds(9, 0, 0).isEmpty())
        assertTrue(ShelfPaging.pageBounds(9, 0, -1).isEmpty())
        assertTrue(ShelfPaging.pageBounds(9, Int.MAX_VALUE).isEmpty())
        assertTrue(ShelfPaging.pageBounds(1, Int.MAX_VALUE, Int.MAX_VALUE).isEmpty())
    }

    @Test
    fun `自定义跳页接受边界内的合法页码`() {
        assertEquals(JumpValidation.Valid(1), ShelfPaging.validateCustomJump("1", 5))
        assertEquals(JumpValidation.Valid(3), ShelfPaging.validateCustomJump("3", 5))
        assertEquals(JumpValidation.Valid(5), ShelfPaging.validateCustomJump("5", 5))
        assertEquals(JumpValidation.Valid(2), ShelfPaging.validateCustomJump(" 2 ", 5))
        // 四本模式：9 本为 3 页，末页必须刚好在范围内。
        assertEquals(JumpValidation.Valid(3), ShelfPaging.validateCustomJump("3", ShelfPaging.totalPages(9)))
    }

    @Test
    fun `自定义跳页拒绝空值、非数字和溢出数字`() {
        assertEquals(JumpValidation.Invalid("请输入页码"), ShelfPaging.validateCustomJump("", 5))
        assertEquals(JumpValidation.Invalid("请输入页码"), ShelfPaging.validateCustomJump("   ", 5))
        for (bad in listOf("abc", "2.5", "1e2", "3页", "--1", "2147483648", "999999999999999999999")) {
            assertEquals(
                "输入 [$bad] 应提示数字错误",
                JumpValidation.Invalid("请输入数字页码"),
                ShelfPaging.validateCustomJump(bad, 5)
            )
        }
    }

    @Test
    fun `自定义跳页拒绝 0 除、负数、最大页加一和超大数`() {
        val expected = JumpValidation.Invalid("请输入 1 到 5 之间的页码")
        for (bad in listOf("0", "-1", "-99", "6", "100", "2147483647")) {
            assertEquals(
                "输入 [$bad] 应提示范围错误",
                expected,
                ShelfPaging.validateCustomJump(bad, 5)
            )
        }
        // 四本模式下 9 本为 3 页，第 4 页必须被拒绝。
        assertEquals(
            JumpValidation.Invalid("请输入 1 到 3 之间的页码"),
            ShelfPaging.validateCustomJump("4", ShelfPaging.totalPages(9))
        )
    }

    @Test
    fun `空书架时任何跳页输入都不会得到合法目标`() {
        for (raw in listOf("", "1", "0", "-1", "abc")) {
            assertTrue(ShelfPaging.validateCustomJump(raw, 0) is JumpValidation.Invalid)
        }
    }
}
