package com.mangashelf.reader.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.6.7：书架分页/跳页的边界纯逻辑，不依赖 Android。 */
class ShelfPagingTest {

    @Test
    fun `总页数处理空书架、非法容量和不能整除的情况`() {
        assertEquals(0, ShelfPaging.totalPages(0, 4))
        assertEquals(0, ShelfPaging.totalPages(-3, 4))
        assertEquals(0, ShelfPaging.totalPages(5, 0))
        assertEquals(0, ShelfPaging.totalPages(5, -1))
        assertEquals(1, ShelfPaging.totalPages(1, 4))
        assertEquals(2, ShelfPaging.totalPages(4, 2))
        assertEquals(3, ShelfPaging.totalPages(5, 2))
        assertEquals(3, ShelfPaging.totalPages(9, 4))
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
    fun `自定义跳页接受边界内的合法页码`() {
        assertEquals(JumpValidation.Valid(1), ShelfPaging.validateCustomJump("1", 5))
        assertEquals(JumpValidation.Valid(3), ShelfPaging.validateCustomJump("3", 5))
        assertEquals(JumpValidation.Valid(5), ShelfPaging.validateCustomJump("5", 5))
        assertEquals(JumpValidation.Valid(2), ShelfPaging.validateCustomJump(" 2 ", 5))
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
    }

    @Test
    fun `空书架时任何跳页输入都不会得到合法目标`() {
        for (raw in listOf("", "1", "0", "-1", "abc")) {
            assertTrue(ShelfPaging.validateCustomJump(raw, 0) is JumpValidation.Invalid)
        }
    }

    @Test
    fun `容量随可用高度增大且各种屏幕和布局都至少保留一本`() {
        val layouts = ShelfLayout.entries
        for (layout in layouts) {
            val tiny = ShelfPaging.pageCapacity(layout, 100f, 1f)
            val shortPhone = ShelfPaging.pageCapacity(layout, 328f, 380f)
            val tallPhone = ShelfPaging.pageCapacity(layout, 328f, 700f)
            assertTrue("$layout 小窗也至少 1 本", tiny >= 1)
            assertTrue("$layout 高屏容量不应小于矮屏", tallPhone >= shortPhone)
            assertTrue("$layout 高屏应比小窗多", tallPhone > tiny)
        }
    }

    @Test
    fun `字体放大后容量只减不增，避免文字撑高卡片把最后一行截掉`() {
        for (layout in ShelfLayout.entries) {
            val normal = ShelfPaging.pageCapacity(layout, 328f, 700f, 1f)
            val large = ShelfPaging.pageCapacity(layout, 328f, 700f, 1.5f)
            assertTrue("$layout 放大字体后容量应不大于默认字体", large <= normal)
            assertTrue(large >= 1)
        }
    }

    @Test
    fun `非法尺寸、零宽高和 NaN 不会让容量变成零或抛异常`() {
        for (layout in ShelfLayout.entries) {
            for ((w, h) in listOf(0f to 0f, -5f to 300f, 300f to -1f)) {
                assertTrue("$layout ${w}x$h 容量至少为 1", ShelfPaging.pageCapacity(layout, w, h) >= 1)
            }
            assertTrue(ShelfPaging.pageCapacity(layout, Float.NaN, 500f) >= 1)
            assertTrue(ShelfPaging.pageCapacity(layout, 300f, Float.POSITIVE_INFINITY) >= 1)
        }
    }
}
