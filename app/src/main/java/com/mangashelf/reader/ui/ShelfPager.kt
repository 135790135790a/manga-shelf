package com.mangashelf.reader.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mangashelf.reader.data.Book
import kotlinx.coroutines.flow.distinctUntilChanged

/** 一次翻页目标。nonce 让「连续点同一个页码」也能重新触发跳页动画。page 从 0 开始。 */
internal data class PagerJump(val page: Int, val nonce: Int)

/**
 * 切页/翻页模式的书架。
 *
 * 一页 = 一屏，由屏幕可用宽高 + 当前布局（网格/列表/瀑布流）+ 字体缩放算出容量。
 * 每页只展示固定数量、禁止页内滚动：这样「返回原页码」就等价于回到原来的整页位置。
 * 页码、当前页都存在 ViewModel 的 StateFlow 里，离开书架去阅读页再回来不会回到第一页。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PagedShelf(
    books: List<Book>,
    covers: Map<Long, String>,
    layout: ShelfLayout,
    showCover: Boolean,
    selection: Set<Long>,
    initialPage: Int,
    jumpRequest: PagerJump?,
    onPageChanged: (Int) -> Unit,
    onTotalPagesChanged: (Int) -> Unit,
    onBookClick: (Long) -> Unit,
    onBookLongClick: (Long) -> Unit
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // 与容量公式共用同一组边距：左右各 16，顶部 8，底部 88（给悬浮导入按钮留出的安全区）。
        val usableWidth = (maxWidth - 32.dp).coerceAtLeast(0.dp).value
        val usableHeight = (maxHeight - 8.dp - 88.dp).coerceAtLeast(0.dp).value
        val capacity = ShelfPaging.pageCapacity(
            layout = layout,
            usableWidthDp = usableWidth,
            usableHeightDp = usableHeight,
            fontScale = LocalDensity.current.fontScale
        )
        val totalPages = ShelfPaging.totalPages(books.size, capacity)

        if (totalPages == 0) {
            // 空数据/异常窄窗口兜底：绝不创建 pageCount=0 的 Pager。
            LaunchedEffect(totalPages) { onTotalPagesChanged(0) }
        } else {
            val safeInitial = ShelfPaging.clampPage(initialPage, totalPages)
            val pagerState = rememberPagerState(
                initialPage = safeInitial,
                pageCount = { totalPages }
            )
            val latestOnPageChanged by rememberUpdatedState(onPageChanged)
            val latestOnTotalPagesChanged by rememberUpdatedState(onTotalPagesChanged)

            // 数据增删/搜索过滤/换布局导致总页数减少时，把当前页夹回最后一页，避免落到空白页。
            LaunchedEffect(totalPages) {
                latestOnTotalPagesChanged(totalPages)
                if (pagerState.currentPage > totalPages - 1) {
                    pagerState.scrollToPage(totalPages - 1)
                }
            }

            // 左右滑动、按钮翻页、数字跳页最终都只改 PagerState；这里把真实页码同步回 ViewModel。
            LaunchedEffect(pagerState) {
                snapshotFlow { pagerState.currentPage }
                    .distinctUntilChanged()
                    .collect { latestOnPageChanged(it) }
            }

            // 新请求会取消上一段动画（animateScrollToPage 内部使用 MutatorMutex），
            // 所以快速连点多个页码只会停到最后一次点击的目标，不会叠加/错位。
            LaunchedEffect(jumpRequest) {
                val request = jumpRequest ?: return@LaunchedEffect
                val target = request.page.coerceIn(0, totalPages - 1)
                if (pagerState.currentPage != target || pagerState.isScrollInProgress) {
                    pagerState.animateScrollToPage(target)
                }
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val start = page * capacity
                if (start >= books.size) return@HorizontalPager
                val end = (start + capacity).coerceAtMost(books.size)
                val pageBooks = books.subList(start, end).toList()
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp)
                ) {
                    when (layout) {
                        ShelfLayout.LIST -> LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            userScrollEnabled = false,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(pageBooks, key = { it.id }) { book ->
                                BookRow(
                                    book = book,
                                    coverPath = covers[book.id].orEmpty(),
                                    showCover = showCover,
                                    selected = selection.contains(book.id),
                                    onClick = { onBookClick(book.id) },
                                    onLongClick = { onBookLongClick(book.id) }
                                )
                            }
                        }

                        ShelfLayout.GRID -> LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            modifier = Modifier.fillMaxSize(),
                            userScrollEnabled = false,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            items(pageBooks, key = { it.id }) { book ->
                                BookCard(
                                    book = book,
                                    coverPath = covers[book.id].orEmpty(),
                                    showCover = showCover,
                                    selected = selection.contains(book.id),
                                    onClick = { onBookClick(book.id) },
                                    onLongClick = { onBookLongClick(book.id) }
                                )
                            }
                        }

                        ShelfLayout.STAGGERED -> LazyVerticalStaggeredGrid(
                            columns = StaggeredGridCells.Fixed(2),
                            modifier = Modifier.fillMaxSize(),
                            userScrollEnabled = false,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalItemSpacing = 18.dp
                        ) {
                            items(pageBooks, key = { it.id }) { book ->
                                BookCard(
                                    book = book,
                                    coverPath = covers[book.id].orEmpty(),
                                    showCover = showCover,
                                    coverRatio = 0.60f + (book.id % 4).toFloat() * 0.06f,
                                    selected = selection.contains(book.id),
                                    onClick = { onBookClick(book.id) },
                                    onLongClick = { onBookLongClick(book.id) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 书架底部固定条：总页数、上一页/下一页、1..N 数字条、自定义跳页入口。
 * onSelectPage 给的是 0 起始下标，调用方转成 PagerJump 去驱动 PagerState。
 */
@Composable
internal fun ShelfPagerBar(
    currentPage: Int,
    totalPages: Int,
    onSelectPage: (Int) -> Unit,
    onCustomJump: () -> Unit
) {
    val pageListState = rememberLazyListState(
        initialFirstVisibleItemIndex = (currentPage - 1).coerceAtLeast(0)
    )
    LaunchedEffect(currentPage, totalPages) {
        if (totalPages > 0) {
            val target = currentPage.coerceIn(0, totalPages - 1)
            val visible = pageListState.layoutInfo.visibleItemsInfo.any { it.index == target }
            if (!visible) pageListState.animateScrollToItem(target)
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        tonalElevation = 3.dp,
        shadowElevation = 6.dp,
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "第 ${currentPage + 1} / $totalPages 页",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onCustomJump) { Text("自定义跳页") }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { onSelectPage((currentPage - 1).coerceAtLeast(0)) },
                    enabled = currentPage > 0,
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) { Text("上一页") }
                LazyRow(
                    state = pageListState,
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(totalPages, key = { it }) { index ->
                        val selected = index == currentPage
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primary
                                    else Color.Transparent
                                )
                                .clickable { onSelectPage(index) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${index + 1}",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }
                TextButton(
                    onClick = { onSelectPage((currentPage + 1).coerceAtMost(totalPages - 1)) },
                    enabled = currentPage < totalPages - 1,
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) { Text("下一页") }
            }
        }
    }
}

/**
 * 自定义跳页输入框。校验统一走 ShelfPaging.validateCustomJump（纯函数，有单测）；
 * 失败只在输入框下方给出友好提示，不关闭弹窗、不改页码、不抛异常。
 */
@Composable
internal fun CustomJumpDialog(
    totalPages: Int,
    onDismiss: () -> Unit,
    onJump: (Int) -> Unit
) {
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自定义跳页") },
        text = {
            Column {
                Text(
                    text = "当前共 $totalPages 页，请输入 1 ~ $totalPages 的页码",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("页码") },
                    placeholder = { Text("例如 3") },
                    isError = error != null,
                    supportingText = {
                        error?.let { Text(it) }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when (val result = ShelfPaging.validateCustomJump(input, totalPages)) {
                    is JumpValidation.Valid -> onJump(result.page - 1)
                    is JumpValidation.Invalid -> error = result.message
                }
            }) { Text("跳转") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
