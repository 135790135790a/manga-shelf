package com.mangashelf.reader.importer

import android.content.Context
import android.net.Uri
import com.mangashelf.reader.data.PageSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * CBZ / ZIP 漫画包导入：压缩包里每张图片 = 一页。
 *
 * 为什么第一遍只扫名字：`ZipInputStream` 是**顺序流**，不能跳回去重读某个条目。
 * 第一遍不解压，排好顺序；第二遍逐个条目流式解压到临时小文件再解码，避免把
 * 整包（或同时多张原图）读进内存。v1.7 起 `importEntries` 也供按分组导入使用。
 */
object ArchiveImporter {

    internal val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "bmp", "gif", "jfif")

    /** 单张原图上限：CBZ 里偶尔混进扫描原图，超过这个尺寸直接跳过，避免 OOM */
    internal const val MAX_ENTRY_BYTES = 40L * 1024 * 1024

    suspend fun import(
        context: Context,
        uri: Uri,
        destDir: File,
        onProgress: (done: Int, total: Int) -> Unit
    ): List<PageSource> = withContext(Dispatchers.IO) {
        destDir.mkdirs()

        val names = listImageEntries(context, uri)
        if (names.isEmpty()) return@withContext emptyList()

        // 压缩包里的条目顺序常常是打包时的文件系统顺序，不一定等于页序；按名字自然排
        val ordered = names.sortedWith(Comparator { a, b -> FolderImporter.compareNatural(a, b) })
        importEntries(context, uri, destDir, ordered.map { ArchiveImageEntry(it) }, onProgress)
    }

    /**
     * 按给定的条目清单导入成一本书。条目先按名称自然排序确定页序，
     * 单次只用 `ZipInputStream` 顺序扫描，命中条目逐个流式解压到临时文件。
     */
    suspend fun importEntries(
        context: Context,
        uri: Uri,
        destDir: File,
        entries: List<ArchiveImageEntry>,
        onProgress: (done: Int, total: Int) -> Unit
    ): List<PageSource> = withContext(Dispatchers.IO) {
        if (entries.isEmpty()) return@withContext emptyList()
        destDir.mkdirs()

        val ordered = entries.sortedWith(Comparator { a, b -> FolderImporter.compareNatural(a.name, b.name) })
        val targetIndex = ordered.withIndex().associate { (index, entry) -> entry.name to index }
        val sources = arrayOfNulls<PageSource>(ordered.size)
        var processed = 0

        try {
            context.contentResolver.openInputStream(uri)?.use { raw ->
                ZipInputStream(BufferedInputStream(raw)).use { zip ->
                    while (true) {
                        // 每个条目都响应取消：取消大包时不必等整本解压完
                        currentCoroutineContext().ensureActive()
                        val entry = zip.nextEntry ?: break
                        if (entry.isDirectory) {
                            zip.closeEntry()
                            continue
                        }
                        val index = targetIndex[entry.name]
                        if (index == null || sources[index] != null) {
                            zip.closeEntry()
                            continue
                        }
                        val relPath = PageFileNaming.of(index)
                        val page = try {
                            readEntryToPage(entry, zip, destDir, relPath)
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Exception) {
                            null
                        }
                        if (page != null) sources[index] = page

                        processed++
                        onProgress(processed, ordered.size)
                    }
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // 整个压缩包读异常：已解出的页继续按坏页留空处理，不让导入崩溃
        }

        // 坏图留空，不让一张图毁掉整本书
        sources.filterNotNull()
    }

    /**
     * 把当前 zip 条目流式写入 destDir 下的隐藏临时文件（最多 40MB），解码后立即删除临时文件。
     * 内存里最多只有一张已解码的位图，不会随压缩包体积增长。
     */
    private suspend fun readEntryToPage(
        entry: java.util.zip.ZipEntry,
        zip: ZipInputStream,
        destDir: File,
        relPath: String
    ): PageSource? {
        val tmp = File(destDir, ".cbz_entry_${System.nanoTime()}.tmp")
        try {
            var size = 0L
            val buffer = ByteArray(64 * 1024)
            FileOutputStream(tmp).use { out ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = zip.read(buffer)
                    if (read <= 0) break
                    size += read
                    if (size > MAX_ENTRY_BYTES) throw IOException("单页图片超过 40MB，已跳过")
                    out.write(buffer, 0, read)
                }
            }
            if (size <= 0L) return null
            val bitmap = ImageCodec.load(tmp) ?: return null
            try {
                ImageCodec.write(bitmap, File(destDir, relPath))
            } finally {
                bitmap.recycle()
            }
            return PageSource(
                relPath = relPath,
                originName = entry.name.substringAfterLast('/').substringAfterLast('\\'),
                sizeBytes = size,
                modifiedAt = entry.time.coerceAtLeast(0L)
            )
        } finally {
            tmp.delete()
        }
    }

    /** 第一遍：只取图片条目名，不解压数据 */
    private fun listImageEntries(context: Context, uri: Uri): List<String> {
        val names = LinkedHashSet<String>()
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { raw ->
                ZipInputStream(BufferedInputStream(raw)).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        if (!entry.isDirectory && isImage(entry.name) && !isNoise(entry.name)) {
                            names.add(entry.name)
                        }
                        zip.closeEntry()
                    }
                }
            }
        }
        return names.toList()
    }

    internal fun isImage(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in IMAGE_EXTENSIONS
    }

    /** 跳过 macOS 打包垃圾、隐藏文件（含隐藏目录）和常见的说明文件 */
    internal fun isNoise(name: String): Boolean {
        val normalized = name.replace('\\', '/')
        val segments = normalized.split('/').filter { it.isNotEmpty() }
        if (segments.any { it.equals("__MACOSX", ignoreCase = true) || it.startsWith(".") }) return true
        val leaf = segments.lastOrNull()?.lowercase(Locale.ROOT) ?: return true
        return leaf == "thumbs.db"
    }
}
