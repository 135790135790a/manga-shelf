package com.mangashelf.reader.data

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import android.util.Log
import androidx.room.withTransaction
import com.mangashelf.reader.MangaShelfApp
import com.mangashelf.reader.importer.FolderImporter
import com.mangashelf.reader.service.BackupForegroundService
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** 导出 / 恢复的界面状态（进程级单例，页面切换不会丢）。 */
data class BackupUiState(
    val kind: String, // EXPORT / RESTORE
    val phase: String, // PREPARING / PACKING / WRITING / VERIFYING / EXTRACTING / COMMITTING / DONE / CANCELLED / FAILED
    val done: Int = 0,
    val total: Int = 0,
    val currentFile: String = "",
    val writtenBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val startedAt: Long = 0L,
    val elapsedMs: Long = 0L,
    val running: Boolean = false,
    val message: String? = null,
    val resultPath: String? = null,
    val resultUri: String? = null,
    val resultBytes: Long = 0L,
    val resultEntries: Int = 0,
    val failedEntries: Int = 0,
    val requestUri: String? = null,
    val retryable: Boolean = false
)

private class BackupFailure(message: String) : Exception(message)
private class BackupCancelled : Exception()

/**
 * 完整备份 / 恢复任务管理器（v1.7）。
 *
 * 为什么是进程级单例：任务必须在离开页面、切后台、锁屏时继续，不能挂在某个
 * ViewModel 的 viewModelScope 上。前台服务只负责保活与通知栏进度；真正的 IO
 * 在独立的 SupervisorJob 协程里跑，状态通过 StateFlow 同步给任何回到前台的页面。
 *
 * Android 导出/恢复流程：
 * 1. 导出先写到 files/backups/.tmp-*.zip，全部条目写完并校验 central directory 与
 *    manifest 后才原子改名为正式文件（同目录 rename，失败可回退），再复制到用户选的
 *    SAF Uri；目标复制中断不会破坏已生成的完整副本。
 * 2. 恢复先把源文件流式复制到 cache，再用 ZipFile（支持 Zip64 / UTF-8）逐条目流式
 *    解压到 cache 临时目录，逐条校验大小/CRC32/整体 SHA-256，最后在一个 Room 事务里
 *    提交数据库；任何失败只清理新目录/临时目录，不留下半恢复的书架数据。
 * 3. 进程被杀后：下次启动 boot() 把 persisted 的 running 状态改成中断失败提示，并
 *    清理 .tmp 与 restore staging；不会有半截外泄。安全回滚后的状态会显示在界面上。
 */
object BackupTaskManager {
    private const val TAG = "BackupTaskManager"
    private const val PREFS = "backup_task"
    private const val KEY = "state"
    private const val MANIFEST_V2 = "backup-manifest.json"
    private const val MANIFEST_V1 = "backup.json"
    private const val PAGES_ROOT = "pages/"
    private const val GALLERY_ROOT = "gallery/"
    private const val UGOIRA_DIR = "ugoira"
    private const val BUFFER = 64 * 1024
    private const val RESERVE_BYTES = 32L * 1024 * 1024
    private const val MAX_MANIFEST_BYTES = 64L * 1024 * 1024

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<BackupUiState?>(null)
    val state: StateFlow<BackupUiState?> = _state.asStateFlow()

    private val running = AtomicBoolean(false)
    @Volatile private var cancelRequested = false
    @Volatile private var initialized = false
    @Volatile private var appContext: Context? = null
    @Volatile private var targetUri: Uri? = null
    @Volatile private var sourceUri: Uri? = null
    @Volatile private var tempFile: File? = null
    @Volatile private var stagingDir: File? = null
    @Volatile private var lastUiAt = 0L
    @Volatile private var lastPersistAt = 0L
    @Volatile private var lastNotifyAt = 0L

    fun phaseLabel(phase: String): String = when (phase) {
        "PREPARING" -> "准备中"
        "PACKING" -> "打包中"
        "WRITING" -> "写入中"
        "VERIFYING" -> "校验中"
        "EXTRACTING" -> "解压中"
        "COMMITTING" -> "正在提交"
        "DONE" -> "已完成"
        "CANCELLED" -> "已取消"
        "FAILED" -> "失败"
        else -> phase
    }

    /** 启动时清理残留 + 把上次被杀时未完成的任务改成明确的中断提示。 */
    @Synchronized
    fun boot(context: Context) {
        if (initialized) return
        initialized = true
        val app = context.applicationContext
        appContext = app
        val saved = runCatching { loadState(app) }.getOrNull()
        if (saved != null) {
            if (saved.running) {
                val msg = if (saved.kind == "RESTORE") {
                    "上次恢复被中断，已安全回滚（书架数据未改动），请重新选择备份恢复"
                } else if (saved.phase == "WRITING" || saved.phase == "VERIFYING") {
                    "上次导出被中断，目标位置可能留下不完整文件，请删除后重新导出；应用内完整副本可重新分享"
                } else {
                    "上次导出被中断，未产生不完整备份，请重新导出"
                }
                val interrupted = saved.copy(
                    running = false,
                    phase = "FAILED",
                    message = msg,
                    elapsedMs = (System.currentTimeMillis() - saved.startedAt).coerceAtLeast(0L),
                    retryable = saved.kind == "RESTORE",
                    requestUri = if (saved.kind == "RESTORE") saved.requestUri else null
                )
                _state.value = interrupted
                runCatching { saveState(app, interrupted) }
            } else {
                _state.value = saved
            }
        }
        scope.launch {
            runCatching { cleanupStaleFiles(app) }
        }
    }

    /** 界面关闭结果卡片；任务进行中不允许关闭。 */
    fun dismiss() {
        if (running.get()) return
        _state.value = null
        appContext?.let { runCatching { saveState(it, null) } }
    }

    fun cancel() {
        if (running.get()) cancelRequested = true
    }

    /** 导出/恢复是否正在本进程运行（启动清理据此避让，避免误删恢复中的目录）。 */
    fun isActive(): Boolean = running.get()

    /** 失败后的重试：沿用上次的 Uri（恢复始终可用；导出仅在未写目标前失败可用）。 */
    fun retry(context: Context) {
        boot(context)
        val s = _state.value ?: return
        if (s.phase != "FAILED" || s.retryable.not()) return
        val uri = s.requestUri?.takeIf { it.isNotBlank() } ?: return
        if (s.kind == "RESTORE") startRestore(context, Uri.parse(uri)) else startExport(context, Uri.parse(uri))
    }

    /** 导出入口。立即返回，任务在进程级协程里后台跑；重复调用会被忽略。 */
    fun startExport(context: Context, target: Uri): Boolean {
        boot(context)
        if (!running.compareAndSet(false, true)) return false
        cancelRequested = false
        targetUri = target
        sourceUri = null
        tempFile = null
        stagingDir = null
        val now = System.currentTimeMillis()
        val init = BackupUiState(
            kind = "EXPORT",
            phase = "PREPARING",
            startedAt = now,
            running = true,
            requestUri = target.toString()
        )
        _state.value = init
        // 每次重新开始清空上次状态
        runCatching { saveState(appContext ?: context.applicationContext, init) }
        lastPersistAt = now
        lastNotifyAt = now
        lastUiAt = 0L
        BackupForegroundService.start(context, "正在导出完整备份", 0)
        scope.launch {
            var failedRetryable = true
            try {
                doExport(context.applicationContext, target, now)
            } catch (c: BackupCancelled) {
                finishTask("EXPORT", "CANCELLED", "已取消，临时文件已清理", now, false)
            } catch (t: Throwable) {
                Log.w(TAG, "导出失败", t)
                val phaseNow = _state.value?.phase
                failedRetryable = !(phaseNow == "WRITING" || phaseNow == "VERIFYING")
                val msg = friendlyMessage(t)
                finishTask(
                    "EXPORT", "FAILED",
                    if (failedRetryable) msg else "$msg；请重新选择保存位置后再导出",
                    now, failedRetryable
                )
            } finally {
                cleanupCurrentTemp()
                running.set(false)
            }
        }
        return true
    }

    /** 恢复入口。立即返回，任务在进程级协程里后台跑；重复调用会被忽略。 */
    fun startRestore(context: Context, source: Uri): Boolean {
        boot(context)
        if (!running.compareAndSet(false, true)) return false
        cancelRequested = false
        sourceUri = source
        targetUri = null
        tempFile = null
        stagingDir = null
        val now = System.currentTimeMillis()
        val init = BackupUiState(
            kind = "RESTORE",
            phase = "PREPARING",
            startedAt = now,
            running = true,
            requestUri = source.toString()
        )
        _state.value = init
        runCatching { saveState(appContext ?: context.applicationContext, init) }
        lastPersistAt = now
        lastNotifyAt = now
        lastUiAt = 0L
        BackupForegroundService.start(context, "正在恢复完整备份", 0)
        scope.launch {
            try {
                doRestore(context.applicationContext, source, now)
            } catch (c: BackupCancelled) {
                finishTask("RESTORE", "CANCELLED", "已取消，已回滚恢复并在清理临时文件", now, false)
            } catch (t: Throwable) {
                Log.w(TAG, "恢复失败", t)
                finishTask("RESTORE", "FAILED", friendlyMessage(t), now, true)
            } finally {
                cleanupCurrentTemp()
                running.set(false)
            }
        }
        return true
    }

    private fun finishTask(kind: String, phase: String, message: String, startedAt: Long, retryable: Boolean) {
        val cur = _state.value
        val final = (cur ?: BackupUiState(kind = kind, phase = phase, startedAt = startedAt)).copy(
            phase = phase,
            running = false,
            message = message,
            elapsedMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L),
            retryable = retryable,
            currentFile = "",
            requestUri = if (kind == "RESTORE") sourceUri?.toString() else if (retryable) targetUri?.toString() else null
        )
        _state.value = final
        val ctx = appContext
        if (ctx != null) {
            runCatching { saveState(ctx, final) }
            BackupForegroundService.stop(ctx)
            val title = if (kind == "EXPORT") "导出完整备份" else "恢复完整备份"
            BackupForegroundService.notifyResult(ctx, title, message)
        }
        if (kind == "EXPORT" && !retryable) targetUri = null
    }

    private fun finishSuccess(kind: String, message: String, startedAt: Long, extra: (BackupUiState) -> BackupUiState) {
        val cur = _state.value ?: BackupUiState(kind = kind, phase = "DONE", startedAt = startedAt)
        val final = extra(cur).copy(
            phase = "DONE",
            running = false,
            message = message,
            elapsedMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L),
            retryable = false,
            currentFile = ""
        )
        _state.value = final
        val ctx = appContext
        if (ctx != null) {
            runCatching { saveState(ctx, final) }
            BackupForegroundService.stop(ctx)
            BackupForegroundService.notifyResult(ctx, if (kind == "EXPORT") "导出完成" else "恢复完成", message)
        }
    }

    private fun progress(force: Boolean = false, transform: (BackupUiState) -> BackupUiState) {
        val now = System.currentTimeMillis()
        if (!force && now - lastUiAt < 100) return
        val cur = _state.value ?: return
        val next = transform(cur)
        _state.value = next
        lastUiAt = now
        val ctx = appContext ?: return
        if (force || now - lastPersistAt >= 1000) {
            runCatching { saveState(ctx, next) }
            lastPersistAt = now
        }
        if (force || now - lastNotifyAt >= 500) {
            val title = if (next.kind == "EXPORT") "正在导出备份" else "正在恢复备份"
            BackupForegroundService.update("$title · ${phaseLabel(next.phase)}", percent(next))
            lastNotifyAt = now
        }
    }

    fun percent(s: BackupUiState): Int {
        // 分阶段映射到同一条 0~100 进度轴：打包完成 → 校验 → 写入目标，不会从 100% 回退到 0%
        val ratio = when {
            s.totalBytes > 0L -> (s.writtenBytes.coerceIn(0L, s.totalBytes).toDouble() / s.totalBytes)
            s.total > 0 -> (s.done.coerceIn(0, s.total).toDouble() / s.total)
            else -> 0.0
        }.coerceIn(0.0, 1.0)
        return when {
            s.phase == "DONE" -> 100
            s.phase == "PREPARING" ->
                if (s.kind == "RESTORE") (ratio * 5.0).toInt() else 0
            s.phase == "PACKING" -> (3.0 + ratio * 67.0).toInt()
            s.phase == "VERIFYING" -> 72
            s.phase == "WRITING" -> (75.0 + ratio * 25.0).toInt().coerceAtMost(99)
            s.phase == "EXTRACTING" -> (5.0 + ratio * 85.0).toInt().coerceAtMost(92)
            s.phase == "COMMITTING" -> 95
            s.phase == "CANCELLED" || s.phase == "FAILED" -> (ratio * 100.0).toInt()
            else -> 0
        }
    }

    private fun checkCancel() {
        if (cancelRequested) throw BackupCancelled()
    }

    private fun cleanupCurrentTemp() {
        tempFile?.let { f -> runCatching { if (f.exists()) f.delete() } }
        tempFile = null
        stagingDir?.let { d -> runCatching { if (d.exists()) d.deleteRecursively() } }
        stagingDir = null
    }

    private fun cleanupStaleFiles(context: Context) {
        val backups = File(context.filesDir, "backups")
        backups.listFiles()?.forEach { f ->
            if (f.isFile && f.name.startsWith(".tmp-")) runCatching { f.delete() }
        }
        context.cacheDir.listFiles()?.forEach { f ->
            if (f.name.startsWith("backup-restore-") || f.name.startsWith("restore-")) {
                runCatching { if (f.isDirectory) f.deleteRecursively() else f.delete() }
            }
        }
    }

    // ------------------------------------------------------------------
    // 导出
    // ------------------------------------------------------------------

    private data class ExportItem(val name: String, val file: File)

    private suspend fun doExport(context: Context, target: Uri, startedAt: Long) {
        val app = context.applicationContext as? MangaShelfApp
            ?: throw BackupFailure("应用上下文异常，无法导出")
        val repo = app.repository
        val storage = repo.storage
        val galleryStorage = app.galleryStorage
        val db = AppDatabase.get(context)
        val books = db.bookDao().allBooks()
        val imageDao = db.imageDao()

        val meta = JSONObject()
        meta.put("format", 2)
        meta.put("manifestVersion", 2)
        meta.put("createdAt", System.currentTimeMillis())
        meta.put("app", "MangaShelf")
        val booksJson = JSONArray()
        var totalPages = 0
        val items = ArrayList<ExportItem>()
        val usedNames = HashSet<String>()
        var sourceBytes = 0L

        // 预先取全部数据，进度才有可信的总条目数/预计总大小
        for (book in books) {
            checkCancel()
            progress(force = false) {
                it.copy(phase = "PREPARING", currentFile = book.title)
            }
            val pages = runCatching { db.pageDao().getByBook(book.id).sortedBy { it.idx } }
                .getOrDefault(emptyList())
            booksJson.put(bookJson(book, pages))
            totalPages += pages.size
            val dir = storage.dirOf(book.folder)
            pages.forEach { page ->
                val file = File(dir, page.relPath)
                if (!file.isFile) return@forEach
                val name = "$PAGES_ROOT${book.folder}/${page.relPath}"
                if (!usedNames.add(name)) return@forEach
                items += ExportItem(name, file)
                sourceBytes += file.length()
            }
        }
        meta.put("books", booksJson)

        val folders = runCatching { imageDao.observeAllFolders().first() }.getOrDefault(emptyList())
        val galleryItems = runCatching { imageDao.allItems() }.getOrDefault(emptyList())
        val fArr = JSONArray()
        folders.forEach { f ->
            fArr.put(JSONObject().apply {
                put("id", f.id)
                put("name", f.name)
                put("parentId", f.parentId)
                put("createdAt", f.createdAt)
                put("sortMode", f.sortMode)
                put("sortAsc", f.sortAsc)
            })
        }
        meta.put("imageFolders", fArr)
        val iArr = JSONArray()
        galleryItems.forEach { item ->
            iArr.put(JSONObject().apply {
                put("id", item.id)
                put("folderId", item.folderId)
                put("name", item.name)
                put("relPath", item.relPath)
                put("sizeBytes", item.sizeBytes)
                put("modifiedAt", item.modifiedAt)
                put("width", item.width)
                put("height", item.height)
                put("sortIndex", item.sortIndex)
                put("createdAt", item.createdAt)
                put("mimeType", item.mimeType)
                put("kind", item.kind)
                put("frames", item.frames)
                put("durationMs", item.durationMs)
            })
        }
        meta.put("imageItems", iArr)
        galleryItems.forEach { item ->
            val file = galleryStorage.fileOf(item.relPath)
            if (file.isFile) {
                val name = "$GALLERY_ROOT${item.relPath}"
                if (usedNames.add(name)) {
                    items += ExportItem(name, file)
                    sourceBytes += file.length()
                }
            }
            if (item.kind == AnimationKind.UGOIRA.name) {
                val uuid = item.relPath.substringBeforeLast('.')
                val dir = galleryStorage.ugoiraDir(uuid)
                dir.listFiles()?.filter { it.isFile }?.sortedBy { it.name }?.forEach { f ->
                    val name = "$GALLERY_ROOT$UGOIRA_DIR/$uuid/${f.name}"
                    if (usedNames.add(name)) {
                        items += ExportItem(name, f)
                        sourceBytes += f.length()
                    }
                }
            }
        }

        // 导出前先检查剩余空间（临时文件 + 用户目标都在同一存储/SAF，不够就提前报错）
        val free = context.filesDir.usableSpace
        val need = sourceBytes + sourceBytes / 8 + RESERVE_BYTES
        if (free in 1 until need) {
            throw BackupFailure(
                "存储空间不足：导出预计需要 ${formatBytes(need)}，当前可用 ${formatBytes(free)}，请清理空间后重试"
            )
        }

        val backupDir = File(context.filesDir, "backups").apply { mkdirs() }
        if (!backupDir.isDirectory) throw BackupFailure("无法创建备份临时目录，请检查存储权限和空间")
        val tmp = File(backupDir, ".tmp-${UUID.randomUUID()}.zip")
        tempFile = tmp
        val total = items.size + 1 // + manifest
        progress(force = true) {
            it.copy(
                phase = "PACKING", done = 0, total = total, writtenBytes = 0L,
                totalBytes = sourceBytes, currentFile = "", message = null
            )
        }

        val records = JSONArray()
        val digest = MessageDigest.getInstance("SHA-256")
        var writtenBytes = 0L
        var done = 0
        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(tmp), 256 * 1024)).use { zip ->
                for (item in items) {
                    checkCancel()
                    progress(force = true) {
                        it.copy(phase = "PACKING", currentFile = item.file.name)
                    }
                    zip.putNextEntry(ZipEntry(item.name))
                    val crc = CRC32()
                    var size = 0L
                    BufferedInputStream(item.file.inputStream(), BUFFER).use { input ->
                        val buf = ByteArray(BUFFER)
                        while (true) {
                            checkCancel()
                            val n = input.read(buf)
                            if (n < 0) break
                            if (n == 0) continue
                            zip.write(buf, 0, n)
                            crc.update(buf, 0, n)
                            digest.update(buf, 0, n)
                            size += n
                            writtenBytes += n
                            progress {
                                it.copy(
                                    phase = "PACKING", currentFile = item.file.name,
                                    writtenBytes = writtenBytes, totalBytes = sourceBytes.coerceAtLeast(writtenBytes)
                                )
                            }
                        }
                    }
                    zip.closeEntry()
                    records.put(JSONObject().apply {
                        put("name", item.name)
                        put("size", size)
                        put("crc32", crc.value)
                    })
                    done++
                    progress(force = true) {
                        it.copy(
                            phase = "PACKING", done = done, total = total,
                            currentFile = item.file.name, writtenBytes = writtenBytes,
                            totalBytes = sourceBytes.coerceAtLeast(writtenBytes)
                        )
                    }
                }
                // manifest 放在最后：写每个条目时才知道它的真实大小与 CRC32
                val manifest = meta
                manifest.put("format", 2)
                manifest.put("entryCount", items.size)
                manifest.put("totalSize", writtenBytes)
                manifest.put("sha256", digest.digest().toHex())
                manifest.put("entries", records)
                val manifestBytes = manifest.toString().toByteArray(Charsets.UTF_8)
                checkCancel()
                zip.putNextEntry(ZipEntry(MANIFEST_V2))
                zip.write(manifestBytes)
                zip.closeEntry()
                zip.finish()
                zip.flush()
                done++
            }
        } catch (c: BackupCancelled) {
            runCatching { if (tmp.exists()) tmp.delete() }
            tempFile = null
            throw c
        } catch (t: Throwable) {
            runCatching { if (tmp.exists()) tmp.delete() }
            tempFile = null
            throw t
        }

        progress(force = true) {
            it.copy(
                phase = "VERIFYING", done = done, total = total,
                currentFile = "校验备份完整性", writtenBytes = writtenBytes, totalBytes = sourceBytes
            )
        }
        checkCancel()
        verifyWrittenArchive(tmp, items.size, writtenBytes)

        // 同目录原子改名；失败则回退非原子 rename（仍在同一目录，不跨分区）
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        var finalFile = File(backupDir, "漫画书架备份-$stamp.zip")
        var suffix = 1
        while (finalFile.exists()) {
            finalFile = File(backupDir, "漫画书架备份-$stamp-${suffix++}.zip")
        }
        val moved = try {
            Files.move(
                tmp.toPath(), finalFile.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING
            )
            true
        } catch (t: Throwable) {
            runCatching { tmp.renameTo(finalFile) }.getOrDefault(false)
        }
        if (!moved) {
            throw BackupFailure("备份文件落盘失败：无法完成原子保存，请检查存储权限和剩余空间")
        }
        // 原子改名后的应用内副本在写入目标/校验完成前仍属于临时文件：取消或失败时由 finally 统一清理
        tempFile = finalFile
        val fileLen = finalFile.length()

        progress(force = true) {
            it.copy(
                phase = "WRITING", done = done, total = total, writtenBytes = 0L,
                totalBytes = fileLen, currentFile = finalFile.name,
                resultPath = finalFile.absolutePath, resultBytes = fileLen
            )
        }

        var targetStarted = false
        try {
            checkCancel()
            val out = context.contentResolver.openOutputStream(target, "w")
                ?: throw BackupFailure("无法写入所选保存位置（权限不足或目标不可写）")
            targetStarted = true
            var copied = 0L
            BufferedInputStream(finalFile.inputStream(), BUFFER).use { input ->
                BufferedOutputStream(out, BUFFER).use { output ->
                    val buf = ByteArray(BUFFER)
                    while (true) {
                        checkCancel()
                        val n = input.read(buf)
                        if (n < 0) break
                        if (n == 0) continue
                        output.write(buf, 0, n)
                        copied += n
                        progress {
                            it.copy(
                                phase = "WRITING", writtenBytes = copied, totalBytes = fileLen,
                                currentFile = finalFile.name
                            )
                        }
                    }
                    output.flush()
                }
            }
            // 重新打开目标流按字节数复核，保证界面大小与真实文件一致
            checkCancel()
            var readBack = 0L
            val check = context.contentResolver.openInputStream(target)
                ?: throw BackupFailure("目标文件已写入但无法读取校验，请更换保存位置后重试")
            BufferedInputStream(check, BUFFER).use { input ->
                val buf = ByteArray(BUFFER)
                while (true) {
                    checkCancel()
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n > 0) readBack += n
                }
            }
            if (readBack != fileLen) {
                throw BackupFailure("目标文件写入不完整（应为 ${formatBytes(fileLen)}，实际 ${formatBytes(readBack)}），请重试")
            }
            // 放在 try 内：若此时取消，catch 会同时删除已写出的目标文件
            checkCancel()
        } catch (t: Throwable) {
            if (targetStarted) {
                runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, target) }
            }
            throw t
        }
        // 成功后才保留应用内副本供「分享备份」使用
        tempFile = null
        finishSuccess("EXPORT", "备份完成：${books.size} 本 / ${items.size} 个文件，${formatBytes(fileLen)}", startedAt) {
            it.copy(
                done = done, total = total, writtenBytes = fileLen, totalBytes = fileLen,
                currentFile = finalFile.name, resultPath = finalFile.absolutePath,
                resultUri = target.toString(), resultBytes = fileLen,
                resultEntries = done, message = null
            )
        }
    }

    /** 校验刚写完的临时 zip：能读出 central directory、manifest 可读、条目数与大小一致。 */
    private fun verifyWrittenArchive(file: File, expectedDataEntries: Int, expectedDataBytes: Long) {
        try {
            ZipFile(file).use { z ->
                val manifestEntry = z.getEntry(MANIFEST_V2)
                    ?: throw BackupFailure("备份校验失败：缺少清单文件")
                val manifest = JSONObject(
                    readLimited(z.getInputStream(manifestEntry), MAX_MANIFEST_BYTES).toString()
                )
                if (manifest.optInt("manifestVersion", 0) != 2) {
                    throw BackupFailure("备份校验失败：清单版本不正确")
                }
                if (manifest.optInt("entryCount", -1) != expectedDataEntries ||
                    manifest.optLong("totalSize", -1) != expectedDataBytes
                ) {
                    throw BackupFailure("备份校验失败：条目数或总大小不一致")
                }
                val entries = manifest.optJSONArray("entries") ?: throw BackupFailure("备份校验失败：清单缺少条目")
                var dataCount = 0
                val dataEntries = z.entries().toList().filter { !it.isDirectory && it.name != MANIFEST_V2 }
                if (dataEntries.size != expectedDataEntries) {
                    throw BackupFailure("备份校验失败：压缩包条目数与清单不一致")
                }
                val byName = dataEntries.associateBy { it.name }
                for (i in 0 until entries.length()) {
                    val rec = entries.getJSONObject(i)
                    val name = rec.optString("name")
                    val ent = byName[name] ?: throw BackupFailure("备份校验失败：缺少条目 $name")
                    if (ent.size != rec.optLong("size", -1L) || ent.crc != rec.optLong("crc32", -1L)) {
                        throw BackupFailure("备份校验失败：条目 $name 校验值不一致")
                    }
                }
                dataCount = dataEntries.size
                if (dataCount != expectedDataEntries) {
                    throw BackupFailure("备份校验失败：条目数量不一致")
                }
            }
        } catch (t: BackupFailure) {
            throw t
        } catch (t: Throwable) {
            throw BackupFailure("备份文件校验失败：${friendlyMessage(t)}")
        }
    }

    // ------------------------------------------------------------------
    // 恢复
    // ------------------------------------------------------------------

    private data class PreparedBook(val book: Book, val pages: List<PageSource>)
    private data class PreparedGalleryItem(
        val oldFolderId: Long,
        val item: ImageItem
    )

    private suspend fun doRestore(context: Context, source: Uri, startedAt: Long) {
        val app = context.applicationContext as? MangaShelfApp
            ?: throw BackupFailure("应用上下文异常，无法恢复")
        val repo = app.repository
        val storage = repo.storage
        val galleryStorage = app.galleryStorage
        val db = AppDatabase.get(context)

        val tmp = File(context.cacheDir, "backup-restore-${UUID.randomUUID()}.zip")
        tempFile = tmp
        val sourceSize = querySize(context, source) ?: 0L
        progress(force = true) {
            it.copy(
                phase = "PREPARING", done = 0, total = 0, writtenBytes = 0L,
                totalBytes = sourceSize, currentFile = source.lastPathSegment ?: "备份文件",
                message = null
            )
        }

        val rawIn = context.contentResolver.openInputStream(source)
            ?: throw BackupFailure("无法读取备份文件（权限不足或文件已被移动），请重新选择")
        BufferedInputStream(rawIn, BUFFER).use { input ->
            BufferedOutputStream(FileOutputStream(tmp), BUFFER).use { output ->
                val buf = ByteArray(BUFFER)
                var copied = 0L
                while (true) {
                    checkCancel()
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n == 0) continue
                    output.write(buf, 0, n)
                    copied += n
                    progress {
                        it.copy(
                            phase = "PREPARING", writtenBytes = copied,
                            totalBytes = sourceSize.coerceAtLeast(copied)
                        )
                    }
                }
                output.flush()
            }
        }

        val stage = File(context.cacheDir, "backup-restore-stage-${UUID.randomUUID()}")
        stagingDir = stage
        val dataRoot = File(stage, "data")
        var manifest: JSONObject
        var entryFailures = 0
        var totalEntriesBackup = 0
        var extractedBytes = 0L

        try {
            try {
                ZipFile(tmp).use { z ->
                    val newEntry = z.getEntry(MANIFEST_V2)
                    val oldEntry = z.getEntry(MANIFEST_V1)
                    val manifestEntry = newEntry ?: oldEntry
                        ?: throw BackupFailure("这个文件不是漫画书架的备份（缺少清单文件）")
                    manifest = JSONObject(
                        readLimited(z.getInputStream(manifestEntry), MAX_MANIFEST_BYTES).toString()
                    )
                    val format = if (newEntry != null) 2 else manifest.optInt("format", 0)
                    if (format != 1 && format != 2) {
                        throw BackupFailure("备份格式版本不支持（$format），请升级应用后再试")
                    }
                    if (format == 2) {
                        if (manifest.optInt("manifestVersion", 0) != 2 || manifest.optString("sha256").isBlank()) {
                            throw BackupFailure("备份文件不完整：缺少有效的完整性清单，请重新导出备份")
                        }
                        val arr = manifest.optJSONArray("entries")
                            ?: throw BackupFailure("备份文件不完整：清单缺少条目列表，请重新导出")
                        if (arr.length() != manifest.optInt("entryCount", -1)) {
                            throw BackupFailure("备份文件不完整：条目数量与清单不一致，可能复制中断，请重新导出")
                        }
                        val expected = LinkedHashMap<String, JSONObject>()
                        var declaredTotal = 0L
                        for (i in 0 until arr.length()) {
                            val rec = arr.getJSONObject(i)
                            val name = safeRelative(rec.optString("name"))
                            if (name.isBlank()) throw BackupFailure("备份文件已损坏：条目名称非法")
                            if (expected.put(name, rec) != null) {
                                throw BackupFailure("备份文件已损坏：清单存在重复条目")
                            }
                            val size = rec.optLong("size", -1L)
                            if (size < 0) throw BackupFailure("备份文件已损坏：条目大小非法")
                            declaredTotal += size
                        }
                        if (declaredTotal != manifest.optLong("totalSize", -1L)) {
                            throw BackupFailure("备份文件不完整：总大小与清单不一致，可能复制中断，请重新导出")
                        }
                        val dataEntries = z.entries().toList().filter {
                            !it.isDirectory && it.name != MANIFEST_V2 && it.name != MANIFEST_V1
                        }
                        if (dataEntries.size != expected.size) {
                            throw BackupFailure("备份文件不完整：压缩包条目数量与清单不一致，请重新导出")
                        }
                        for (ent in dataEntries) {
                            val rec = expected[ent.name]
                                ?: throw BackupFailure("备份文件不完整：清单中不存在条目 ${ent.name}，请重新导出")
                            if (ent.size != rec.optLong("size", -1L) || ent.crc != rec.optLong("crc32", -1L)) {
                                throw BackupFailure("备份文件不完整：条目 ${ent.name} 的大小或校验值不符，请重新导出")
                            }
                        }
                        if (context.cacheDir.usableSpace in 1 until (declaredTotal + RESERVE_BYTES)) {
                            throw BackupFailure(
                                "存储空间不足：恢复需要约 ${formatBytes(declaredTotal)}，当前可用 ${formatBytes(context.cacheDir.usableSpace)}，请清理空间后重试"
                            )
                        }
                        if (!dataRoot.mkdirs()) throw BackupFailure("无法创建恢复临时目录，请检查存储空间")

                        val digest = MessageDigest.getInstance("SHA-256")
                        totalEntriesBackup = expected.size
                        progress(force = true) {
                            it.copy(
                                phase = "EXTRACTING", done = 0, total = expected.size,
                                writtenBytes = 0L, totalBytes = declaredTotal, currentFile = ""
                            )
                        }
                        var done = 0
                        for ((name, rec) in expected) {
                            checkCancel()
                            val ent = z.getEntry(name)
                            if (ent == null) {
                                entryFailures++
                                done++
                                continue
                            }
                            val outFile = File(dataRoot, safeRelative(name))
                            outFile.parentFile?.mkdirs()
                            val display = File(name).name
                            try {
                                val crc = CRC32()
                                var got = 0L
                                val declaredSize = rec.optLong("size", 0L)
                                BufferedInputStream(z.getInputStream(ent), BUFFER).use { input ->
                                    BufferedOutputStream(FileOutputStream(outFile), BUFFER).use { output ->
                                        val buf = ByteArray(BUFFER)
                                        while (true) {
                                            checkCancel()
                                            val n = input.read(buf)
                                            if (n < 0) break
                                            if (n == 0) continue
                                            got += n
                                            if (got > declaredSize) throw IOException("条目大小超出声明")
                                            output.write(buf, 0, n)
                                            crc.update(buf, 0, n)
                                            digest.update(buf, 0, n)
                                            extractedBytes += n
                                            progress {
                                                it.copy(
                                                    phase = "EXTRACTING", currentFile = display,
                                                    writtenBytes = extractedBytes, totalBytes = declaredTotal
                                                )
                                            }
                                        }
                                        output.flush()
                                    }
                                }
                                if (got != declaredSize || crc.value != rec.optLong("crc32", -1L)) {
                                    throw IOException("条目校验失败")
                                }
                            } catch (c: BackupCancelled) {
                                outFile.delete()
                                throw c
                            } catch (t: Throwable) {
                                // 单个损坏条目记入失败列表并继续；最后汇总提示
                                runCatching { outFile.delete() }
                                entryFailures++
                                Log.w(TAG, "恢复条目失败：$name", t)
                            }
                            done++
                            progress(force = true) {
                                it.copy(
                                    phase = "EXTRACTING", done = done, total = expected.size,
                                    currentFile = display, writtenBytes = extractedBytes,
                                    totalBytes = declaredTotal,
                                    failedEntries = entryFailures
                                )
                            }
                        }
                        if (entryFailures == 0) {
                            val expectedSha = manifest.optString("sha256")
                            if (digest.digest().toHex() != expectedSha) {
                                throw BackupFailure("备份文件校验失败：整体校验和不一致，可能已损坏，请重新导出备份")
                            }
                        }
                    } else {
                        // 兼容旧格式：没有条目清单/CRC manifest，仍用 ZipFile 支持 Zip64，逐条流式解压
                        val dataEntries = z.entries().toList().filter {
                            !it.isDirectory && it.name != MANIFEST_V1 &&
                                (it.name.startsWith(PAGES_ROOT) || it.name.startsWith(GALLERY_ROOT))
                        }
                        if (context.cacheDir.usableSpace < RESERVE_BYTES) {
                            throw BackupFailure("存储空间不足，请清理空间后重试")
                        }
                        if (!dataRoot.mkdirs()) throw BackupFailure("无法创建恢复临时目录，请检查存储空间")
                        totalEntriesBackup = dataEntries.size
                        val declaredTotal = dataEntries.sumOf { it.size.coerceAtLeast(0L) }
                        progress(force = true) {
                            it.copy(
                                phase = "EXTRACTING", done = 0, total = dataEntries.size,
                                writtenBytes = 0L, totalBytes = declaredTotal, currentFile = ""
                            )
                        }
                        var done = 0
                        for (ent in dataEntries) {
                            checkCancel()
                            val display = File(ent.name).name
                            try {
                                val rel = safeRelative(ent.name)
                                if (!rel.startsWith(PAGES_ROOT) && !rel.startsWith(GALLERY_ROOT)) {
                                    throw IOException("非法路径")
                                }
                                val outFile = File(dataRoot, rel)
                                outFile.parentFile?.mkdirs()
                                BufferedInputStream(z.getInputStream(ent), BUFFER).use { input ->
                                    BufferedOutputStream(FileOutputStream(outFile), BUFFER).use { output ->
                                        val buf = ByteArray(BUFFER)
                                        while (true) {
                                            checkCancel()
                                            val n = input.read(buf)
                                            if (n < 0) break
                                            if (n == 0) continue
                                            output.write(buf, 0, n)
                                            extractedBytes += n
                                            progress {
                                                it.copy(
                                                    phase = "EXTRACTING", currentFile = display,
                                                    writtenBytes = extractedBytes,
                                                    totalBytes = declaredTotal.coerceAtLeast(extractedBytes)
                                                )
                                            }
                                        }
                                        output.flush()
                                    }
                                }
                            } catch (c: BackupCancelled) {
                                throw c
                            } catch (t: Throwable) {
                                entryFailures++
                                Log.w(TAG, "旧格式恢复条目失败：${ent.name}", t)
                            }
                            done++
                            progress(force = true) {
                                it.copy(
                                    phase = "EXTRACTING", done = done, total = dataEntries.size,
                                    currentFile = display, writtenBytes = extractedBytes,
                                    totalBytes = declaredTotal.coerceAtLeast(extractedBytes),
                                    failedEntries = entryFailures
                                )
                            }
                        }
                    }
                }
            } catch (t: BackupFailure) {
                throw t
            } catch (c: BackupCancelled) {
                throw c
            } catch (t: Throwable) {
                throw BackupFailure(
                    "备份文件不完整或已损坏，可能复制中断，请重新导出后再恢复（${
                        t.message ?: t.javaClass.simpleName
                    }）"
                )
            }

            checkCancel()
            progress(force = true) {
                it.copy(
                    phase = "COMMITTING", done = totalEntriesBackup, total = totalEntriesBackup,
                    currentFile = "正在写入书架数据", message = null
                )
            }

            val preparedBooks = ArrayList<PreparedBook>()
            var skippedBooks = 0
            var restoredPreviewPages = 0
            val booksJson = manifest.optJSONArray("books") ?: JSONArray()
            for (i in 0 until booksJson.length()) {
                checkCancel()
                val item = booksJson.getJSONObject(i)
                val oldFolder = item.optString("folder")
                if (oldFolder.isBlank()) {
                    skippedBooks++
                    continue
                }
                val pagesJson = item.optJSONArray("pages") ?: JSONArray()
                val newFolder = storage.newFolder()
                val newDir = storage.dirOf(newFolder)
                val sourcePages = ArrayList<PageSource>()
                val usedNames = HashSet<String>()
                try {
                    for (j in 0 until pagesJson.length()) {
                        checkCancel()
                        val p = pagesJson.getJSONObject(j)
                        val relPath = p.optString("relPath")
                        if (relPath.isBlank()) continue
                        val safeRel = runCatching { safeRelative(relPath) }.getOrNull() ?: continue
                        val src = File(dataRoot, "$PAGES_ROOT$oldFolder/$safeRel")
                        if (!src.isFile) continue
                        var name = File(safeRel).name
                        if (name.isBlank()) continue
                        if (!usedNames.add(name)) name = "page_${j + 1}_$name"
                        val dst = File(newDir, name)
                        try {
                            src.copyTo(dst, overwrite = false)
                        } catch (t: Throwable) {
                            runCatching { dst.delete() }
                            entryFailures++
                            Log.w(TAG, "复制页面失败：$src", t)
                            continue
                        }
                        sourcePages += PageSource(
                            relPath = name,
                            originName = p.optString("originName"),
                            sizeBytes = p.optLong("sizeBytes", dst.length()),
                            modifiedAt = p.optLong("modifiedAt", System.currentTimeMillis())
                        )
                    }
                } catch (c: BackupCancelled) {
                    newDir.deleteRecursively()
                    throw c
                }
                if (sourcePages.isEmpty()) {
                    newDir.deleteRecursively()
                    skippedBooks++
                    continue
                }
                val book = Book(
                    title = item.optString("title").ifBlank { "恢复的漫画" },
                    folder = newFolder,
                    pageCount = sourcePages.size,
                    createdAt = item.optLong("createdAt", System.currentTimeMillis()),
                    rtl = item.optBoolean("rtl", true),
                    lastPage = item.optInt("lastPage", 0).coerceIn(0, sourcePages.size - 1),
                    sortMode = item.optString("sortMode").ifBlank { PageSortMode.NATURAL.name },
                    sortAsc = item.optBoolean("sortAsc", true),
                    sourceType = item.optString("sourceType").ifBlank { "RESTORE" },
                    sourceKey = null,
                    sourceTreeUri = null,
                    sortOrder = null
                )
                preparedBooks += PreparedBook(book, sourcePages)
                restoredPreviewPages += sourcePages.size
            }

            // 图片工作栏：先复制文件，再进事务写库
            val preparedGallery = ArrayList<PreparedGalleryItem>()
            val giJson = manifest.optJSONArray("imageItems")
            if (giJson != null) {
                for (i in 0 until giJson.length()) {
                    checkCancel()
                    val o = giJson.getJSONObject(i)
                    val oldRel = o.optString("relPath")
                    if (oldRel.isBlank()) continue
                    val safeRel = runCatching { safeRelative(oldRel) }.getOrNull() ?: continue
                    val src = File(dataRoot, "$GALLERY_ROOT$safeRel")
                    if (!src.isFile) continue
                    val name = o.optString("name", "image")
                    val newRel = galleryStorage.newRelPath(name)
                    val dst = galleryStorage.fileOf(newRel)
                    dst.parentFile?.mkdirs()
                    try {
                        src.copyTo(dst, overwrite = true)
                    } catch (t: Throwable) {
                        runCatching { dst.delete() }
                        entryFailures++
                        Log.w(TAG, "复制图片失败：$src", t)
                        continue
                    }
                    val kind = o.optString("kind").ifBlank { AnimationKind.STATIC.name }
                    if (kind == AnimationKind.UGOIRA.name) {
                        val oldUuid = oldRel.substringBeforeLast('.')
                        val newUuid = newRel.substringBeforeLast('.')
                        val oldDir = File(dataRoot, "$GALLERY_ROOT$UGOIRA_DIR/$oldUuid")
                        val newDir = galleryStorage.ugoiraDir(newUuid)
                        oldDir.listFiles()?.filter { it.isFile }?.forEach { f ->
                            runCatching {
                                newDir.mkdirs()
                                f.copyTo(File(newDir, f.name), overwrite = true)
                            }
                        }
                    }
                    val item = ImageItem(
                        folderId = o.optLong("folderId", 0L),
                        name = name,
                        relPath = newRel,
                        sizeBytes = o.optLong("sizeBytes", dst.length()),
                        modifiedAt = o.optLong("modifiedAt", System.currentTimeMillis()),
                        width = o.optInt("width", 0),
                        height = o.optInt("height", 0),
                        sortIndex = o.optInt("sortIndex", 0),
                        createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                        mimeType = o.optString("mimeType"),
                        kind = kind,
                        frames = o.optInt("frames", 0),
                        durationMs = o.optInt("durationMs", 0)
                    )
                    preparedGallery += PreparedGalleryItem(item.folderId, item)
                }
            }
            val gfJson = manifest.optJSONArray("imageFolders") ?: JSONArray()

            checkCancel()
            var restoredBooks = 0
            var restoredPages = 0
            var restoredGallery = 0
            var committed = false
            try {
                db.withTransaction {
                    for (pb in preparedBooks) {
                        val mode = PageSortMode.fromStorage(pb.book.sortMode)
                        // 注意：这里不能再调用 BookRepository 的 withContext(Dispatchers.IO) 包装方法。
                        // Room 的事务绑定在当前协程的事务调度器/连接上，切线程会丢事务上下文，
                        // 甚至与事务连接互锁；因此事务内直接用 DAO，并在内存中完成页序计算。
                        val pages = orderRestoredPages(pb.pages, mode, pb.book.sortAsc)
                        val id = db.bookDao().insert(pb.book)
                        if (pages.isNotEmpty()) {
                            db.pageDao().insertAll(
                                pages.mapIndexed { index, source ->
                                    PageEntry(
                                        bookId = id,
                                        idx = index,
                                        relPath = source.relPath,
                                        originName = source.originName,
                                        sizeBytes = source.sizeBytes,
                                        modifiedAt = source.modifiedAt,
                                        originPage = source.originPage,
                                        width = source.width,
                                        height = source.height
                                    )
                                }
                            )
                        }
                        restoredBooks++
                        restoredPages += pages.size
                    }
                    if (preparedGallery.isNotEmpty() || gfJson.length() > 0) {
                        val galleryDao = db.imageDao()
                        val idMap = mutableMapOf(0L to 0L)
                        val pending = ArrayList<JSONObject>()
                        for (i in 0 until gfJson.length()) pending += gfJson.getJSONObject(i)
                        var guard = 0
                        while (pending.isNotEmpty() && guard++ < 10000) {
                            val iter = pending.iterator()
                            var movedAny = false
                            while (iter.hasNext()) {
                                val f = iter.next()
                                val oldParent = f.optLong("parentId", 0L)
                                val newParent = idMap[oldParent]
                                if (newParent == null && oldParent != 0L) continue
                                val newId = galleryDao.insertFolder(
                                    ImageFolder(
                                        name = f.optString("name").ifBlank { "恢复的文件夹" },
                                        parentId = newParent ?: 0L,
                                        createdAt = f.optLong("createdAt", System.currentTimeMillis()),
                                        sortMode = f.optString("sortMode").ifBlank { "TIME" },
                                        sortAsc = f.optBoolean("sortAsc", false)
                                    )
                                )
                                idMap[f.optLong("id", 0L)] = newId
                                iter.remove()
                                movedAny = true
                            }
                            if (!movedAny) break
                        }
                        if (preparedGallery.isNotEmpty()) {
                            val chunk = ArrayList<ImageItem>()
                            for (pg in preparedGallery) {
                                chunk += pg.item.copy(folderId = idMap[pg.oldFolderId] ?: 0L)
                                if (chunk.size >= 200) {
                                    galleryDao.insertItems(chunk.toList())
                                    restoredGallery += chunk.size
                                    chunk.clear()
                                }
                            }
                            if (chunk.isNotEmpty()) {
                                galleryDao.insertItems(chunk.toList())
                                restoredGallery += chunk.size
                            }
                        }
                    }
                }
                committed = true
            } finally {
                if (!committed) {
                    // 事务失败 = 数据库自动回滚；新复制的目录/图片无引用，清掉避免半恢复残留
                    runCatching { repo.cleanupOrphanFolders() }
                    runCatching { app.galleryRepository.cleanupOrphans() }
                }
            }

            checkCancel()
            val suffix = buildString {
                if (entryFailures > 0) append("；$entryFailures 个损坏条目已跳过")
                if (skippedBooks > 0) append("；$skippedBooks 本缺少可用页面已跳过")
            }
            finishSuccess(
                "RESTORE",
                "恢复完成：$restoredBooks 本 / $restoredPages 页" +
                    (if (restoredGallery > 0) " · $restoredGallery 张图片" else "") + suffix,
                startedAt
            ) {
                it.copy(
                    done = totalEntriesBackup, total = totalEntriesBackup,
                    writtenBytes = extractedBytes, totalBytes = extractedBytes.coerceAtLeast(it.totalBytes),
                    resultBytes = extractedBytes, resultEntries = restoredPages + restoredGallery,
                    failedEntries = entryFailures, resultUri = source.toString(), message = null
                )
            }
        } finally {
            runCatching { if (stage.exists()) stage.deleteRecursively() }
            stagingDir = null
            runCatching { if (tmp.exists()) tmp.delete() }
            tempFile = null
        }
    }

    // ------------------------------------------------------------------
    // 通用工具
    // ------------------------------------------------------------------

    /** 与 BookRepository.applyPageOrder 同一套排序规则，但在内存里完成，避免事务中切线程。 */
    private fun orderRestoredPages(pages: List<PageSource>, mode: PageSortMode, asc: Boolean): List<PageSource> {
        val comparator: Comparator<PageSource>? = when (mode) {
            PageSortMode.NATURAL -> Comparator { a, b ->
                FolderImporter.compareNatural(
                    a.originName.ifBlank { a.relPath },
                    b.originName.ifBlank { b.relPath }
                )
            }
            PageSortMode.NAME -> Comparator { a, b ->
                a.originName.ifBlank { a.relPath }.compareTo(
                    b.originName.ifBlank { b.relPath },
                    ignoreCase = true
                )
            }
            PageSortMode.MTIME -> compareBy { it.modifiedAt }
            PageSortMode.SIZE -> compareBy { it.sizeBytes }
            PageSortMode.FIXED, PageSortMode.MANUAL -> null
        }
        if (comparator == null) return pages
        val sorted = pages.sortedWith(comparator)
        return if (asc) sorted else sorted.reversed()
    }

    private fun querySize(context: Context, uri: Uri): Long? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
            }
        }.getOrNull()
    }

    /** 只允许相对路径；拒绝绝对路径与任何 .. 段，防 zip 路径穿越。 */
    private fun safeRelative(raw: String): String {
        val normalized = raw.replace('\\', '/')
        if (normalized.isBlank() || normalized.startsWith("/")) throw IOException("非法条目路径")
        val parts = normalized.split('/').filter { it.isNotEmpty() }
        if (parts.isEmpty() || parts.any { it == ".." || it == "." }) throw IOException("非法条目路径")
        return parts.joinToString("/")
    }

    private fun readLimited(input: java.io.InputStream, limit: Long): StringBuilder {
        input.use { ins ->
            val out = StringBuilder()
            val reader = ins.bufferedReader(Charsets.UTF_8)
            val buf = CharArray(8192)
            var total = 0L
            while (true) {
                val n = reader.read(buf)
                if (n < 0) break
                total += n
                if (total > limit) throw IOException("manifest 过大")
                out.append(buf, 0, n)
            }
            return out
        }
    }

    private fun ByteArray.toHex(): String {
        val sb = StringBuilder(size * 2)
        for (b in this) sb.append(String.format(Locale.US, "%02x", b.toInt() and 0xff))
        return sb.toString()
    }

    private fun formatBytes(bytes: Long): String {
        val b = bytes.coerceAtLeast(0L).toDouble()
        return when {
            b >= 1024.0 * 1024.0 * 1024.0 -> String.format(Locale.US, "%.2f GB", b / (1024.0 * 1024.0 * 1024.0))
            b >= 1024.0 * 1024.0 -> String.format(Locale.US, "%.1f MB", b / (1024.0 * 1024.0))
            b >= 1024.0 -> String.format(Locale.US, "%.1f KB", b / 1024.0)
            else -> "${bytes} B"
        }
    }

    private fun friendlyMessage(t: Throwable): String {
        if (t is BackupFailure) return t.message ?: "备份操作失败"
        val raw = t.message ?: t.javaClass.simpleName
        val lower = raw.lowercase(Locale.US)
        return when {
            lower.contains("no space") || lower.contains("enospc") || lower.contains("disk full") ||
                lower.contains("not enough space") ->
                "存储空间不足，请清理空间后重试"
            t is SecurityException || lower.contains("eacces") || lower.contains("permission denied") ->
                "权限不足，无法读写备份文件（$raw）"
            t is java.io.FileNotFoundException ->
                "文件不存在或已被移动/删除，请重新选择（$raw）"
            t is ZipException || t is EOFException || lower.contains("zlib") || lower.contains("unexpected end") ->
                "备份文件不完整或已损坏，可能复制中断，请重新导出后再恢复"
            t is IOException -> "读写文件失败：$raw（请检查剩余空间与存储权限）"
            else -> "操作失败：$raw"
        }
    }

    private fun bookJson(book: Book, pages: List<PageEntry>): JSONObject {
        val obj = JSONObject()
        obj.put("title", book.title)
        obj.put("folder", book.folder)
        obj.put("pageCount", book.pageCount)
        obj.put("createdAt", book.createdAt)
        obj.put("rtl", book.rtl)
        obj.put("lastPage", book.lastPage)
        obj.put("sortMode", book.sortMode)
        obj.put("sortAsc", book.sortAsc)
        obj.put("sourceType", book.sourceType)
        obj.put("sortOrder", book.sortOrder ?: JSONObject.NULL)
        val arr = JSONArray()
        pages.forEach { page ->
            arr.put(JSONObject().apply {
                put("relPath", page.relPath)
                put("originName", page.originName)
                put("sizeBytes", page.sizeBytes)
                put("modifiedAt", page.modifiedAt)
            })
        }
        obj.put("pages", arr)
        return obj
    }

    // ------------------------------------------------------------------
    // 状态持久化（进度持久化 / 被杀后展示中断状态）
    // ------------------------------------------------------------------

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun saveState(context: Context, state: BackupUiState?) {
        val editor = prefs(context).edit()
        if (state == null) {
            editor.remove(KEY)
        } else {
            val o = JSONObject()
            o.put("kind", state.kind)
            o.put("phase", state.phase)
            o.put("done", state.done)
            o.put("total", state.total)
            o.put("currentFile", state.currentFile)
            o.put("writtenBytes", state.writtenBytes)
            o.put("totalBytes", state.totalBytes)
            o.put("startedAt", state.startedAt)
            o.put("elapsedMs", state.elapsedMs)
            o.put("running", state.running)
            o.put("message", state.message ?: "")
            o.put("resultPath", state.resultPath ?: "")
            o.put("resultUri", state.resultUri ?: "")
            o.put("resultBytes", state.resultBytes)
            o.put("resultEntries", state.resultEntries)
            o.put("failedEntries", state.failedEntries)
            o.put("requestUri", state.requestUri ?: "")
            o.put("retryable", state.retryable)
            editor.putString(KEY, o.toString())
        }
        editor.apply()
    }

    private fun loadState(context: Context): BackupUiState? {
        val raw = prefs(context).getString(KEY, null) ?: return null
        val o = JSONObject(raw)
        return BackupUiState(
            kind = o.optString("kind", "EXPORT"),
            phase = o.optString("phase", "PREPARING"),
            done = o.optInt("done", 0),
            total = o.optInt("total", 0),
            currentFile = o.optString("currentFile", ""),
            writtenBytes = o.optLong("writtenBytes", 0L),
            totalBytes = o.optLong("totalBytes", 0L),
            startedAt = o.optLong("startedAt", 0L),
            elapsedMs = o.optLong("elapsedMs", 0L),
            running = o.optBoolean("running", false),
            message = o.optString("message", "").takeIf { it.isNotEmpty() },
            resultPath = o.optString("resultPath", "").takeIf { it.isNotEmpty() },
            resultUri = o.optString("resultUri", "").takeIf { it.isNotEmpty() },
            resultBytes = o.optLong("resultBytes", 0L),
            resultEntries = o.optInt("resultEntries", 0),
            failedEntries = o.optInt("failedEntries", 0),
            requestUri = o.optString("requestUri", "").takeIf { it.isNotEmpty() },
            retryable = o.optBoolean("retryable", false)
        )
    }
}
