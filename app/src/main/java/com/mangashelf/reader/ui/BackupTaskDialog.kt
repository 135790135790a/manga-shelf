package com.mangashelf.reader.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.mangashelf.reader.data.BackupTaskManager
import com.mangashelf.reader.data.BackupUiState
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

/**
 * 导出 / 恢复备份的统一进度与结果界面（v1.7）。
 *
 * 进度来自进程级单例 BackupTaskManager 的 StateFlow，所以从设置页退出、切后台
 * 再回来，看到的都是真实值；本对话框只做展示，不持有任务生命周期。
 */
@Composable
fun BackupTaskDialog(
    state: BackupUiState,
    onPickExport: () -> Unit,
    onPickRestore: () -> Unit
) {
    val context = LocalContext.current
    // 每次新任务（startedAt 变化）重新弹出；运行中点「后台运行」只隐藏界面，不取消任务
    var hiddenForStart by remember { mutableStateOf<Long?>(null) }
    if (hiddenForStart == state.startedAt) return
    var confirmCancel by remember { mutableStateOf(false) }
    val running = state.running
    val now by produceState(System.currentTimeMillis(), running, state.startedAt) {
        while (running) {
            value = System.currentTimeMillis()
            delay(1000)
        }
    }
    val elapsedMs = if (running) {
        (now - state.startedAt).coerceAtLeast(0L)
    } else state.elapsedMs.coerceAtLeast(0L)
    val percent = BackupTaskManager.percent(state)
    val kindLabel = if (state.kind == "EXPORT") "导出完整备份" else "恢复完整备份"
    val terminal = !running

    Dialog(
        onDismissRequest = { /* 运行中误触外部不关闭；终态由下方按钮关闭 */ },
        properties = DialogProperties(usePlatformDefaultWidth = true, dismissOnBackPress = false, dismissOnClickOutside = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 6.dp,
            modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth()
        ) {
            Column(
                Modifier.padding(20.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = statusIcon(state),
                        contentDescription = null,
                        tint = when (state.phase) {
                            "DONE" -> MaterialTheme.colorScheme.primary
                            "FAILED" -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    Spacer(Modifier.padding(start = 8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(kindLabel, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            BackupTaskManager.phaseLabel(state.phase) + if (running) " · $percent%" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (running) {
                    LinearProgressIndicator(
                        progress = { percent.coerceIn(0, 100) / 100f },
                        modifier = Modifier.fillMaxWidth().height(8.dp)
                    )
                }

                InfoRow("整体进度", "$percent%")
                if (state.total > 0) InfoRow("已处理 / 总条目", "${state.done.coerceAtMost(state.total)} / ${state.total}")
                if (state.currentFile.isNotBlank()) {
                    InfoRow("当前文件", state.currentFile, maxLines = 2)
                }
                if (state.totalBytes > 0L) {
                    InfoRow(
                        if (state.kind == "EXPORT") "已写入 / 预计大小" else "已读取 / 预计大小",
            "${formatSize(state.writtenBytes)} / ${formatSize(state.totalBytes)}"
                    )
                }
                InfoRow("已用时间", formatDuration(elapsedMs))
                if (running && percent in 3..99 && elapsedMs > 3000) {
                    val remain = elapsedMs * (100 - percent) / percent
                    InfoRow("预计剩余", "约 ${formatDuration(remain)}")
                } else if (running) {
                    InfoRow("耗时提示", "任务在后台继续运行，可切到其他应用或锁屏")
                }

                if (state.phase == "DONE") {
                    if (state.message != null) {
                        Text(state.message, style = MaterialTheme.typography.bodyMedium)
                    }
                    HorizontalDivider()
                    if (state.kind == "EXPORT") {
                        state.resultPath?.let { path ->
                            InfoRow("应用内备份", path, maxLines = 3)
                            InfoRow("总耗时", formatDuration(elapsedMs))
                            Text(
                                "所选保存位置已写入并校验；若目标位置的文件被清理，可回到这里重新保存。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { shareBackup(context, state) }) {
                                Icon(Icons.Default.Share, contentDescription = null)
                                Spacer(Modifier.padding(start = 6.dp))
                                Text("分享备份")
                            }
                            OutlinedButton(onClick = { openBackupLocation(context, state) }) {
                                Text("打开所在位置")
                            }
                        }
                        state.targetDisplay(context)?.let { target ->
                            InfoRow("已保存到", target, maxLines = 2)
                        }
                    } else {
                        InfoRow("总耗时", formatDuration(elapsedMs))
                        InfoRow("恢复条目", "${state.resultEntries} 个")
                        state.message?.let { msg ->
                            Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                if (state.phase == "CANCELLED" || state.phase == "FAILED") {
                    state.message?.let { msg ->
                        Text(msg, style = MaterialTheme.typography.bodyMedium)
                    }
                    InfoRow("已用时间", formatDuration(elapsedMs))
                }

                Spacer(Modifier.height(2.dp))
                when {
                    running && confirmCancel -> {
                        Text("确定取消当前${if (state.kind == "EXPORT") "导出" else "恢复"}？已产生的临时文件会被清理。", style = MaterialTheme.typography.bodyMedium)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { confirmCancel = false }) { Text("继续任务") }
                            TextButton(onClick = {
                                confirmCancel = false
                                BackupTaskManager.cancel()
                            }) { Text("确定取消") }
                        }
                    }
                    running -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { confirmCancel = true }) { Text("取消任务") }
                        Button(onClick = { hiddenForStart = state.startedAt }) { Text("后台运行") }
                    }
                    state.phase == "FAILED" -> {
                        if (state.message != null) {
                            Text(
                                if (state.retryable) "可以直接重试；也可重新选择保存位置生成一份完整备份。"
                                else "目标位置写入未完成，请重新选择保存位置生成一份完整备份。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = {
                                BackupTaskManager.dismiss()
                            }) { Text("关闭") }
                            if (state.retryable) {
                                Button(onClick = { BackupTaskManager.retry(context) }) { Text("重试") }
                            }
                            Button(onClick = {
                                BackupTaskManager.dismiss()
                                if (state.kind == "EXPORT") onPickExport() else onPickRestore()
                            }) { Text("重新选择") }
                        }
                    }
                    state.phase == "CANCELLED" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { BackupTaskManager.dismiss() }) { Text("关闭") }
                        Button(onClick = {
                            BackupTaskManager.dismiss()
                            if (state.kind == "EXPORT") onPickExport() else onPickRestore()
                        }) { Text(if (state.kind == "EXPORT") "重新导出" else "重新恢复") }
                    }
                    else -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        if (state.kind == "EXPORT" && state.resultPath != null) {
                            OutlinedButton(onClick = {
                                BackupTaskManager.dismiss()
                                onPickExport()
                            }) { Text("再导出一次") }
                        }
                        Button(onClick = { BackupTaskManager.dismiss() }) { Text("完成") }
                    }
                }

                if (terminal && state.kind == "EXPORT" && state.phase == "DONE") {
                    TextButton(
                        onClick = {
                            val path = state.resultPath ?: return@TextButton
                            runCatching {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("备份文件路径", path))
                            }
                            Toast.makeText(context, "应用内备份路径已复制", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.align(Alignment.End)
                    ) { Text("复制路径") }
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String, maxLines: Int = 1) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun statusIcon(state: BackupUiState): ImageVector = when (state.phase) {
    "DONE" -> Icons.Default.CheckCircle
    "FAILED" -> Icons.Default.Warning
    "CANCELLED" -> Icons.Default.Warning
    else -> Icons.Default.Refresh
}

private fun BackupUiState.targetDisplay(context: Context): String? {
    val uri = resultUri ?: return null
    return runCatching { Uri.parse(uri) }.getOrNull()?.let {
        runCatching {
            context.contentResolver.query(it, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
            }
        }.getOrNull()
    }
}

private fun shareBackup(context: Context, state: BackupUiState) {
    val path = state.resultPath
    if (path.isNullOrBlank()) {
        Toast.makeText(context, "没有可分享的备份文件", Toast.LENGTH_SHORT).show()
        return
    }
    val file = File(path)
    if (!file.isFile) {
        Toast.makeText(context, "备份文件不存在，请检查存储空间后重新导出", Toast.LENGTH_LONG).show()
        return
    }
    try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享备份文件"))
    } catch (t: Throwable) {
        Toast.makeText(context, "无法打开分享面板，可复制路径后手动取用", Toast.LENGTH_LONG).show()
    }
}

private fun openBackupLocation(context: Context, state: BackupUiState) {
    val uri = state.resultUri?.let { Uri.parse(it) } ?: return
    try {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/zip")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "打开备份所在位置"))
    } catch (t: Throwable) {
        // 部分文件管理器不支持直接打开 zip 的所在位置，退化为分享应用内完整副本
        shareBackup(context, state)
    }
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}

private fun formatSize(bytes: Long): String {
    val b = bytes.coerceAtLeast(0L).toDouble()
    return when {
        b >= 1024.0 * 1024.0 * 1024.0 -> String.format(Locale.US, "%.2f GB", b / (1024.0 * 1024.0 * 1024.0))
        b >= 1024.0 * 1024.0 -> String.format(Locale.US, "%.1f MB", b / (1024.0 * 1024.0))
        b >= 1024.0 -> String.format(Locale.US, "%.1f KB", b / 1024.0)
        else -> "$bytes B"
    }
}
