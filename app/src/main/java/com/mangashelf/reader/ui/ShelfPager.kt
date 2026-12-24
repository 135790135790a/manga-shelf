package com.mangashelf.reader.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.mangashelf.reader.data.Book
import com.mangashelf.reader.ui.theme.ComicScrim
import kotlinx.coroutines.flow.distinctUntilChanged
import java.io.File

/** 一次翻页目标。nonce 让「连续点同一个页码」也能重新触发跳页动画。page 从 0 开始。 */
internal data class PagerJump(val page: Int, val nonce: Int)

/**
 * 切页/翻页模式的书架（v1.6.7 改版）。
 *
 * 固定 2×2 网格，每页 4 本：容量统一来自 ShelfPaging.ITEMS_PER_PAGE，总页数、页码条、
 * 自定义跳页范围都跟着同一组常量走。每页一屏完整展示、禁止页内滚动，所以「返回原页码」
 * 就等于回到原来的整页位置；当前页仍由 ViewModel 的 pagedPage 保存。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PagedShelf(
    books: List<Book>,
    covers: Map<Long, String>,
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
        // 可用高度很紧时（小屏横屏）收紧间距，把更多高度让给卡片。
        val gridGap = if (maxWidth < 360.dp || maxHeight < 480.dp) 8.dp else 12.dp
        // 总页数永远 >= 1，空书架由 ShelfScreen 的 EmptyShelf 分支处理。
        val totalPages = ShelfPaging.totalPages(books.size)
        val safeInitial = ShelfPaging.clampPage(initialPage, totalPages)
        val pagerState = rememberPagerState(
            initialPage = safeInitial,
            pageCount = { totalPages }
        )
        val latestOnPageChanged by rememberUpdatedState(onPageChanged)
        val latestOnTotalPagesChanged by rememberUpdatedState(onTotalPagesChanged)

        // 数据增删/搜索过滤导致总页数减少时，把当前页夹回最后一页，避免空白页。
        LaunchedEffect(totalPages) {
            latestOnTotalPagesChanged(totalPages)
            if (pagerState.currentPage > totalPages - 1) {
                pagerState.scrollToPage(totalPages - 1)
            }
        }

        // 左右滑动、按钮、页码条最终都只改 PagerState；这里把真实页码同步回 ViewModel。
        LaunchedEffect(pagerState) {
            snapshotFlow { pagerState.currentPage }
                .distinctUntilChanged()
                .collect { latestOnPageChanged(it) }
        }

        // 新请求会取消上一段动画；快速连点只会落到最后一个目标，不会叠加/错位。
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
            val bounds = ShelfPaging.pageBounds(books.size, page)
            val pageBooks = if (bounds.isEmpty()) emptyList()
            else books.subList(bounds.first, bounds.last + 1).toList()

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(gridGap)
                ) {
                    repeat(ShelfPaging.PAGED_ROWS) { row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(gridGap)
                        ) {
                            repeat(ShelfPaging.PAGED_COLUMNS) { column ->
                                val index = row * ShelfPaging.PAGED_COLUMNS + column
                                val book = pageBooks.getOrNull(index)
                                if (book == null) {
                                    // 最后一页不足四本：空位保持同尺寸，不拉伸现有卡片。
                                    Spacer(Modifier.weight(1f).fillMaxHeight())
                                } else {
                                    PagedBookCard(
                                        book = book,
                                        coverPath = covers[book.id].orEmpty(),
                                        showCover = showCover,
                                        selected = selection.contains(book.id),
                                        onClick = { onBookClick(book.id) },
                                        onLongClick = { onBookLongClick(book.id) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 2×2 切页模式的卡片。与列表模式的 BookCard 同一套圆角/选中边框/角标样式，
 * 但尺寸完全由格子决定：可用宽高均分给四张卡，封面用 ContentScale.Crop 等比裁切。
 *
 * 高度不足时逐级降级（两行标题 → 一行标题 → 只显示封面），保证任何尺寸下四张卡都
 * 装得下且不互相覆盖、不把标题/说明挤出框外。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PagedBookCard(
    book: Book,
    coverPath: String,
    showCover: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .then(
                if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape)
                else Modifier
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(6.dp)
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val compact = maxWidth < 150.dp || maxHeight < 220.dp
            val titleStyle = MaterialTheme.typography.titleSmall.copy(
                fontSize = if (compact) 13.sp else 14.sp,
                lineHeight = if (compact) 16.sp else 18.sp
            )
            val labelStyle = MaterialTheme.typography.labelSmall.copy(
                fontSize = if (compact) 10.sp else 11.sp,
                lineHeight = if (compact) 12.sp else 14.sp
            )
            val badgeStyle = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.sp,
                lineHeight = 11.sp
            )
            val titleLine = with(density) { titleStyle.lineHeight.toDp() }
            val labelLine = with(density) { labelStyle.lineHeight.toDp() }
            val gapCover = if (compact) 3.dp else 4.dp
            val gapLine = 2.dp
            val progressHeight = 2.dp

            // 这里按“最坏情况（两行标题 + 一行说明 + 进度条）”先扣掉文字高度，剩余全部给封面，
            // 所以文字变多/换行不会把卡片撑出格子，封面也不会被挤到重叠。
            val fullFixed = titleLine * 2 + gapCover + gapLine + labelLine + gapLine + progressHeight
            val oneLineFixed = titleLine + gapCover + gapLine + labelLine + gapLine + progressHeight
            val titleOnlyFixed = titleLine + gapLine
            val titleLines = if (maxHeight >= fullFixed) 2 else 1
            val withMeta = maxHeight >= oneLineFixed
            val withTitle = maxHeight >= titleOnlyFixed
            val titleGap = if (withMeta) gapCover else gapLine
            val fixedHeight = when {
                withMeta -> titleLine * titleLines + titleGap + gapLine + labelLine + gapLine + progressHeight
                withTitle -> titleLine + titleGap
                else -> 0.dp
            }
            val coverHeight = (maxHeight - fixedHeight).coerceAtLeast(0.dp)

            Column(Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(coverHeight)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    AsyncImage(
                        model = if (showCover) File(coverPath) else null,
                        contentDescription = book.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        error = ColorPainter(MaterialTheme.colorScheme.surfaceVariant)
                    )
                    if (selected) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .padding(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    if (book.lastPage > 0) {
                        Text(
                            text = "读到 ${book.lastPage + 1} 页",
                            style = badgeStyle,
                            color = Color.White,
                            maxLines = 1,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(6.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(ComicScrim)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                if (withTitle) {
                    Spacer(Modifier.height(titleGap))
                    Text(
                        text = book.title,
                        style = titleStyle,
                        maxLines = titleLines,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(titleLine * titleLines)
                    )
                    if (withMeta) {
                        Spacer(Modifier.height(gapLine))
                        Text(
                            text = "共 ${book.pageCount} 页 · ${if (book.rtl) "右→左" else "左→右"}",
                            style = labelStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(labelLine)
                        )
                        Spacer(Modifier.height(gapLine))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(progressHeight)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(book.progressFraction)
                                    .fillMaxHeight()
                                    .background(MaterialTheme.colorScheme.primary)
                            )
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
