package com.mangashelf.reader.ui

import android.content.Context
import kotlin.math.floor
import kotlin.math.max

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
    private const val TITLE_LINE_DP = 20f          // MaterialTheme.typography.titleSmall.lineHeight
    private const val LABEL_LINE_DP = 16f         // MaterialTheme.typography.labelSmall.lineHeight
    private const val LIST_COVER_HEIGHT_DP = 78f
    private const val LIST_SPACING_DP = 10f
    private const val GRID_COVER_RATIO = 0.72f
    private const val STAGGERED_MIN_COVER_RATIO = 0.60f
    private const val GRID_COLUMNS = 2
    private const val GRID_HORIZONTAL_GAP_DP = 12f
    private const val GRID_VERTICAL_GAP_DP = 18f

    /** 0 本 / 非法单页容量都返回 0 页，调用方据此显示空态，绝不拿 0 做除数。 */
    fun totalPages(itemCount: Int, pageSize: Int): Int {
        if (itemCount <= 0 || pageSize <= 0) return 0
        return 1 + (itemCount - 1) / pageSize
    }

    fun clampPage(index: Int, totalPages: Int): Int {
        if (totalPages <= 0) return 0
        return index.coerceIn(0, totalPages - 1)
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

    /**
     * 按屏幕可用区域 + 当前卡片布局，保守估算一页能完整放下的漫画数。
     *
     * 宽度/高度是 Scaffold 扣掉顶栏和底栏后，再扣掉页面边距的 dp：
     * - 底部 88dp 是给悬浮「导入漫画」按钮留出的安全区（FAB 会抬到底栏上方，仍会盖住页尾）；
     * - 网格/瀑布流按标题最多两行、且显示阅读进度条的最坏高度算；
     * - 瀑布流的封面比例 0.60~0.78 不等，取 0.60（封面最高）做容量上限；
     * - 窗口过小至少保留 1 本，否则页面数会变 0，出现有书却空白的页。
     */
    fun pageCapacity(
        layout: ShelfLayout,
        usableWidthDp: Float,
        usableHeightDp: Float,
        fontScale: Float = 1f
    ): Int {
        val width = usableWidthDp.takeIf { it.isFinite() && it > 0f } ?: 0f
        val height = usableHeightDp.takeIf { it.isFinite() && it > 0f } ?: 0f
        val scale = fontScale.takeIf { it.isFinite() && it > 0f } ?: 1f
        val titleHeight = TITLE_LINE_DP * 2f * scale
        val labelHeight = LABEL_LINE_DP * scale
        val textBlock = titleHeight + 4f + labelHeight

        val capacity = when (layout) {
            ShelfLayout.LIST -> {
                val textWithProgress = textBlock + 6f + 3f
                val itemHeight = 16f + max(LIST_COVER_HEIGHT_DP, textWithProgress)
                val rows = fitRows(height, itemHeight, LIST_SPACING_DP)
                rows
            }

            ShelfLayout.GRID, ShelfLayout.STAGGERED -> {
                val columnWidth = (width - GRID_HORIZONTAL_GAP_DP) / GRID_COLUMNS
                val innerWidth = max(0f, columnWidth - 16f)
                val ratio = if (layout == ShelfLayout.STAGGERED) {
                    STAGGERED_MIN_COVER_RATIO
                } else {
                    GRID_COVER_RATIO
                }
                val cardHeight = 16f + innerWidth / ratio + 8f + textBlock + 8f + 3f
                val rows = fitRows(height, cardHeight, GRID_VERTICAL_GAP_DP)
                rows * GRID_COLUMNS
            }
        }
        return max(1, capacity)
    }

    private fun fitRows(availableHeightDp: Float, itemHeightDp: Float, spacingDp: Float): Int {
        if (availableHeightDp <= 0f || itemHeightDp <= 0f) return 0
        if (availableHeightDp < itemHeightDp) return 0
        return floor((availableHeightDp + spacingDp) / (itemHeightDp + spacingDp)).toInt()
            .coerceAtLeast(0)
    }
}
