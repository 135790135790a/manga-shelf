package com.mangashelf.reader.ui

import android.content.Context

/** 书架展示方式。默认沿用原来的下滑列表。 */
enum class ShelfDisplayMode(val label: String, val description: String) {
    LIST("下滑列表模式", "保持原来的上下滑动书架。"),
    PAGED("切页/翻页模式", "一页一屏，左右滑动或点页码翻页；底部可输入页码直接跳转。")
}

/** 展示模式是独立设置，读取失败时回到最保守的下滑列表。 */
object ShelfDisplayPrefs {
    private const val FILE = "shelf_display"
    private const val KEY = "mode"

    fun load(context: Context): ShelfDisplayMode {
        val raw = runCatching {
            prefs(context).getString(KEY, null)
        }.getOrNull()
        return ShelfDisplayMode.entries.firstOrNull { it.name == raw } ?: ShelfDisplayMode.LIST
    }

    fun save(context: Context, mode: ShelfDisplayMode) {
        runCatching {
            prefs(context).edit().putString(KEY, mode.name).apply()
        }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}

/** 「固定漫画排序」开关（默认开启）与有序 ID 快照。 */
object ShelfPinPrefs {
    private const val FILE = "shelf_pin_order"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_IDS = "pinned_ids"

    fun enabled(context: Context): Boolean = runCatching {
        prefs(context).getBoolean(KEY_ENABLED, true)
    }.getOrDefault(true)

    fun saveEnabled(context: Context, enabled: Boolean) {
        runCatching {
            prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
        }
    }

    fun pinnedIds(context: Context): List<Long> = runCatching {
        prefs(context).getString(KEY_IDS, null)
            ?.split(',')
            ?.asSequence()
            ?.mapNotNull { it.trim().toLongOrNull() }
            ?.distinct()
            ?.take(50_000)
            ?.toList()
            ?: emptyList()
    }.getOrDefault(emptyList())

    fun savePinnedIds(context: Context, ids: List<Long>) {
        runCatching {
            prefs(context).edit().putString(KEY_IDS, ids.joinToString(",")).apply()
        }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}

/** 自定义跳页的校验结果。page 是 1 起始的页码。 */
sealed interface JumpValidation {
    data class Valid(val page: Int) : JumpValidation
    data class Invalid(val message: String) : JumpValidation
}

/**
 * 分页的纯计算都放这里：不依赖 Compose/Android 运行时，方便做边界单测。
 * 页码对外是 1 起始，PagerState 内部是 0 起始，入口处统一转换。
 */
object ShelfPaging {
    /**
     * 切页模式固定 2×2：每页 4 本。
     * 页面容量、总页数、页码条、自定义跳页范围都只依赖这组常量，改布局时不会再漏改页码。
     */
    const val PAGED_COLUMNS = 2
    const val PAGED_ROWS = 2
    const val ITEMS_PER_PAGE = PAGED_COLUMNS * PAGED_ROWS

    /**
     * 空书架也返回 1 页（UI 走空态、不显示页码条），总页数绝不返回 0 或负数。
     * 非法 pageSize 同样兜底成 1 页，避免调用方拿 0 做除数。
     */
    fun totalPages(itemCount: Int, pageSize: Int = ITEMS_PER_PAGE): Int {
        if (itemCount <= 0 || pageSize <= 0) return 1
        return 1 + (itemCount - 1) / pageSize
    }

    fun clampPage(index: Int, totalPages: Int): Int {
        if (totalPages <= 0) return 0
        return index.coerceIn(0, totalPages - 1)
    }

    /**
     * 返回某一页在 books 中的下标闭区间。
     * 最后一页只包含实际剩余的书；空数据、负页码或超出总页数都返回空区间，绝不越界。
     */
    fun pageBounds(itemCount: Int, pageIndex: Int, pageSize: Int = ITEMS_PER_PAGE): IntRange {
        if (itemCount <= 0 || pageIndex < 0 || pageSize <= 0) return IntRange(0, -1)
        val start = pageIndex.toLong() * pageSize.toLong()
        if (start >= itemCount.toLong()) return IntRange(0, -1)
        val endExclusive = minOf(start + pageSize.toLong(), itemCount.toLong())
        return start.toInt()..(endExclusive.toInt() - 1)
    }

    fun validateCustomJump(raw: String, totalPages: Int): JumpValidation {
        if (totalPages <= 0) return JumpValidation.Invalid("当前没有可跳转的页面")
        val text = raw.trim()
        if (text.isEmpty()) return JumpValidation.Invalid("请输入页码")
        val page = text.toIntOrNull() ?: return JumpValidation.Invalid("请输入数字页码")
        if (page < 1 || page > totalPages) {
            return JumpValidation.Invalid("请输入 1 到 $totalPages 之间的页码")
        }
        return JumpValidation.Valid(page)
    }
}
