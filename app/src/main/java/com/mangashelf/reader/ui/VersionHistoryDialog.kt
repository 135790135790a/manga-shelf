package com.mangashelf.reader.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangashelf.reader.data.VersionHistory
import com.mangashelf.reader.data.VersionRecord
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 设置 → 关于 → 版本更新记录。
 *
 * 只读展示本机的 [VersionHistory.load] 结果（按 versionCode 从新到旧）。
 * 数据损坏时 load 返回空列表，这里显示空态，不会让设置页崩溃。
 */
@Composable
fun VersionHistoryDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val records = remember { VersionHistory.load(context) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("版本更新记录") },
        text = {
            if (records.isEmpty()) {
                Text(
                    "还没有版本更新记录。\n每次更新或重新启动应用后，这里会显示该版本首次运行的记录。",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column {
                    Text(
                        "仅保存在本机，记录各版本首次运行的时间和内置更新说明。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(records, key = { it.versionCode }) { record ->
                            VersionHistoryRow(record)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

@Composable
private fun VersionHistoryRow(record: VersionRecord) {
    val time = remember(record.updatedAt) {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(record.updatedAt))
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row {
                Text(
                    "v${record.versionName}",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.padding(start = 6.dp))
                Text(
                    "versionCode ${record.versionCode}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                "首次运行：$time",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            Text(record.notes, fontSize = 13.sp)
        }
    }
}
