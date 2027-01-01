package com.mangashelf.reader.importer

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.mangashelf.reader.data.PageSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * 多选文件导入：按显示文件名排序后逐个规范化落盘。
 *
 * 按文件名排序是漫画图片序列的通行约定（001.jpg、002.jpg …），
 * 比按 SAF 返回的随机顺序更接近用户预期。
 */
object ImageImporter {

    suspend fun import(
        context: Context,
        uris: List<Uri>,
        destDir: File,
        onProgress: (done: Int, total: Int) -> Unit
    ): List<PageSource> = withContext(Dispatchers.IO) {
        destDir.mkdirs()

        val ordered = uris.sortedBy { uri ->
            FileNames.displayName(context, uri)?.lowercase(Locale.ROOT).orEmpty()
        }

        // 与整文件夹导入共用 2 路有界并发，页序和失败跳过规则与旧串行实现一致。
        return@withContext PageRenderQueue.render(ordered.size, destDir, onProgress) { index, target ->
            val uri = ordered[index]
            val bitmap = ImageCodec.load(context, uri) ?: return@render null
            try {
                ImageCodec.write(bitmap, target)
                val doc = runCatching { DocumentFile.fromSingleUri(context, uri) }.getOrNull()
                RenderedPage(
                    originName = FileNames.displayName(context, uri).orEmpty(),
                    sizeBytes = runCatching { doc?.length() }.getOrNull() ?: 0L,
                    modifiedAt = runCatching { doc?.lastModified() }.getOrNull() ?: 0L
                )
            } finally {
                bitmap.recycle()
            }
        }
    }
}
