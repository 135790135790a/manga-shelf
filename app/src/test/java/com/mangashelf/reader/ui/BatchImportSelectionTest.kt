package com.mangashelf.reader.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchImportSelectionTest {
    @Test
    fun 点击可以切换选中状态() {
        var selected = emptySet<String>()
        selected = BatchImportSelection.toggle(selected, "a")
        assertEquals(setOf("a"), selected)
        selected = BatchImportSelection.toggle(selected, "b")
        assertEquals(setOf("a", "b"), selected)
        selected = BatchImportSelection.toggle(selected, "a")
        assertEquals(setOf("b"), selected)
    }

    @Test
    fun 全选包含所有键且保留选中保持原集合() {
        assertEquals(setOf("a", "b", "c"), BatchImportSelection.all(listOf("a", "b", "b", "c")))
        val selected = linkedSetOf("b", "z")
        assertEquals(setOf("b"), BatchImportSelection.retainAvailable(selected, listOf("a", "b")))
        assertTrue(BatchImportSelection.retainAvailable(emptySet(), emptyList()).isEmpty())
    }

    @Test
    fun 列表减少后清理已不存在的选中项() {
        val selected = linkedSetOf("a", "b", "c")
        assertEquals(linkedSetOf("a", "c"), BatchImportSelection.retainAvailable(selected, listOf("a", "c", "d")))
        assertTrue(BatchImportSelection.retainAvailable(selected, emptyList()).isEmpty())
    }
}
