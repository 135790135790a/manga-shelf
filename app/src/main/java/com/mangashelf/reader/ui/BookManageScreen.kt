package com.mangashelf.reader.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.mangashelf.reader.data.Book
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 漫画管理（v11）：按书架当前顺序展示全部漫画，拖动右侧手柄调整顺序。
 * 只有点「保存」才写库；取消/返回时有改动会二次确认。
 *
 * 冲突处理：保存时由 BookRepository 以「当前数据库全部书」为基准合并——
 * 编辑期间删除的书自动忽略；新导入的书保持相对顺序接在末尾；不产生重复项、不丢书。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookManageScreen(
    onBack: () -> Unit
) {
    val viewModel: ShelfViewModel = viewModel()
    val context = androidx.compose.ui.platform.LocalContext.current
    val ordered by viewModel.shelfOrderedBooks.collectAsStateWithLifecycle()
    val covers by viewModel.covers.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val items = remember { mutableStateListOf<Book>() }
    var baseline by remember { mutableStateOf<List<Long>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var showDiscard by remember { mutableStateOf(false) }
    var showReset by remember { mutableStateOf(false) }

    // 初次进入时按书架当前顺序填充；编辑过程中数据库变化不覆盖本地草稿，保存时统一合并。
    LaunchedEffect(ordered) {
        if (!loaded && ordered.isNotEmpty()) {
            items.clear()
            items.addAll(ordered)
            baseline = ordered.map { it.id }
            loaded = true
        }
    }

    val dirty = loaded && items.map { it.id } != baseline
    val attemptBack: () -> Unit = {
        if (dirty) showDiscard = true else onBack()
    }
    BackHandler { attemptBack() }

    val listState = rememberLazyListState()
    var draggingId by remember { mutableStateOf<Long?>(null) }
    var ghostTop by remember { mutableStateOf(0f) }
    var dragHeight by remember { mutableStateOf(0f) }
    val primary = MaterialTheme.colorScheme.primary
    val surface = MaterialTheme.colorScheme.surface
    val edgePx = with(density) { 88.dp.toPx() }
    val maxStepPx = with(density) { 30.dp.toPx() }
    val handleWidth = with(density) { 52.dp.toPx() }

    /** 手指/浮起项移到哪一格，就把被拖项换到哪一格（Lazy 按 key 保持复用，不丢项）。 */
    fun reorderAtGhost() {
        val id = draggingId ?: return
        val info = listState.layoutInfo
        if (info.visibleItemsInfo.isEmpty() || items.isEmpty()) return
        val center = ghostTop + dragHeight / 2f
        val target = when {
            center < info.viewportStartOffset -> 0
            center > info.viewportEndOffset -> items.lastIndex
            else -> info.visibleItemsInfo.minByOrNull {
                abs((it.offset + it.size / 2f) - center)
            }?.index ?: return
        }.coerceIn(0, items.lastIndex)
        val from = items.indexOfFirst { it.id == id }
        if (from < 0 || from == target) return
        val moved = items.removeAt(from)
        items.add(target, moved)
    }

    val beginDrag: (Book) -> Unit = begin@{ book ->
        if (draggingId != null) return@begin
        val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == book.id }
        if (info != null) {
            draggingId = book.id
            ghostTop = info.offset.toFloat()
            dragHeight = info.size.toFloat()
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }
    val dragBy: (Float) -> Unit = drag@{ dy ->
        if (draggingId == null) return@drag
        val info = listState.layoutInfo
        val minTop = info.viewportStartOffset.toFloat()
        val maxTop = (info.viewportEndOffset - dragHeight).coerceAtLeast(minTop.toFloat())
        ghostTop = (ghostTop + dy).coerceIn(minTop, maxTop)
        reorderAtGhost()
    }
    val endDrag: () -> Unit = {
        draggingId = null
    }

    // 拖到列表上下边缘自动滚动；滚动后重新计算落点，因此长书架也能一路拖到底。
    LaunchedEffect(draggingId) {
        if (draggingId == null) return@LaunchedEffect
        while (isActive) {
            val info = listState.layoutInfo
            if (info.visibleItemsInfo.isNotEmpty()) {
                val center = ghostTop + dragHeight / 2f
                val delta = when {
                    center < info.viewportStartOffset + edgePx -> {
                        val strength = ((info.viewportStartOffset + edgePx - center) / edgePx)
                            .coerceIn(0.15f, 1f)
                        -strength * maxStepPx
                    }
                    center > info.viewportEndOffset - edgePx -> {
                        val strength = ((center - (info.viewportEndOffset - edgePx)) / edgePx)
                            .coerceIn(0.15f, 1f)
                        strength * maxStepPx
                    }
                    else -> 0f
                }
                if (delta != 0f && listState.scrollBy(delta) != 0f) reorderAtGhost()
            }
            delay(16)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("漫画管理") },
                navigationIcon = {
                    IconButton(onClick = attemptBack, enabled = !saving) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    TextButton(
                        onClick = { showReset = true },
                        enabled = !saving
                    ) { Text("恢复默认") }
                    TextButton(
                        onClick = {
                            if (saving) return@TextButton
                            saving = true
                            scope.launch {
                                val ids = items.map { it.id }
                                val ok = viewModel.saveManualOrder(ids)
                                saving = false
                                if (ok) {
                                    baseline = ids
                                    onBack()
                                } else {
                                    android.widget.Toast.makeText(
                                        context, "保存失败，请重试", android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        },
                        enabled = dirty && !saving
                    ) { Text(if (saving) "保存中…" else "保存") }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Text(
                text = "按住右侧手柄拖动调整顺序；普通上下滑动仍然是滚动列表。调整后点「保存」才会生效。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            if (items.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("📚", style = MaterialTheme.typography.headlineLarge)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "书架还是空的，先去导入漫画吧",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 96.dp)
                    ) {
                        items(items, key = { it.id }) { book ->
                            val dragging = draggingId == book.id
                            ManageRow(
                                book = book,
                                cover = covers[book.id].orEmpty(),
                                dragging = dragging,
                                onRowDragStart = { beginDrag(book) },
                                onHandleDragStart = { beginDrag(book) },
                                onDrag = dragBy,
                                onDragEnd = endDrag,
                                modifier = Modifier.height(84.dp)
                            )
                        }
                    }
                    // 浮起层：跟随手指、半透明、轻微放大并带阴影。只负责显示，不接收事件。
                    val dragged = items.firstOrNull { it.id == draggingId }
                    if (dragged != null && dragHeight > 0f) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .offset { IntOffset(0, ghostTop.roundToInt()) }
                                .height(with(density) { dragHeight.toDp() })
                                .zIndex(10f)
                                .graphicsLayer {
                                    alpha = 0.93f
                                    scaleX = 1.02f
                                    scaleY = 1.02f
                                },
                            color = surface,
                            shape = RoundedCornerShape(14.dp),
                            shadowElevation = 10.dp,
                            tonalElevation = 3.dp
                        ) {
                            ManageRowContent(
                                book = dragged,
                                cover = covers[dragged.id].orEmpty(),
                                dragging = false,
                                handle = true,
                                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp)
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = attemptBack,
                        enabled = !saving,
                        modifier = Modifier.weight(1f)
                    ) { Text("取消") }
                    Button(
                        onClick = {
                            if (!dirty || saving) return@Button
                            saving = true
                            scope.launch {
                                val ids = items.map { it.id }
                                val ok = viewModel.saveManualOrder(ids)
                                saving = false
                                if (ok) {
                                    baseline = ids
                                    onBack()
                                } else {
                                    android.widget.Toast.makeText(
                                        context, "保存失败，请重试", android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        },
                        enabled = dirty && !saving,
                        modifier = Modifier.weight(1f)
                    ) { Text(if (saving) "保存中…" else "保存") }
                }
            }
        }
    }

    if (showDiscard) {
        AlertDialog(
            onDismissRequest = { showDiscard = false },
            title = { Text("放弃修改？") },
            text = { Text("当前顺序尚未保存，返回后本次调整将不会生效。") },
            confirmButton = {
                TextButton(onClick = {
                    showDiscard = false
                    onBack()
                }) { Text("放弃") }
            },
            dismissButton = {
                TextButton(onClick = { showDiscard = false }) { Text("继续编辑") }
            }
        )
    }
    if (showReset) {
        AlertDialog(
            onDismissRequest = { showReset = false },
            title = { Text("恢复默认排序？") },
            text = { Text("将清除手动调整的顺序，按原来的默认排序规则重新排列全部漫画。") },
            confirmButton = {
                TextButton(onClick = {
                    showReset = false
                    if (saving) return@TextButton
                    saving = true
                    scope.launch {
                        val ok = viewModel.resetManualOrder()
                        saving = false
                        android.widget.Toast.makeText(
                            context,
                            if (ok) "已恢复默认排序" else "恢复默认排序失败，请重试",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                        if (ok) onBack()
                    }
                }) { Text("恢复默认") }
            },
            dismissButton = {
                TextButton(onClick = { showReset = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun ManageRow(
    book: Book,
    cover: String,
    dragging: Boolean,
    onRowDragStart: () -> Unit,
    onHandleDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val latestRowStart by androidx.compose.runtime.rememberUpdatedState(onRowDragStart)
    val latestHandleStart by androidx.compose.runtime.rememberUpdatedState(onHandleDragStart)
    val latestDrag by androidx.compose.runtime.rememberUpdatedState(onDrag)
    val latestEnd by androidx.compose.runtime.rememberUpdatedState(onDragEnd)
    val borderColor = MaterialTheme.colorScheme.primary

    Row(
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (dragging) 1f else 0f)
            .background(
                if (dragging) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f) else Color.Transparent
            )
            .drawBehind {
                if (dragging) {
                    // 插入位置指示：被让位的空槽顶部画一条高亮线。
                    drawLine(
                        color = borderColor,
                        start = Offset(0f, 2f),
                        end = Offset(size.width, 2f),
                        strokeWidth = 6f
                    )
                }
            }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
                .alpha(if (dragging) 0.22f else 1f)
                .pointerInput(book.id) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            latestRowStart()
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            latestDrag(dragAmount.y)
                        },
                        onDragEnd = { latestEnd() },
                        onDragCancel = { latestEnd() }
                    )
                },
            verticalAlignment = Alignment.CenterVertically
        ) {
            ManageRowContent(
                book = book,
                cover = cover,
                dragging = dragging,
                handle = false,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            modifier = Modifier
                .width(52.dp)
                .fillMaxSize()
                .alpha(if (dragging) 0.35f else 1f)
                .pointerInput(book.id) {
                    detectDragGestures(
                        onDragStart = { latestHandleStart() },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            latestDrag(dragAmount.y)
                        },
                        onDragEnd = { latestEnd() },
                        onDragCancel = { latestEnd() }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Menu,
                contentDescription = "拖动调整顺序",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 行内容（封面、书名、页数/进度）；浮起层复用同一内容。 */
@Composable
private fun ManageRowContent(
    book: Book,
    cover: String,
    dragging: Boolean,
    handle: Boolean,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (cover.isNotBlank()) {
            AsyncImage(
                model = cover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(width = 46.dp, height = 64.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp))
            )
        } else {
            Box(
                modifier = Modifier
                    .size(width = 46.dp, height = 64.dp)
                    .background(
                        MaterialTheme.colorScheme.surfaceVariant,
                        RoundedCornerShape(4.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text("📕", style = MaterialTheme.typography.titleMedium)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Text(
                text = book.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "${
                    if (book.pageCount <= 1) 0 else (book.lastPage.toFloat() / (book.pageCount - 1) * 100)
                        .toInt().coerceIn(0, 100)
                }%  ·  第 ${(book.lastPage + 1).coerceAtMost(book.pageCount)} / ${book.pageCount} 页",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}
