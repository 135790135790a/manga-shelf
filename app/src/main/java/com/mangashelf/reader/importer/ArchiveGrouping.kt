package com.mangashelf.reader.importer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.zip.ZipInputStream

/** 压缩包内的一个图片条目（保留原始 zip 名称，用于解压时精确匹配）。 */
data class ArchiveImageEntry(val name: String)

/** 自动分组得到的一本漫画：name 为展示/入库书名，entries 尚未排序也可，导入时会自然排序。 */
data class ArchiveGroup(
    val key: String,
    val name: String,
    val entries: List<ArchiveImageEntry>
)

data class ArchiveScanResult(
    val groups: List<ArchiveGroup>,
    /** group.key -> 首图缩略图缓存文件路径（扫描失败时可能缺项） */
    val thumbnails: Map<String, String>
)

/**
 * v1.7：CBZ / ZIP 自动拆分。
 * 规则优先级：
 *  1. 包内文件夹：直接含图的文件夹（含其嵌套子文件夹里的图）是一本；如果顶层文件夹本身
 *     不含图只是包装目录（如包名/漫画A/01.jpg），则向下找到真正含图的子文件夹。
 *  2. 全部图片散落根目录时按文件名前缀/命名规则（漫画A_001.jpg、漫画A 第01话.jpg、
 *     [作者] 标题 01.jpg 等）提取公共前缀分组。
 *  3. 识别不可靠（存在纯页码文件、前缀组不足两个或某组只有一张）→ 回退单本，保持旧行为。
 */
object ArchiveGrouping {

    private val CHAPTER_SUFFIX = Regex("""^(.+?)[\s_\-]*第\s*\d+\s*[话話集回卷部册冊季]?\s*$""")
    private val NUMBER_SUFFIX = Regex(
        """^(.+?)[\s_\-]*(?:(?:vol|volume|v|ch|chapter|ep|episode|page|p|img|image)\.?\s*)?[\s_\-]*\d+\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val GENERIC_PREFIXES = setOf(
        "page", "p", "img", "image", "scan", "cover", "index", "chapter", "ch", "vol", "volume",
        "episode", "ep", "封面", "扉页", "目录", "插页", "彩页"
    )

    /**
     * 扫描压缩包并（可同时）为首图生成缩略图到 thumbDir。
     * 全程只在 IO 线程顺序读 zip，条目逐个流式写临时文件，内存占用与包体积无关。
     */
    suspend fun scanForPreview(
        context: Context,
        uri: Uri,
        fallbackTitle: String,
        thumbDir: File
    ): ArchiveScanResult = withContext(Dispatchers.IO) {
        val names = listImages(context, uri)
        val groups = groupEntries(names, fallbackTitle)
        val thumbs = LinkedHashMap<String, String>()

        if (groups.size > 1 && groups.isNotEmpty()) {
            runCatching {
                thumbDir.deleteRecursively()
                thumbDir.mkdirs()
                val tmpDir = File(thumbDir, "tmp").apply { mkdirs() }
                val wanted = HashMap<String, Pair<String, File>>()
                groups.forEachIndexed { index, group ->
                    val first = group.entries.minWithOrNull(Comparator { a, b ->
                        FolderImporter.compareNatural(a.name, b.name)
                    }) ?: return@forEachIndexed
                    wanted[first.name] = group.key to File(thumbDir, "thumb_$index.jpg")
                }
                context.contentResolver.openInputStream(uri)?.use { raw ->
                    ZipInputStream(BufferedInputStream(raw)).use { zip ->
                        while (true) {
                            val entry = zip.nextEntry ?: break
                            val target = wanted.remove(entry.name)
                            if (target == null || entry.isDirectory) {
                                zip.closeEntry()
                                continue
                            }
                            val (key, dest) = target
                            val tmp = File(tmpDir, "entry_${System.nanoTime()}.tmp")
                            try {
                                copyEntry(zip, tmp)
                                if (makeThumbnail(tmp, dest)) thumbs[key] = dest.absolutePath
                            } catch (_: Throwable) {
                                // 单张首图坏了只影响缩略图占位，不影响分组和导入
                            } finally {
                                tmp.delete()
                            }
                            if (wanted.isEmpty()) break
                        }
                    }
                }
                tmpDir.deleteRecursively()
            }
        }
        ArchiveScanResult(groups, thumbs)
    }

    /** 拆分/合并后按需重新提取某一页作为缩略图（只扫描一次 zip，失败返回 false）。 */
    suspend fun extractThumbnail(
        context: Context,
        uri: Uri,
        entryName: String,
        dest: File
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            dest.parentFile?.mkdirs()
            val tmp = File(dest.parentFile, ".thumb_${System.nanoTime()}.tmp")
            try {
                context.contentResolver.openInputStream(uri)?.use { raw ->
                    ZipInputStream(BufferedInputStream(raw)).use { zip ->
                        while (true) {
                            val entry = zip.nextEntry ?: break
                            if (!entry.isDirectory && entry.name == entryName) {
                                copyEntry(zip, tmp)
                                return@use makeThumbnail(tmp, dest)
                            }
                            zip.closeEntry()
                        }
                    }
                }
                false
            } finally {
                tmp.delete()
            }
        }.getOrDefault(false)
    }

    /** 只读条目名（不解压数据），过滤目录、非图片、隐藏/系统垃圾文件。 */
    internal fun listImages(context: Context, uri: Uri): List<String> {
        val names = LinkedHashSet<String>()
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { raw ->
                ZipInputStream(BufferedInputStream(raw)).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        if (!entry.isDirectory && ArchiveImporter.isImage(entry.name) &&
                            !ArchiveImporter.isNoise(entry.name)
                        ) {
                            names.add(entry.name)
                        }
                        zip.closeEntry()
                    }
                }
            }
        }
        return names.toList()
    }

    internal fun groupEntries(rawNames: List<String>, fallbackTitle: String): List<ArchiveGroup> {
        val ordered = rawNames.distinct().sortedWith(Comparator { a, b ->
            FolderImporter.compareNatural(normalize(a), normalize(b))
        })
        if (ordered.isEmpty()) return emptyList()

        val rootImages = ordered.filter { !normalize(it).contains('/') }
        val nested = ordered.filter { normalize(it).contains('/') }
        val result = ArrayList<Pair<String, List<String>>>()

        if (nested.isNotEmpty()) {
            val rootNode = DirNode("")
            for (raw in nested) {
                val path = normalize(raw)
                val segments = path.split('/')
                if (segments.size < 2) continue
                var node = rootNode
                for (i in 0 until segments.size - 1) {
                    val seg = segments[i]
                    if (seg.isEmpty()) continue
                    node = node.children.getOrPut(seg) { DirNode(seg) }
                }
                node.directImages.add(raw)
            }
            for (child in rootNode.children.values.sortedWith(Comparator { a, b ->
                FolderImporter.compareNatural(a.name, b.name)
            })) {
                collectBooks(child, result)
            }
        }

        if (rootImages.isNotEmpty()) result.addAll(groupRoot(rootImages, fallbackTitle))

        return result.mapIndexed { index, (name, images) ->
            val sorted = images.sortedWith(Comparator { a, b ->
                FolderImporter.compareNatural(normalize(a), normalize(b))
            })
            ArchiveGroup(
                key = "book-$index",
                name = name.trim().ifBlank { fallbackTitle }.ifBlank { "未命名漫画" },
                entries = sorted.map { ArchiveImageEntry(it) }
            )
        }
    }

    /** 一棵目录树：directImages 非空说明这个目录本身就是一本（含其下所有子目录图片）。 */
    private class DirNode(val name: String) {
        val children = LinkedHashMap<String, DirNode>()
        val directImages = ArrayList<String>()
    }

    private fun collectBooks(node: DirNode, out: MutableList<Pair<String, List<String>>>) {
        if (node.directImages.isNotEmpty()) {
            val all = ArrayList<String>()
            collectAll(node, all)
            out.add(node.name to all)
        } else {
            for (child in node.children.values.sortedWith(Comparator { a, b ->
                FolderImporter.compareNatural(a.name, b.name)
            })) {
                collectBooks(child, out)
            }
        }
    }

    private fun collectAll(node: DirNode, out: MutableList<String>) {
        out.addAll(node.directImages)
        for (child in node.children.values) collectAll(child, out)
    }

    /**
     * 根目录散图的命名分组。抽不出可靠前缀或每组不足两张时一律回退单本，
     * 防止把「001.jpg、002.jpg、cover.jpg」或「comic_001..010」这类单本误拆。
     */
    private fun groupRoot(images: List<String>, fallbackTitle: String): List<Pair<String, List<String>>> {
        val single = listOf(fallbackTitle to images)
        if (images.size < 4) return single
        val byKey = LinkedHashMap<String, Pair<String, MutableList<String>>>()
        for (raw in images) {
            val base = extractBase(raw) ?: return single
            val key = base.lowercase(Locale.ROOT)
            val slot = byKey.getOrPut(key) { base to ArrayList() }
            slot.second.add(raw)
        }
        if (byKey.size < 2) return single
        // 每组至少 2 张才算可靠的多本；有一张孤立文件就整体回退单本，避免丢页或误拆。
        if (byKey.values.any { it.second.size < 2 }) return single
        return byKey.values.map { (base, list) -> base to list.toList() }
    }

    /** 提取漫画名前缀；纯页码/封面/无法识别返回 null。 */
    internal fun extractBase(rawName: String): String? {
        val leaf = normalize(rawName).substringAfterLast('/')
        val stem = leaf.substringBeforeLast('.', leaf).trim()
        if (stem.isEmpty()) return null
        val chapter = CHAPTER_SUFFIX.matchEntire(stem)
        val numeric = NUMBER_SUFFIX.matchEntire(stem)
        val prefix = (chapter?.groupValues?.get(1) ?: numeric?.groupValues?.get(1)) ?: return null
        val base = prefix.trim().trimEnd('_', '-', ' ', '.', '　', '（', '(', '【', '[', '《')
        if (base.isEmpty()) return null
        if (base.any { it.isDigit() } && base.none { it.isLetter() }) return null
        if (base.lowercase(Locale.ROOT) in GENERIC_PREFIXES) return null
        return base
    }

    private fun normalize(name: String): String = name.replace('\\', '/').trimStart('/')

    /** 当前 zip 条目流式写盘，超单页上限立即中止。 */
    private fun copyEntry(zip: ZipInputStream, dest: File) {
        var total = 0L
        val buffer = ByteArray(64 * 1024)
        FileOutputStream(dest).use { out ->
            while (true) {
                val read = zip.read(buffer)
                if (read < 0) break
                total += read
                if (total > ArchiveImporter.MAX_ENTRY_BYTES) throw IOException("单页图片超过 40MB")
                out.write(buffer, 0, read)
            }
        }
    }

    /** 小缩略图（最长边约 240px）存 JPEG，避免预览时把整本原图解到内存。 */
    private fun makeThumbnail(source: File, dest: File): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 240) sample *= 2
        val decoded = BitmapFactory.decodeFile(
            source.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return false
        val longest = maxOf(decoded.width, decoded.height)
        val scaled = if (longest > 240) {
            val ratio = 240f / longest
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * ratio).toInt().coerceAtLeast(1),
                (decoded.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else {
            decoded
        }
        return try {
            dest.parentFile?.mkdirs()
            FileOutputStream(dest).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
            }
        } finally {
            if (scaled !== decoded) scaled.recycle()
            decoded.recycle()
        }
    }
}
