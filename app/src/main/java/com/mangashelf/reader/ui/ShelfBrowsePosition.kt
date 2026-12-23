package com.mangashelf.reader.ui

import com.mangashelf.reader.data.Book

internal const val CONTINUE_READING_ITEM_KEY = "continue-reading"

/**
 * v1.6.7：下滑书架离开页面时保存的“浏览锚点”。
 *
 * - index / offset：离开时首个可见项的索引和相对视口的像素偏移，恢复第一帧时直接交给 Lazy state；
 * - topBookId / onContinueCard：稳定锚点。排序或顶部「继续阅读」卡片变化后，按书 ID 找回同一本书；
 *   找不到时才退回 index（并夹到当前列表范围）；
 * - loadedCount：当时列表已加载的书本数，用于核对恢复范围。书架数据来自本地 Room 全量查询，
 *   没有网络分页；恢复时 books 仍在 ViewModel 中，不需要重新请求或重新加载任何一页。
 */
data class ShelfScrollAnchor(
    val layout: ShelfLayout,
    val index: Int,
    val offset: Int,
    val topBookId: Long?,
    val onContinueCard: Boolean,
    val loadedCount: Int
)

/** 根据锚点算出的 Lazy state 初值（均从 0 开始）。 */
data class ShelfScrollTarget(val index: Int, val offset: Int)

internal fun scrollAnchorFrom(
    layout: ShelfLayout,
    firstVisibleIndex: Int,
    firstVisibleOffset: Int,
    topItemKey: Any?,
    loadedCount: Int
): ShelfScrollAnchor? {
    if (firstVisibleIndex < 0 || loadedCount < 0) return null
    return ShelfScrollAnchor(
        layout = layout,
        index = firstVisibleIndex,
        offset = firstVisibleOffset.coerceAtLeast(0),
        topBookId = topItemKey as? Long,
        onContinueCard = topItemKey == CONTINUE_READING_ITEM_KEY,
        loadedCount = loadedCount
    )
}

/**
 * 按稳定 key 优先恢复；key 已不存在（删书、继续阅读卡片消失等）时退回原 index 并夹住，
 * 保证任何情况下目标都不会越界或落到空白页。
 */
internal fun ShelfScrollAnchor.resolveScrollTarget(
    layout: ShelfLayout,
    books: List<Book>,
    hasContinueBook: Boolean
): ShelfScrollTarget? {
    if (this.layout != layout) return null
    val header = if (hasContinueBook) 1 else 0
    val itemCount = books.size + header
    if (itemCount <= 0) return null

    val keyedIndex: Int? = when {
        onContinueCard && hasContinueBook -> 0
        onContinueCard -> null
        topBookId != null -> {
            val bookIndex = books.indexOfFirst { it.id == topBookId }
            if (bookIndex >= 0) bookIndex + header else null
        }
        else -> null
    }
    val targetIndex = keyedIndex?.coerceIn(0, itemCount - 1)
        ?: index.coerceIn(0, itemCount - 1)
    return ShelfScrollTarget(targetIndex, offset.coerceAtLeast(0))
}

/**
 * SavedStateHandle / 单测用的轻量序列化（只存纯文本和整数，不写磁盘、不引第三方库）。
 * 格式：v1|布局|index|offset|锚点(B<id>/C/N)|loadedCount
 */
internal fun ShelfScrollAnchor.toStorageString(): String {
    val token = when {
        onContinueCard -> "C"
        topBookId != null -> "B$topBookId"
        else -> "N"
    }
    return "v1|${layout.name}|$index|$offset|$token|$loadedCount"
}

/** 对 SavedStateHandle 中可能损坏/旧版的字符串做严格断言；任何不合法都忽略并从顶部开始。 */
internal fun parseShelfScrollAnchor(raw: String?): ShelfScrollAnchor? {
    if (raw.isNullOrEmpty()) return null
    val parts = raw.split('|')
    if (parts.size != 6 || parts[0] != "v1") return null
    val layout = ShelfLayout.entries.firstOrNull { it.name == parts[1] } ?: return null
    val index = parts[2].toIntOrNull()?.takeIf { it >= 0 } ?: return null
    val offset = parts[3].toIntOrNull()?.takeIf { it >= 0 } ?: return null
    val token = parts[4]
    val topBookId: Long?
    val onContinueCard: Boolean
    when {
        token == "C" -> {
            topBookId = null
            onContinueCard = true
        }
        token == "N" -> {
            topBookId = null
            onContinueCard = false
        }
        token.startsWith("B") -> {
            topBookId = token.substring(1).toLongOrNull() ?: return null
            onContinueCard = false
        }
        else -> return null
    }
    val loadedCount = parts[5].toIntOrNull()?.takeIf { it >= 0 } ?: return null
    return ShelfScrollAnchor(layout, index, offset, topBookId, onContinueCard, loadedCount)
}
