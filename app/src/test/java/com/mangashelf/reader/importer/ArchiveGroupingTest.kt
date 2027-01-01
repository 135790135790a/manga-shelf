package com.mangashelf.reader.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** 纯 JVM 用例：只验证分组/命名/页序规则，不依赖 Android 资源。 */
class ArchiveGroupingTest {

    @Test
    fun multiFolder_isSplitByDirectImageFolder_withNaturalOrder() {
        val names = listOf(
            "作品B/10.jpg", "作品B/2.jpg",
            "作品A/第2话/001.jpg", "作品A/01.jpg", "作品A/第2话/002.jpg",
            "作品C/封面.png"
        )
        val groups = ArchiveGrouping.groupEntries(names, "整包")
        // 作品C 只有一张也会成为独立文件夹分组（目录规则优先），不会误判成单本
        assertEquals(listOf("作品A", "作品B", "作品C"), groups.map { it.name })
        assertEquals(
            listOf("作品A/01.jpg", "作品A/第2话/001.jpg", "作品A/第2话/002.jpg"),
            groups[0].entries.map { it.name }
        )
        assertEquals(listOf("作品B/2.jpg", "作品B/10.jpg"), groups[1].entries.map { it.name })
    }

    @Test
    fun rootPrefix_isSplitByCommonName() {
        val names = listOf(
            "[作者] 标题二 10.jpg", "[作者] 标题二 2.jpg",
            "[作者] 标题一 第1话.jpg", "[作者] 标题一 第2话.jpg"
        )
        val groups = ArchiveGrouping.groupEntries(names, "整包")
        assertEquals(listOf("[作者] 标题一", "[作者] 标题二"), groups.map { it.name })
        assertEquals(listOf("[作者] 标题二 2.jpg", "[作者] 标题二 10.jpg"), groups[1].entries.map { it.name })
    }

    @Test
    fun singleCbz_pageNumbersStaysSingleBook() {
        val names = listOf("001.jpg", "002.jpg", "010.jpg", "封面.png")
        val groups = ArchiveGrouping.groupEntries(names, "单行本")
        assertEquals(1, groups.size)
        assertEquals("单行本", groups[0].name)
        assertEquals(4, groups[0].entries.size)
    }

    @Test
    fun singleCbz_oneCommonPrefixStaysSingleBook() {
        val names = (1..12).map { "comic_${it.toString().padStart(3, '0')}.jpg" }
        val groups = ArchiveGrouping.groupEntries(names, "单行本")
        assertEquals(1, groups.size)
        assertEquals("单行本", groups[0].name)
        assertEquals(12, groups[0].entries.size)
    }

    @Test
    fun rootNumberingAndChineseChapter_extractBase() {
        assertEquals("漫画名", ArchiveGrouping.extractBase("漫画名_001.jpg"))
        assertEquals("漫画名", ArchiveGrouping.extractBase("漫画名 第01话.jpg"))
        assertNull(ArchiveGrouping.extractBase("001.jpg"))
        assertNull(ArchiveGrouping.extractBase("封面.jpg"))
    }

    @Test
    fun emptyArchive_returnsEmptyGroups() {
        assertEquals(0, ArchiveGrouping.groupEntries(emptyList(), "fallback").size)
        assertNotNull(ArchiveGrouping.extractBase("测试 01.png"))
    }
}
