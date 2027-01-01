package com.mangashelf.reader.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionHistoryTest {

    @Test
    fun 首次安装会标记并添加入口() {
        val out = addOrUpdateVersionRecord(
            records = emptyList(),
            versionName = "1.6.9",
            versionCode = 31L,
            now = 1234L,
            firstInstall = true,
            notes = "更新说明"
        )
        assertEquals(1, out.size)
        assertEquals("1.6.9", out.single().versionName)
        assertEquals(31L, out.single().versionCode)
        assertEquals(1234L, out.single().updatedAt)
        assertTrue(out.single().notes.startsWith("首次安装。"))
        assertTrue(out.single().notes.contains("更新说明"))
    }

    @Test
    fun 同版本更新只保留一条且按版本号倒序() {
        val old = listOf(
            VersionRecord("1.6.7", 29L, 100L, "旧版本"),
            VersionRecord("1.6.8", 30L, 200L, "上一版"),
            VersionRecord("1.6.9", 31L, 300L, "待更新")
        )
        val out = addOrUpdateVersionRecord(old, "1.6.9", 31L, 999L, false, "新说明")
        assertEquals(listOf(31L, 30L, 29L), out.map { it.versionCode })
        assertEquals(1, out.count { it.versionCode == 31L })
        assertEquals("新说明", out.first().notes)
        assertEquals(999L, out.first().updatedAt)
        assertTrue(out.none { it.notes.startsWith("首次安装。") })
    }

    @Test
    fun 降级重装已有版本不会产生重复记录() {
        val old = listOf(VersionRecord("1.6.9", 31L, 300L, "九"))
        val out = addOrUpdateVersionRecord(old, "1.6.8", 30L, 999L, false, "八")
        assertEquals(listOf(31L, 30L), out.map { it.versionCode })
        assertEquals(2, out.size)
        assertEquals("八", out.first { it.versionCode == 30L }.notes)
        assertEquals(999L, out.first { it.versionCode == 30L }.updatedAt)
    }

    @Test
    fun 空说明使用内置兜底且负时间归零() {
        val out = addOrUpdateVersionRecord(emptyList(), "1.6.9", 31L, -1L, false, "   ")
        assertFalse(out.single().notes.isBlank())
        assertEquals(0L, out.single().updatedAt)
    }

    @Test
    fun 已知版本的更新说明非空且未知版本有兜底() {
        assertTrue(builtinVersionNotes(31L).contains("多选"))
        assertTrue(builtinVersionNotes(30L).isNotBlank())
        assertTrue(builtinVersionNotes(999L).contains("未内置"))
    }
}
