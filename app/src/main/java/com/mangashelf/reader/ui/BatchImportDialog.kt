package com.mangashelf.reader.ui

import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/**
 * 分批导入里已经添加进来的一个文件夹。
 *
 * 每个 [BatchPick] 对应 `ShelfViewModel.importFolders` 里的一个批次：
 * 该文件夹下每个子文件夹是一本书。
 */
data class BatchPick(
    val uri: Uri,
    val name: String,
    val bookCount: Int,
    val pageCount: Int,
    val bytes: Long,
    val truncated: Boolean
)

/**
 * 多选状态的纯逻辑，UI 只保存一个 Set<String>，每次点击按 key 增删。
 * 用 Set 判断选中，避免长列表里每次点击都全量遍历比较。
 */
internal object BatchImportSelection {
    fun toggle(selected: Set<String>, key: String): Set<String> =
        if (key in selected) selected - key else selected + key

    fun all(keys: Collection<String>): Set<String> = keys.toSet()

    fun retainAvailable(selected: Set<String>, available: Collection<String>): Set<String> {
        if (selected.isEmpty()) return selected
        val availableSet = available.toSet()
        return selected.filterTo(LinkedHashSet()) { it in availableSet }
    }

    /** 按列表原顺序挑出选中的项，结果不会包含已从列表移除的 Uri。 */
    fun selectedUris(picks: List<BatchPick>, selected: Set<String>): List<Uri> =
        picks.asSequence().filter { it.uri.toString() in selected }.map { it.uri }.toList()
}

/**
 * 分批导入对话框。
 *
 * v1.6.9：支持长按任意一项进入多选，勾选后只导入选中的批次。
 * 选择状态放在本界面的 Compose state 中（Set<String>），退出多选就清空；
 * 对话框关闭重建时自然回到普通模式，不会留下空操作栏或异常选中。
 *
 * 为什么不直接多选文件夹：Android 的 SAF 里 `ACTION_OPEN_DOCUMENT` 只能选文件，
 * 能选目录的 `ACTION_OPEN_DOCUMENT_TREE` 只允许单选。所以这里改成
 * 「反复点『添加文件夹』逐个加进来 → 列出已选 → 再点开始导入」，
 * 目录多选由 App 自己承担，不依赖系统选择器。
 */
@Composable
fun BatchImportDialog(
    picks: List<BatchPick>,
    scanning: Boolean,
    onAddFolder: () -> Unit,
    onRemove: (Uri) -> Unit,
    onClear: () -> Unit,
    onStart: (List<Uri>) -> Unit,
    onDismiss: () -> Unit
) {
    var selectMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var started by remember { mutableStateOf(false) }
    val pickKeys = remember(picks) { picks.map { it.uri.toString() } }

    // 列表增删（清空、移除、重新扫描）后同步清理选中集，避免选中已经不在列表里的项。
    LaunchedEffect(picks) {
        selected = BatchImportSelection.retainAvailable(selected, pickKeys)
        if (picks.isEmpty()) {
            selectMode = false
            selected = emptySet()
        }
    }

    val targets = if (selectMode) {
        BatchImportSelection.selectedUris(picks, selected)
    } else {
        picks.map { it.uri }
    }
    val canStart = targets.isNotEmpty() && !scanning && !started
    val startImport = {
        if (canStart) {
            started = true
            onStart(targets)
        }
    }
    val exitSelectMode = {
        selectMode = false
        selected = emptySet()
    }

    AlertDialog(
        onDismissRequest = {
            // 多选时按返回键先回到普通模式，再按一次才关闭对话框。
            if (selectMode) {
                exitSelectMode()
            } else {
                onDismiss()
            }
        },
        title = { Text("分批导入") },
        text = {
            Column {
                Text(
                    "每个文件夹成为一批，文件夹里每个子文件夹是一本书。" +
                        "批次按顺序导入，可暂停、跳过或单独重试。",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))

                if (scanning) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LinearProgressIndicator(Modifier.size(18.dp))
                        Spacer(Modifier.size(10.dp))
                        Text("正在读取文件夹…", fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                }

                if (picks.isNotEmpty()) {
                    if (selectMode) {
                        BatchSelectionBar(
                            selectedCount = selected.size,
                            allSelected = selected.size == picks.size,
                            enabled = !scanning && !started,
                            canImport = canStart,
                            onSelectAll = { selected = BatchImportSelection.all(pickKeys) },
                            onClearSelection = { selected = emptySet() },
                            onBatchImport = startImport,
                            onExit = exitSelectMode
                        )
                    } else {
                        Text(
                            "长按任意一项可进入多选",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }

                if (picks.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "还没添加文件夹。\n点下面的「添加文件夹」选一个父目录，" +
                                "确认里面的子文件夹就是你要的每一本。",
                            fontSize = 13.sp,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = if (selectMode) 190.dp else 260.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(picks, key = { it.uri.toString() }) { pick ->
                            val key = pick.uri.toString()
                            PickRow(
                                pick = pick,
                                selectMode = selectMode,
                                checked = key in selected,
                                onClick = {
                                    if (selectMode) {
                                        selected = BatchImportSelection.toggle(selected, key)
                                    }
                                },
                                onLongPress = {
                                    if (!selectMode) selectMode = true
                                    selected = BatchImportSelection.toggle(selected, key)
                                },
                                onRemove = { onRemove(pick.uri) }
                            )
                        }
                    }
                }

                if (picks.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    val totalBooks = picks.sumOf { it.bookCount }
                    val totalBytes = picks.sumOf { it.bytes }
                    Text(
                        "共 ${picks.size} 批 · ${totalBooks} 本 · 约 ${humanSize(totalBytes)}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (selectMode) {
                        Text(
                            if (selected.isEmpty()) "请勾选要导入的批次" else "将只导入选中的 ${selected.size} 批",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = startImport, enabled = canStart) {
                Text(
                    when {
                        selectMode -> "批量导入（${selected.size} 项）"
                        picks.isEmpty() -> "开始导入"
                        else -> "开始导入（${picks.size} 批）"
                    }
                )
            }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = {
                        exitSelectMode()
                        started = false
                        onClear()
                    },
                    enabled = picks.isNotEmpty() && !scanning
                ) {
                    Text("清空")
                }
                TextButton(onClick = onAddFolder, enabled = !scanning) {
                    Text("添加文件夹")
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}

/** 顶部多选操作栏：已选数量、全选/取消全选、批量导入和退出多选。 */
@Composable
private fun BatchSelectionBar(
    selectedCount: Int,
    allSelected: Boolean,
    enabled: Boolean,
    canImport: Boolean,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onBatchImport: () -> Unit,
    onExit: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 2.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "已选 $selectedCount 项",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = onBatchImport,
                    enabled = enabled && canImport,
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Text("批量导入", fontSize = 12.sp)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = onSelectAll,
                    enabled = enabled && !allSelected,
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Text("全选", fontSize = 12.sp)
                }
                TextButton(
                    onClick = onClearSelection,
                    enabled = enabled && selectedCount > 0,
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Text("取消全选", fontSize = 12.sp)
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = onExit,
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Text("退出多选", fontSize = 12.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PickRow(
    pick: BatchPick,
    selectMode: Boolean,
    checked: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onRemove: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selectMode && checked) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongPress)
    ) {
        Row(
            modifier = Modifier.padding(
                start = if (selectMode) 4.dp else 14.dp,
                end = 6.dp,
                top = 10.dp,
                bottom = 10.dp
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectMode) {
                Checkbox(checked = checked, onCheckedChange = { onClick() })
            }
            Column(Modifier.weight(1f)) {
                Text(
                    pick.name,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                val meta = buildString {
                    append("${pick.bookCount} 本")
                    if (pick.pageCount > 0) append(" · ${pick.pageCount} 页")
                    append(" · 约 ${humanSize(pick.bytes)}")
                    if (pick.truncated) append(" · 统计已截断")
                }
                Text(
                    meta,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!selectMode) {
                TextButton(onClick = onRemove) { Text("移除", fontSize = 13.sp) }
            }
        }
    }
}

/** 1024 进制，保留一位小数；给界面看的粗略大小，不需要精确到字节 */
internal fun humanSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    if (bytes < 1024L) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes / 1024.0
    var index = 0
    while (value >= 1024.0 && index < units.lastIndex) {
        value /= 1024.0
        index++
    }
    return String.format(Locale.US, "%.1f %s", value, units[index])
}
