package com.mangashelf.reader.ui

import com.mangashelf.reader.data.Book
import java.text.Collator
import java.util.Locale

/** 书架排序依据。顺序即菜单里的显示顺序。 */
enum class ShelfSort(val label: String, val defaultAsc: Boolean) {
    /** 最近读过的在前；没读过的按导入时间排 */
    RECENT("最近阅读", false),

    /** 按书名（中文按拼音，混合英文也能排） */
    TITLE("书名", true),

    /** 按总页数 */
    PAGES("页数", false)
}

/**
 * 当前排序 = 依据 + 方向。
 *
 * 为什么放在 ViewModel 里而不是数据库查询里：
 * 书架列表本来就要全量加载（几百本很快），在内存里排一次比写三条 SQL 更简单，
 * 也避免每换一次排序就重新查库、重新触发 Room 的 Flow。
 */
data class ShelfOrder(
    val sort: ShelfSort = ShelfSort.RECENT,
    val asc: Boolean = false
) {
    fun apply(books: List<Book>): List<Book> {
        if (books.size <= 1) return books
        val primary: Comparator<Book> = when (sort) {
            // 读过的按最后阅读时间，从没读过的退回导入时间——否则新导入的书会被老书压下去
            ShelfSort.RECENT -> Comparator { a, b ->
                a.recentKey().compareTo(b.recentKey())
            }

            ShelfSort.TITLE -> Comparator { a, b -> collator.compare(a.title, b.title) }
            ShelfSort.PAGES -> compareBy { it.pageCount }
        }
        // 方向整合进比较器，不能排完再 reversed()：倒转会同时翻掉并列元素的顺序。
        // 主排序键相同时永远用唯一 ID 升序兜底，保证每次返回的顺序一致。
        val comparator = Comparator<Book> { a, b ->
            val compared = primary.compare(a, b)
            when {
                compared == 0 -> a.id.compareTo(b.id)
                asc -> compared
                else -> -compared
            }
        }
        return books.sortedWith(comparator)
    }

    /**
     * 「固定漫画排序」开启时的顺序：以持久化的有序 ID 快照为准。
     * 已有书严格保持快照顺序（阅读进度等附属信息变化不影响位置）；
     * 快照里没有的新书按当前基础排序放到最前（新导入的书仍然最先看到），
     * 已不存在的 ID 丢弃。ids 是清理后的完整快照，交给调用方持久化。
     */
    fun applyPinned(books: List<Book>, pinnedIds: List<Long>): PinnedShelf {
        if (books.isEmpty()) return PinnedShelf(emptyList(), emptyList())
        val byId = books.associateBy { it.id }
        val seen = HashSet<Long>(books.size)
        val kept = ArrayList<Book>(books.size)
        for (id in pinnedIds) {
            val book = byId[id] ?: continue
            if (seen.add(id)) kept += book
        }
        val fresh = apply(books).filter { it.id !in seen }
        val result = fresh + kept
        return PinnedShelf(result, result.map { it.id })
    }

    fun storageKey(): String = "${sort.name}:$asc"

    /** 排序用的时间戳：读过用最后阅读时间，没读过用导入时间 */
    private fun Book.recentKey(): Long = if (lastReadAt > 0L) lastReadAt else createdAt

    companion object {
        private val collator: Collator = Collator.getInstance(Locale.CHINA)

        fun fromStorage(key: String?): ShelfOrder {
            val parts = key?.split(':') ?: return ShelfOrder()
            // 排序依据损坏说明整条设置不可信：整条回退默认（不能只换依据却留下 asc=true）。
            val sort = runCatching { ShelfSort.valueOf(parts[0]) }.getOrNull() ?: return ShelfOrder()
            val asc = parts.getOrNull(1)?.toBooleanStrictOrNull() ?: sort.defaultAsc
            return ShelfOrder(sort, asc)
        }
    }
}

/** applyPinned 的结果：books 是最终展示顺序，ids 是清理过的新快照。 */
data class PinnedShelf(val books: List<Book>, val ids: List<Long>)
