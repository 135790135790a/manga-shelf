package com.mangashelf.reader.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.mangashelf.reader.importer.ArchiveGroup
import com.mangashelf.reader.importer.ArchiveGrouping
import com.mangashelf.reader.importer.ArchiveImageEntry
import com.mangashelf.reader.importer.FolderImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class PreviewGroup(
    val key: String,
    val name: String,
    val entries: List<ArchiveImageEntry>,
    val thumbnail: String?,
    val enabled: Boolean = true
)

/**
 * v1.7：压缩包分组预览。用户确认前不写数据库；支持重命名、合并、拆分、跳过某组。
 * 预览状态只存在于内存，取消/返回即丢弃，不会影响书架。
 */
@Composable
fun ArchiveGroupPreviewDialog(
    uri: Uri,
    initialGroups: List<ArchiveGroup>,
    initialThumbnails: Map<String, String>,
    onDismiss: () -> Unit,
    onConfirm: (List<ArchiveGroup>) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val groups = remember(uri) {
        mutableStateListOf<PreviewGroup>().apply {
            addAll(initialGroups.map { g ->
                PreviewGroup(g.key, g.name, g.entries, initialThumbnails[g.key])
            })
        }
    }
    var nextKey by remember { mutableStateOf(0) }
    var renameTarget by remember { mutableStateOf<PreviewGroup?>(null) }
    var mergeSource by remember { mutableStateOf<PreviewGroup?>(null) }
    var splitTarget by remember { mutableStateOf<PreviewGroup?>(null) }

    val enabledGroups = groups.filter { it.enabled && it.entries.isNotEmpty() }
    val totalPages = groups.sumOf { it.entries.size }

    /** 合并/拆分后首图变了，后台重新提取这一组的小缩略图。 */
    fun refreshThumb(key: String, entry: ArchiveImageEntry) {
        scope.launch {
            val dest = File(File(context.cacheDir, "archive_preview"), "thumb_${System.nanoTime()}.jpg")
            val ok = withContext(Dispatchers.IO) {
                ArchiveGrouping.extractThumbnail(context, uri, entry.name, dest)
            }
            if (ok) {
                val index = groups.indexOfFirst { it.key == key }
                if (index >= 0) groups[index] = groups[index].copy(thumbnail = dest.absolutePath)
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "分组预览",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onDismiss) { Text("取消") }
                }
                Text(
                    text = "识别到 ${groups.size} 组、共 $totalPages 张图。请确认要导入的分组，可重命名、合并或拆分；取消勾选的分组不会导入。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(groups, key = { it.key }) { group ->
                        GroupPreviewCard(
                            group = group,
                            canMerge = groups.size > 1,
                            onRename = { renameTarget = group },
                            onMerge = { mergeSource = group },
                            onSplit = { splitTarget = group },
                            onToggle = {
                                val index = groups.indexOfFirst { it.key == group.key }
                                if (index >= 0) groups[index] = groups[index].copy(enabled = !group.enabled)
                            }
                        )
                    }
                }
                Surface(tonalElevation = 3.dp, shadowElevation = 8.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "将导入 ${enabledGroups.size} 本 · ${enabledGroups.sumOf { it.entries.size }} 页",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            enabled = enabledGroups.isNotEmpty(),
                            onClick = {
                                onConfirm(enabledGroups.map { g ->
                                    ArchiveGroup(g.key, g.name, g.entries)
                                })
                            }
                        ) { Text("开始导入") }
                    }
                }
            }
        }
    }

    renameTarget?.let { target ->
        var text by remember(target.key) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("重命名") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("漫画名") }
                )
            },
            confirmButton = {
                TextButton(
                    enabled = text.isNotBlank(),
                    onClick = {
                        val index = groups.indexOfFirst { it.key == target.key }
                        if (index >= 0) groups[index] = groups[index].copy(name = text.trim())
                        renameTarget = null
                    }
                ) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("取消") } }
        )
    }

    mergeSource?.let { source ->
        val otherGroups = groups.filter { it.key != source.key }
        AlertDialog(
            onDismissRequest = { mergeSource = null },
            title = { Text("合并「${source.name}」到") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(otherGroups, key = { it.key }) { other ->
                        TextButton(
                            onClick = {
                                val sourceIndex = groups.indexOfFirst { it.key == source.key }
                                val targetIndex = groups.indexOfFirst { it.key == other.key }
                                if (sourceIndex >= 0 && targetIndex >= 0) {
                                    val target = groups[targetIndex]
                                    val merged = (target.entries + source.entries)
                                        .distinctBy { it.name }
                                        .sortedWith(Comparator { a, b ->
                                            FolderImporter.compareNatural(a.name, b.name)
                                        })
                                    groups[targetIndex] = target.copy(
                                        entries = merged,
                                        enabled = target.enabled || source.enabled
                                    )
                                    groups.removeAt(sourceIndex)
                                    merged.firstOrNull()?.let { refreshThumb(target.key, it) }
                                }
                                mergeSource = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "${other.name}（${other.entries.size} 页）",
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            },
            confirmButton = { },
            dismissButton = { TextButton(onClick = { mergeSource = null }) { Text("取消") } }
        )
    }

    splitTarget?.let { target ->
        var splitAt by remember(target.key) {
            mutableStateOf((target.entries.size / 2 + 1).coerceIn(2, target.entries.size))
        }
        var newName by remember(target.key) { mutableStateOf("${target.name} (2)") }
        AlertDialog(
            onDismissRequest = { splitTarget = null },
            title = { Text("拆分为两组") },
            text = {
                Column {
                    Text(
                        "当前共 ${target.entries.size} 页。拆分后原组保留前面的页，新组从填写的页码开始。",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = splitAt.toString(),
                        onValueChange = { input -> input.filter { it.isDigit() }.take(6).toIntOrNull()?.let { splitAt = it } },
                        singleLine = true,
                        label = { Text("新组起始页（1-${target.entries.size}）") }
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        singleLine = true,
                        label = { Text("新组名称") }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = newName.isNotBlank() && splitAt in 2..target.entries.size,
                    onClick = {
                        val index = groups.indexOfFirst { it.key == target.key }
                        if (index >= 0) {
                            val old = groups[index]
                            val first = old.entries.take(splitAt - 1)
                            val second = old.entries.drop(splitAt - 1)
                            val newKey = "${old.key}-split-${nextKey++}"
                            groups[index] = old.copy(entries = first)
                            groups.add(index + 1, PreviewGroup(
                                key = newKey, name = newName.trim(), entries = second, thumbnail = null
                            ))
                            refreshThumb(newKey, second.first())
                        }
                        splitTarget = null
                    }
                ) { Text("拆分") }
            },
            dismissButton = { TextButton(onClick = { splitTarget = null }) { Text("取消") } }
        )
    }
}

@Composable
private fun GroupPreviewCard(
    group: PreviewGroup,
    canMerge: Boolean,
    onRename: () -> Unit,
    onMerge: () -> Unit,
    onSplit: () -> Unit,
    onToggle: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(width = 48.dp, height = 64.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    val thumb = group.thumbnail
                    if (!thumb.isNullOrBlank() && File(thumb).exists()) {
                        AsyncImage(
                            model = File(thumb),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text(
                            "无图",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = group.name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = if (group.enabled) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${group.entries.size} 页" + if (!group.enabled) " · 不导入" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Checkbox(
                    checked = group.enabled,
                    onCheckedChange = { onToggle() }
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onRename) { Text("重命名") }
                TextButton(onClick = onMerge, enabled = canMerge) { Text("合并") }
                TextButton(onClick = onSplit, enabled = group.entries.size >= 2) { Text("拆分") }
                TextButton(onClick = onToggle) { Text(if (group.enabled) "不导入" else "恢复导入") }
            }
        }
    }
}
