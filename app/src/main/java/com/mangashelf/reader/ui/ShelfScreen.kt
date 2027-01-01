package com.mangashelf.reader.ui

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.Manifest
import android.net.Uri
import android.os.Build
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mangashelf.reader.data.BackupTaskManager
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.mangashelf.reader.MangaShelfApp
import com.mangashelf.reader.data.AutoBackup
import com.mangashelf.reader.data.Book
import com.mangashelf.reader.data.CoverQuality
import com.mangashelf.reader.data.Diagnostics
import com.mangashelf.reader.data.ImportSortPrefs
import com.mangashelf.reader.data.PageSortMode
import com.mangashelf.reader.data.SearchHistory
import com.mangashelf.reader.export.Exporter
import com.mangashelf.reader.importer.ArchiveGrouping
import com.mangashelf.reader.importer.ArchiveScanResult
import com.mangashelf.reader.importer.FileNames
import com.mangashelf.reader.importer.FolderImporter
import com.mangashelf.reader.ui.theme.ComicScrim
import com.mangashelf.reader.ui.theme.ThemeMode
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ShelfScreen(
    onOpenBook: (Long) -> Unit,
    onManagePages: (Long) -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenGallery: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenManage: () -> Unit,
    themeMode: ThemeMode,
    onThemeChange: (ThemeMode) -> Unit
) {

    val context = LocalContext.current
    val app = context.applicationContext as MangaShelfApp
    val viewModel: ShelfViewModel = viewModel()
    val books by viewModel.books.collectAsStateWithLifecycle()
    val importState by viewModel.importState.collectAsStateWithLifecycle()
    val order by viewModel.order.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val interrupted by viewModel.interrupted.collectAsStateWithLifecycle()
    val covers by viewModel.covers.collectAsStateWithLifecycle()
    val coverQuality by viewModel.coverQuality.collectAsStateWithLifecycle()
    val continueBook by viewModel.continueBook.collectAsStateWithLifecycle()
    val pinOrder by viewModel.pinOrder.collectAsStateWithLifecycle()
    val displayMode by viewModel.displayMode.collectAsStateWithLifecycle()
    val pagedPage by viewModel.pagedPage.collectAsStateWithLifecycle()
    val browseResetVersion by viewModel.browseResetVersion.collectAsStateWithLifecycle()

    // 导入期间不让屏幕自动熄灭：锁屏是导入被系统挂起最常见的原因之一。
    // 真正切到后台时靠 ImportForegroundService 保命，两者配合。
    val importing = importState is ImportUiState.Running || importState is ImportUiState.Batch
    DisposableEffect(importing) {
        val window = (context as? Activity)?.window
        if (importing) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    // Android 13+ 通知权限：第一次真正开始导入时再问，避免启动就弹权限框。
    // 拒绝不影响导入：前台服务仍会运行，只是通知栏看不到进度，下面给一句明确提示。
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(context, "未开启通知权限：导入会继续，但状态栏看不到进度。", Toast.LENGTH_LONG).show()
        }
    }
    var askedNotification by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(importing) {
        if (!importing || askedNotification ||
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
        ) return@LaunchedEffect
        askedNotification = true
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    var showImportDialog by remember { mutableStateOf(false) }
    // 导入前的排序选择（图片/文件夹两种来源各自记默认值）
    var pendingSort by remember { mutableStateOf<PendingImport?>(null) }
    // v1.5.9：分批导入的待导入文件夹。系统的文件夹选择器只能单选，
    // 「多选」改由 App 自己承担：加一个算一个，最后一次性提交成多个批次。
    var batchDialogOpen by remember { mutableStateOf(false) }
    var batchPicks by remember { mutableStateOf<List<BatchPick>>(emptyList()) }
    var batchScanning by remember { mutableStateOf(false) }
    val batchScope = rememberCoroutineScope()
    // 长按「保存到相册」要导整本还是只导封面
    var saveChoiceBookId by remember { mutableStateOf<Long?>(null) }
    // Android 9 及以下写相册要先要存储权限；等授权时把待保存的参数缓存起来
    var pendingSave by remember { mutableStateOf<Pair<Book, Boolean>?>(null) }
    val saveState by viewModel.saveState.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    // 搜索：点放大镜展开输入框，再点关闭收起。收起时清空关键词，书架恢复完整。
    var searchActive by rememberSaveable { mutableStateOf(false) }
    var searchText by rememberSaveable { mutableStateOf("") }
    // v1.5.7 需求三：搜索历史（最近 20 条，点一下就复用，可单条删除或清空）
    var searchHistory by remember { mutableStateOf(SearchHistory.load(context)) }
    var showHistoryMenu by remember { mutableStateOf(false) }
    // v1.5.7 需求六：手动备份 / 恢复（自动备份每天一次，这里给用户一个立刻能按的按钮）
    val backupScope = rememberCoroutineScope()
    var backupMenu by remember { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    var showSortMenu by remember { mutableStateOf(false) }
    var showLayoutMenu by remember { mutableStateOf(false) }
    // 书架布局：切换后立刻生效并记住，下次打开 App 还是这个视图
    var layout by remember {
        mutableStateOf(runCatching { ShelfLayoutPrefs.load(context) }.getOrDefault(ShelfLayout.GRID))
    }
    var showThemeMenu by remember { mutableStateOf(false) }
    var showImportSortSettings by remember { mutableStateOf(false) }
    var showBackupMenu by remember { mutableStateOf(false) }
    var optionsBookId by remember { mutableStateOf<Long?>(null) }
    var pageOrderBookId by remember { mutableStateOf<Long?>(null) }
    var pendingZip by remember { mutableStateOf<File?>(null) }
    val safeMode = app.safeMode
    // 切页模式：总页数由 PagedShelf 回传；跳页请求带 nonce，连续点同一页也能重新触发。
    var pagerTotalPages by remember { mutableStateOf(0) }
    var pagerJump by remember { mutableStateOf<PagerJump?>(null) }
    var pagerJumpNonce by remember { mutableStateOf(0) }
    var showJumpDialog by rememberSaveable { mutableStateOf(false) }

    // 展开搜索时自动聚焦输入框；收起时清空关键词（书架立刻恢复完整）
    LaunchedEffect(searchActive) {
        if (searchActive) {
            runCatching { searchFocus.requestFocus() }
        } else {
            searchText = ""
            viewModel.setQuery("")
        }
    }

    // 书架界面稳定显示 1.2 秒 → 本轮启动算健康。
    // 不能等"有书"才标记：新装用户书架是空的，否则会被启动守卫误判成连续启动失败而进安全模式。
    LaunchedEffect(Unit) {
        delay(1200)
        app.markShelfHealthy()
    }

    // 数据被清空/过滤为空，或切回下滑列表时收起跳页弹窗与过期请求，避免对 0 页操作。
    LaunchedEffect(books.isEmpty(), displayMode) {
        if (books.isEmpty() || displayMode != ShelfDisplayMode.PAGED) {
            showJumpDialog = false
            pagerJump = null
        }
    }

    // 导出：先选格式，再让用户选目标目录（SAF 每次都要选，避免授权失效和写到看不见的地方）
    var exportBooks by remember { mutableStateOf<List<Book>>(emptyList()) }
    var exportFormat by remember { mutableStateOf<Exporter.Format?>(null) }
    val exportTreePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        val format = exportFormat
        val targets = exportBooks
        exportFormat = null
        exportBooks = emptyList()
        if (uri != null && format != null && targets.isNotEmpty()) {
            viewModel.startExport(targets, format, uri)
        }
    }

    // 安全模式下导出诊断包：先在本应用私有目录生成，再让用户选保存位置
    val exportZip = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        val zip = pendingZip
        if (uri != null && zip != null && zip.exists()) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    zip.inputStream().use { input -> input.copyTo(out) }
                }
            }.onSuccess {
                Toast.makeText(context, "诊断包已保存", Toast.LENGTH_LONG).show()
            }.onFailure {
                Toast.makeText(context, "保存失败：" + (it.message ?: "未知错误"), Toast.LENGTH_LONG).show()
            }
        }
        pendingZip = null
    }

    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importPdf(uri)
    }

    // CBZ / ZIP 漫画包：v1.7 先在后台识别分组；只有识别出多本才进入预览，单本仍走原导入路径。
    // 不同文件管理器给 .cbz 报的 MIME 不一样，都列上。
    var archiveScanning by remember { mutableStateOf(false) }
    var archivePreviewRequest by remember { mutableStateOf<Pair<Uri, ArchiveScanResult>?>(null) }
    val archiveScanScope = rememberCoroutineScope()
    val archivePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            archiveScanScope.launch {
                archiveScanning = true
                val scan = runCatching {
                    withContext(Dispatchers.IO) {
                        val rawName = FileNames.displayName(context, uri) ?: "未命名漫画"
                        ArchiveGrouping.scanForPreview(
                            context = context,
                            uri = uri,
                            fallbackTitle = FileNames.stripExtension(rawName),
                            thumbDir = File(context.cacheDir, "archive_preview")
                        )
                    }
                }.getOrNull()
                archiveScanning = false
                if (scan != null && scan.groups.size > 1) {
                    archivePreviewRequest = uri to scan
                } else {
                    // 单本或识别失败：保持原行为（原导入器会继续排序、过滤并给出自己的错误提示）。
                    viewModel.importArchive(uri)
                }
            }
        }
    }
    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) pendingSort = PendingImport.Images(uris)
    }

    // 选一个文件夹 → 整个文件夹成一本书（排序规则在弹窗里选，默认取上次的设置）
    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            pendingSort = PendingImport.Folder(uri)
        }
    }

    // 批量导入：选父文件夹，每个子文件夹 = 一本书
    val batchPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            viewModel.importBatch(uri)
        }
    }

    // v1.5.9：分批导入改成「一次加一个父目录」。
    // 旧实现用 OpenMultipleDocuments + directory MIME 是行不通的：
    // ACTION_OPEN_DOCUMENT 根本选不了目录，能选目录的 ACTION_OPEN_DOCUMENT_TREE 又不支持多选。
    // 多选因此在 App 里做——每选一次就扫描子文件夹数/页数/体积，追加到 batchPicks。
    val batchFolderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            if (batchPicks.any { it.uri == uri }) {
                viewModel.notify("这个文件夹已经添加过了")
            } else {
                batchScanning = true
                batchScope.launch {
                    val stats = withContext(Dispatchers.IO) {
                        runCatching { FolderImporter.inspect(context, uri) }
                            .getOrDefault(FolderImporter.FolderStats(0, 0, 0L, false))
                    }
                    val name = withContext(Dispatchers.IO) {
                        runCatching { DocumentFile.fromTreeUri(context, uri)?.name }.getOrNull()
                    } ?: "文件夹 ${batchPicks.size + 1}"
                    if (stats.bookCount == 0 && stats.pageCount == 0) {
                        viewModel.notify("「$name」里既没有子文件夹也没有图片，导不出内容")
                    } else {
                        batchPicks = batchPicks + BatchPick(
                            uri = uri,
                            name = name,
                            bookCount = stats.bookCount,
                            pageCount = stats.pageCount,
                            bytes = stats.totalBytes,
                            truncated = stats.truncated
                        )
                    }
                    batchScanning = false
                }
            }
        }
    }
    val launchBatchPick = { batchFolderPicker.launch(null) }

    val launchPdf = { pdfPicker.launch(arrayOf("application/pdf")) }
    val launchImages = { imagePicker.launch(arrayOf("image/*")) }
    val launchFolder = { folderPicker.launch(null) }
    val launchBatch = { batchPicker.launch(null) }
    val launchArchive = {
        archivePicker.launch(
            arrayOf(
                "application/zip",
                "application/x-zip-compressed",
                "application/x-cbz",
                "application/vnd.comicbook+zip",
                "application/octet-stream"
            )
        )
    }

    // 备份 = 一个 zip（含图片）。存到用户选的位置，不依赖账号或服务器
    val selectMode by viewModel.selectMode.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    var showTagDialog by rememberSaveable { mutableStateOf(false) }
    var confirmDeleteSelected by rememberSaveable { mutableStateOf(false) }
    var tagText by rememberSaveable { mutableStateOf("") }

    val batchRows by viewModel.batchRows.collectAsStateWithLifecycle()
    val historyRows by viewModel.history.collectAsStateWithLifecycle()
    val batchHistory by viewModel.batchHistory.collectAsStateWithLifecycle()
    var showHistoryPage by rememberSaveable { mutableStateOf(false) }
    var showQueue by rememberSaveable { mutableStateOf(false) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    // v1.5.8：设置页与独立搜索页（原来这些开关挤在顶栏，屏幕一窄就看不见）
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var searchPageOpen by rememberSaveable { mutableStateOf(false) }

    // 从设置页返回时刷新布局：原先只在首次组合读取，“书架视图”改了要重启才生效。
    LaunchedEffect(settingsOpen) {
        if (!settingsOpen) {
            val loadedLayout = runCatching { ShelfLayoutPrefs.load(context) }
                .getOrDefault(ShelfLayout.GRID)
            if (loadedLayout != layout) {
                layout = loadedLayout
                // 网格/列表/瀑布流的行高、容量完全不同，旧像素位置不能搬过去：按“切换布局回到顶部”处理。
                viewModel.resetBrowsePosition()
            }
        }
    }

    val backupTaskState by BackupTaskManager.state.collectAsStateWithLifecycle()
    val notifyPermissionForBackup = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(context, "未开启通知权限：备份任务会继续，但状态栏看不到进度。", Toast.LENGTH_LONG).show()
        }
    }
    val askBackupNotification: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notifyPermissionForBackup.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val backupCreate = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            askBackupNotification()
            if (!BackupTaskManager.startExport(context, uri)) {
                Toast.makeText(context, "已有备份任务进行中，请等待完成或先取消", Toast.LENGTH_SHORT).show()
            }
        }
    }
    val backupOpen = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            askBackupNotification()
            if (!BackupTaskManager.startRestore(context, uri)) {
                Toast.makeText(context, "已有备份任务进行中，请等待完成或先取消", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // 保存到相册：10+ 直接写；9- 先申请 WRITE_EXTERNAL_STORAGE
    val storagePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingSave
        pendingSave = null
        if (pending == null) return@rememberLauncherForActivityResult
        if (granted) {
            viewModel.saveToGallery(pending.first, pending.second)
        } else {
            Toast.makeText(
                context,
                "没有存储权限，写不进相册。可以在系统设置里给本应用开启后重试。",
                Toast.LENGTH_LONG
            ).show()
        }
    }
    val startSave: (Book, Boolean) -> Unit = { book, allPages ->
        val needPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        if (needPermission) {
            pendingSave = book to allPages
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            viewModel.saveToGallery(book, allPages)
        }
    }

    // v1.7：导出/恢复进度界面独立于设置页，离开设置页/切后台后仍可回来查看真实进度
    backupTaskState?.let { st ->
        BackupTaskDialog(
            state = st,
            onPickExport = {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                backupCreate.launch("漫画书架备份-$stamp.zip")
            },
            onPickRestore = { backupOpen.launch(arrayOf("*/*")) }
        )
    }

    // v1.5.6：导入历史做成独立整页，饼图要有地方画
    // ---------- v1.5.8：设置页 ----------
    if (settingsOpen) {
        SettingsScreen(
            themeMode = themeMode,
            onThemeChange = onThemeChange,
            pinOrder = pinOrder,
            onPinOrderChange = { enabled ->
                viewModel.setPinOrder(enabled)
                Toast.makeText(
                    context,
                    if (enabled) "已开启固定排序：当前顺序已锁定，阅读后不置顶"
                    else "已关闭固定排序：最近阅读的漫画会置顶",
                    Toast.LENGTH_SHORT
                ).show()
            },
            displayMode = displayMode,
            onDisplayModeChange = { mode ->
                viewModel.setDisplayMode(mode)
                pagerTotalPages = 0
                pagerJump = null
                Toast.makeText(
                    context,
                    if (mode == ShelfDisplayMode.PAGED) "已切换到切页/翻页模式：从第一页开始"
                    else "已切换到下滑列表模式：回到顶部",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onBack = { settingsOpen = false },
            onBackupNow = {
                backupScope.launch {
                    val f = AutoBackup.backupNow(context)
                    Toast.makeText(
                        context,
                        if (f == null) "备份失败（空间不足或数据库过大）" else "已备份：${f.name}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            },
            onRestoreLocal = {
                backupScope.launch {
                    val latest = AutoBackup.list(context).firstOrNull()
                    if (latest == null) {
                        Toast.makeText(context, "还没有可恢复的备份", Toast.LENGTH_SHORT).show()
                    } else {
                        val ok = AutoBackup.restore(context, latest)
                        Toast.makeText(
                            context,
                            if (ok) "已恢复，请从后台划掉本 App 再重新打开" else "恢复失败",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            },
            onExportZip = {
                if (BackupTaskManager.state.value?.running == true) {
                    Toast.makeText(context, "已有备份任务进行中，请等待完成或先取消", Toast.LENGTH_SHORT).show()
                } else {
                    val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                    backupCreate.launch("漫画书架备份-$stamp.zip")
                }
            },
            onImportZip = {
                if (BackupTaskManager.state.value?.running == true) {
                    Toast.makeText(context, "已有备份任务进行中，请等待完成或先取消", Toast.LENGTH_SHORT).show()
                } else {
                    backupOpen.launch(arrayOf("*/*"))
                }
            },
            onOpenQueue = {
                settingsOpen = false
                showQueue = true
            },
            onOpenHistory = {
                settingsOpen = false
                showHistoryPage = true
            },
            onOpenDiagnostics = {
                settingsOpen = false
                onOpenDiagnostics()
            },
            onOpenManage = onOpenManage
        )
        return
    }

    // ---------- v1.5.8：独立搜索页 ----------
    if (searchPageOpen) {
        // 热门标签：书架里出现次数最多的作者/标签，最多 12 个
        val hotTags = remember(books) {
            books.asSequence()
                .flatMap { b ->
                    sequenceOf(b.author) + b.tags.split(' ', ',', '，', '、', '/').asSequence()
                }
                .map { it.trim() }
                .filter { it.isNotEmpty() && it.length <= 12 }
                .groupingBy { it }
                .eachCount()
                .entries
                .sortedByDescending { it.value }
                .take(12)
                .map { it.key }
        }
        SearchScreen(
            query = searchText,
            onQueryChange = {
                searchText = it
                viewModel.setQuery(it)
                if (it.length >= 2) SearchHistory.add(context, it)
            },
            results = books,
            covers = covers,
            history = searchHistory,
            hotTags = hotTags,
            onDeleteHistory = { searchHistory = SearchHistory.remove(context, it) },
            onClearHistory = {
                SearchHistory.clear(context)
                searchHistory = emptyList()
            },
            onOpenBook = {
                searchPageOpen = false
                onOpenBook(it)
            },
            onBack = { searchPageOpen = false }
        )
        return
    }

    if (showHistoryPage) {
        BatchHistoryScreen(
            batches = batchHistory,
            onBack = { showHistoryPage = false },
            onClear = { viewModel.clearImportHistory() },
            onExport = { viewModel.exportReport(context) }
        )
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    if (searchActive) {
                        Box {
                            OutlinedTextField(
                                value = searchText,
                                onValueChange = {
                                    searchText = it
                                    viewModel.setQuery(it)
                                    // 输满 2 个字才记历史，避免把单字也存一堆
                                    if (it.length >= 2) SearchHistory.add(context, it)
                                },
                                placeholder = { Text("搜索书名 / 作者 / 标签 / 文件夹") },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyLarge,
                                trailingIcon = {
                                    TextButton(onClick = {
                                        searchHistory = SearchHistory.load(context)
                                        showHistoryMenu = true
                                    }) {
                                        Text("历史", style = MaterialTheme.typography.labelMedium)
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(end = 4.dp)
                                    .focusRequester(searchFocus)
                            )
                            DropdownMenu(
                                expanded = showHistoryMenu,
                                onDismissRequest = { showHistoryMenu = false }
                            ) {
                                if (searchHistory.isEmpty()) {
                                    DropdownMenuItem(
                                        text = { Text("还没有搜索记录") },
                                        onClick = { showHistoryMenu = false }
                                    )
                                } else {
                                    searchHistory.forEach { term ->
                                        DropdownMenuItem(
                                            text = { Text(term) },
                                            onClick = {
                                                searchText = term
                                                viewModel.setQuery(term)
                                                showHistoryMenu = false
                                            },
                                            trailingIcon = {
                                                TextButton(onClick = {
                                                    SearchHistory.remove(context, term)
                                                    searchHistory = SearchHistory.load(context)
                                                }) {
                                                    Text("删", style = MaterialTheme.typography.labelSmall)
                                                }
                                            }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("清空历史") },
                                        onClick = {
                                            SearchHistory.clear(context)
                                            searchHistory = emptyList()
                                            showHistoryMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    } else {
                        Text(
                            text = "漫画书架",
                            fontWeight = FontWeight.Bold
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                ),
                actions = {
                    // 工作栏切换：漫画 ⇄ 图片，两边的数据完全隔离
                    WorkspaceSwitch(
                        current = com.mangashelf.reader.data.GalleryPrefs.WORKSPACE_COMIC,
                        onComic = { },
                        onGallery = onOpenGallery,
                        modifier = Modifier.padding(end = 4.dp)
                    )
                    IconButton(onClick = { searchPageOpen = true }) {
                        Icon(Icons.Rounded.Search, contentDescription = "搜索")
                    }
                    TextButton(onClick = onOpenBrowser) {
                        Text("文件", color = MaterialTheme.colorScheme.onBackground)
                    }
                    TextButton(onClick = { settingsOpen = true }) {
                        Text("设置", color = MaterialTheme.colorScheme.onBackground)
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showImportDialog = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                text = { Text("导入漫画") }
            )
        },
        bottomBar = {
            if (displayMode == ShelfDisplayMode.PAGED && books.isNotEmpty() && pagerTotalPages > 0) {
                ShelfPagerBar(
                    currentPage = pagedPage.coerceIn(0, (pagerTotalPages - 1).coerceAtLeast(0)),
                    totalPages = pagerTotalPages,
                    onSelectPage = { index ->
                        pagerJumpNonce += 1
                        pagerJump = PagerJump(index, pagerJumpNonce)
                    },
                    onCustomJump = { showJumpDialog = true }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (books.isEmpty()) {
                if (query.isNotBlank()) {
                    // 有搜索词但没结果：不能显示「书架空空」的导入引导，那会误导成书丢了
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "没有匹配「${query.trim()}」的书",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "换个关键词，或点右上角 × 关闭搜索",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    EmptyShelf(
                        onPickFolder = launchFolder,
                        onPickPdf = launchPdf,
                        onPickImages = launchImages
                    )
                }
            } else if (displayMode == ShelfDisplayMode.PAGED) {
                PagedShelf(
                    books = books,
                    covers = covers,
                    showCover = !safeMode,
                    selection = selection,
                    initialPage = pagedPage,
                    jumpRequest = pagerJump,
                    onPageChanged = { viewModel.setPagedPage(it) },
                    onTotalPagesChanged = { pagerTotalPages = it },
                    onBookClick = { id ->
                        if (selectMode) viewModel.toggleSelect(id) else onOpenBook(id)
                    },
                    onBookLongClick = { id ->
                        if (selectMode) viewModel.toggleSelect(id) else optionsBookId = id
                    }
                )
            } else {
                // 滚动区 state 的“条件变更版本号”：从阅读页返回不变（重建后用锚点恢复）；
                // 搜索/排序/切换展示模式/切换布局时才递增（key 重建 state → 直接回到顶部）。
                key(browseResetVersion) {
                    when (layout) {
                        ShelfLayout.GRID -> {
                            val scrollTarget = viewModel.currentScrollAnchor()
                                ?.resolveScrollTarget(layout, books, continueBook != null)
                            val gridState = rememberLazyGridState(
                                initialFirstVisibleItemIndex = scrollTarget?.index ?: 0,
                                initialFirstVisibleItemScrollOffset = scrollTarget?.offset ?: 0
                            )
                            val loadedCount = rememberUpdatedState(books.size)
                            val saveAnchor = rememberUpdatedState(newValue = { anchor: ShelfScrollAnchor? ->
                                viewModel.updateScrollAnchor(anchor)
                            })
                            LaunchedEffect(gridState, layout) {
                                snapshotFlow {
                                    val firstIndex = gridState.firstVisibleItemIndex
                                    Triple(
                                        firstIndex,
                                        gridState.firstVisibleItemScrollOffset,
                                        gridState.layoutInfo.visibleItemsInfo
                                            .firstOrNull { it.index == firstIndex }?.key
                                    )
                                }.collect { (index, offset, topKey) ->
                                    // 首帧还没完成测量时 topKey 为空，跳过；等 layoutInfo 有稳定 key 再保存。
                                    if (topKey != null) {
                                        val anchor = scrollAnchorFrom(layout, index, offset, topKey, loadedCount.value)
                                        if (anchor != null) saveAnchor.value(anchor)
                                    }
                                }
                            }
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                state = gridState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(18.dp)
                            ) {
                                continueBook?.let { recent ->
                                    item(span = { GridItemSpan(maxLineSpan) }, key = CONTINUE_READING_ITEM_KEY) {
                                        ContinueReadingCard(
                                            book = recent,
                                            coverPath = covers[recent.id].orEmpty(),
                                            onClick = { onOpenBook(recent.id) }
                                        )
                                    }
                                }
                                items(books, key = { it.id }) { book ->
                                    BookCard(
                                        book = book,
                                        coverPath = covers[book.id].orEmpty(),
                                        showCover = !safeMode,
                                        selected = selection.contains(book.id),
                                        onClick = {
                                            if (selectMode) viewModel.toggleSelect(book.id) else onOpenBook(book.id)
                                        },
                                        onLongClick = {
                                            if (selectMode) viewModel.toggleSelect(book.id) else optionsBookId = book.id
                                        }
                                    )
                                }
                            }
                        }

                        ShelfLayout.LIST -> {
                            val scrollTarget = viewModel.currentScrollAnchor()
                                ?.resolveScrollTarget(layout, books, continueBook != null)
                            val listState = rememberLazyListState(
                                initialFirstVisibleItemIndex = scrollTarget?.index ?: 0,
                                initialFirstVisibleItemScrollOffset = scrollTarget?.offset ?: 0
                            )
                            val loadedCount = rememberUpdatedState(books.size)
                            val saveAnchor = rememberUpdatedState(newValue = { anchor: ShelfScrollAnchor? ->
                                viewModel.updateScrollAnchor(anchor)
                            })
                            LaunchedEffect(listState, layout) {
                                snapshotFlow {
                                    val firstIndex = listState.firstVisibleItemIndex
                                    Triple(
                                        firstIndex,
                                        listState.firstVisibleItemScrollOffset,
                                        listState.layoutInfo.visibleItemsInfo
                                            .firstOrNull { it.index == firstIndex }?.key
                                    )
                                }.collect { (index, offset, topKey) ->
                                    if (topKey != null) {
                                        val anchor = scrollAnchorFrom(layout, index, offset, topKey, loadedCount.value)
                                        if (anchor != null) saveAnchor.value(anchor)
                                    }
                                }
                            }
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                continueBook?.let { recent ->
                                    item(key = CONTINUE_READING_ITEM_KEY) {
                                        ContinueReadingCard(
                                            book = recent,
                                            coverPath = covers[recent.id].orEmpty(),
                                            onClick = { onOpenBook(recent.id) }
                                        )
                                    }
                                }
                                items(books, key = { it.id }) { book ->
                                    BookRow(
                                        book = book,
                                        coverPath = covers[book.id].orEmpty(),
                                        showCover = !safeMode,
                                        selected = selection.contains(book.id),
                                        onClick = {
                                            if (selectMode) viewModel.toggleSelect(book.id) else onOpenBook(book.id)
                                        },
                                        onLongClick = {
                                            if (selectMode) viewModel.toggleSelect(book.id) else optionsBookId = book.id
                                        }
                                    )
                                }
                            }
                        }

                        ShelfLayout.STAGGERED -> {
                            val scrollTarget = viewModel.currentScrollAnchor()
                                ?.resolveScrollTarget(layout, books, continueBook != null)
                            val staggeredState = rememberLazyStaggeredGridState(
                                initialFirstVisibleItemIndex = scrollTarget?.index ?: 0,
                                initialFirstVisibleItemScrollOffset = scrollTarget?.offset ?: 0
                            )
                            val loadedCount = rememberUpdatedState(books.size)
                            val saveAnchor = rememberUpdatedState(newValue = { anchor: ShelfScrollAnchor? ->
                                viewModel.updateScrollAnchor(anchor)
                            })
                            LaunchedEffect(staggeredState, layout) {
                                snapshotFlow {
                                    val firstIndex = staggeredState.firstVisibleItemIndex
                                    Triple(
                                        firstIndex,
                                        staggeredState.firstVisibleItemScrollOffset,
                                        staggeredState.layoutInfo.visibleItemsInfo
                                            .firstOrNull { it.index == firstIndex }?.key
                                    )
                                }.collect { (index, offset, topKey) ->
                                    if (topKey != null) {
                                        val anchor = scrollAnchorFrom(layout, index, offset, topKey, loadedCount.value)
                                        if (anchor != null) saveAnchor.value(anchor)
                                    }
                                }
                            }
                            LazyVerticalStaggeredGrid(
                                columns = StaggeredGridCells.Fixed(2),
                                state = staggeredState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalItemSpacing = 18.dp
                            ) {
                                continueBook?.let { recent ->
                                    item(span = StaggeredGridItemSpan.FullLine, key = CONTINUE_READING_ITEM_KEY) {
                                        ContinueReadingCard(
                                            book = recent,
                                            coverPath = covers[recent.id].orEmpty(),
                                            onClick = { onOpenBook(recent.id) }
                                        )
                                    }
                                }
                                items(books, key = { it.id }) { book ->
                                    BookCard(
                                        book = book,
                                        coverPath = covers[book.id].orEmpty(),
                                        showCover = !safeMode,
                                        // 0.60 ~ 0.78 之间按书轮换，相邻两列自然错开
                                        coverRatio = 0.60f + (book.id % 4).toFloat() * 0.06f,
                                        selected = selection.contains(book.id),
                                        onClick = {
                                            if (selectMode) viewModel.toggleSelect(book.id) else onOpenBook(book.id)
                                        },
                                        onLongClick = {
                                            if (selectMode) viewModel.toggleSelect(book.id) else optionsBookId = book.id
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (selectMode) {
                BatchActionBar(
                    count = selection.size,
                    total = books.size,
                    onSelectAll = { viewModel.selectAll() },
                    onSave = { viewModel.saveSelectedToGallery() },
                    onTag = {
                        tagText = ""
                        showTagDialog = true
                    },
                    onExport = {
                        exportBooks = books.filter { selection.contains(it.id) }
                    },
                    onDelete = { confirmDeleteSelected = true },
                    onCancel = { viewModel.exitSelectMode() },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
                )
            }

            if (safeMode) {
                SafeModeBanner(
                    modifier = Modifier.align(Alignment.TopCenter),
                    onExport = {
                        val zip = Diagnostics.export(context)
                        if (zip == null) {
                            Toast.makeText(context, "导出失败：磁盘空间不足或无写权限", Toast.LENGTH_LONG).show()
                        } else {
                            pendingZip = zip
                            exportZip.launch(zip.name)
                        }
                    }
                )
            }

            // 上次导入被系统打断（进程被回收/用户强杀）：说清楚差几本，并给重试入口。
            // 只在没有导入在跑的时候显示，免得和进行中的进度条打架。
            interrupted?.let { info ->
                if (!importing) {
                    InterruptedBanner(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(start = 16.dp, end = 16.dp, bottom = 96.dp),
                        info = info,
                        onRetry = { viewModel.retryInterrupted() },
                        onDismiss = { viewModel.dismissInterrupted() }
                    )
                }
            }
        }
    }

    if (showJumpDialog && displayMode == ShelfDisplayMode.PAGED && books.isNotEmpty() && pagerTotalPages > 0) {
        CustomJumpDialog(
            totalPages = pagerTotalPages,
            onDismiss = { showJumpDialog = false },
            onJump = { pageIndex ->
                pagerJumpNonce += 1
                pagerJump = PagerJump(pageIndex, pagerJumpNonce)
                showJumpDialog = false
            }
        )
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("导入漫画") },
            text = {
                Column {
                    Text(
                        text = "选一个 PDF、一批图片、一整个文件夹，或者一个 CBZ / ZIP 漫画包（整个文件夹和压缩包都会按文件名顺序排成一本）。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = {
                            showImportDialog = false
                            launchFolder()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("选择文件夹（整本成一本书）")
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            showImportDialog = false
                            launchBatch()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("批量导入（父文件夹里的每一本）")
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            showImportDialog = false
                            batchDialogOpen = true
                            launchBatchPick()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("分批导入（多选文件夹，每夹一批）")
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            showImportDialog = false
                            launchPdf()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("选择 PDF 文件")
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            showImportDialog = false
                            launchImages()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("选择图片（可多选）")
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            showImportDialog = false
                            launchArchive()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("选择 CBZ / ZIP 压缩包")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("取消") }
            }
        )
    }

    if (archiveScanning) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text("正在分析压缩包") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 3.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("正在识别压缩包内的漫画分组与页序…")
                }
            },
            confirmButton = { }
        )
    }
    archivePreviewRequest?.let { (uri, scan) ->
        ArchiveGroupPreviewDialog(
            uri = uri,
            initialGroups = scan.groups,
            initialThumbnails = scan.thumbnails,
            onDismiss = { archivePreviewRequest = null },
            onConfirm = { groups ->
                archivePreviewRequest = null
                viewModel.importArchiveGroups(uri, groups)
            }
        )
    }

    if (showTagDialog) {
        AlertDialog(
            onDismissRequest = { showTagDialog = false },
            title = { Text("给选中的书打标签") },
            text = {
                Column {
                    Text(
                        text = "标签会追加到已有标签后面，之后可以在书架搜索框里输入标签来筛书。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = tagText,
                        onValueChange = { tagText = it },
                        label = { Text("标签") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.tagSelected(tagText)
                        showTagDialog = false
                    },
                    enabled = tagText.isNotBlank()
                ) { Text("打标签") }
            },
            dismissButton = {
                TextButton(onClick = { showTagDialog = false }) { Text("取消") }
            }
        )
    }

    if (confirmDeleteSelected) {
        AlertDialog(
            onDismissRequest = { confirmDeleteSelected = false },
            title = { Text("删除 ${selection.size} 本书？") },
            text = {
                Text("会同时删掉这些书的图片文件，回收站里不再保留。这个操作不能撤销。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDeleteSelected = false
                        viewModel.deleteSelected()
                    }
                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteSelected = false }) { Text("取消") }
            }
        )
    }

    if (batchDialogOpen) {
        BatchImportDialog(
            picks = batchPicks,
            scanning = batchScanning,
            onAddFolder = { launchBatchPick() },
            onRemove = { uri -> batchPicks = batchPicks.filterNot { it.uri == uri } },
            onClear = { batchPicks = emptyList() },
            onStart = { uris ->
                if (uris.isNotEmpty()) {
                    batchDialogOpen = false
                    batchPicks = emptyList()
                    batchScanning = false
                    viewModel.importFolders(uris)
                }
            },
            onDismiss = {
                batchDialogOpen = false
                batchScanning = false
            }
        )
    }

    if (showQueue) {
        BatchQueueDialog(
            rows = batchRows,
            onSkip = { viewModel.skipBatch(it) },
            onRetry = { viewModel.retryBatchRow(it) },
            onDismiss = { showQueue = false }
        )
    }

    if (showHistory) {
        LaunchedEffect(Unit) { viewModel.refreshHistory() }
        ImportHistoryDialog(
            rows = historyRows,
            onClear = { viewModel.clearImportHistory() },
            onDismiss = { showHistory = false },
            onExport = { viewModel.exportReport(context) }
        )
    }

    when (val state = importState) {
        is ImportUiState.Running -> {
            AlertDialog(
                onDismissRequest = { },
                title = { Text("正在导入") },
                text = {
                    Column {
                        Text(state.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = if (state.total > 0) {
                                    // v1.5.5：PDF/文件夹逐页渲染，明说"第几页"，避免长任务被误当成卡死
                                    "正在渲染第 ${state.done} / ${state.total} 页"
                                } else {
                                    "正在解析…"
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (state.total > 0) {
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(
                                progress = { state.done.toFloat() / state.total.coerceAtLeast(1) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                },
                confirmButton = { }
            )
        }

        is ImportUiState.Batch -> {
            AlertDialog(
                onDismissRequest = { },
                title = {
                    Text(
                        when {
                            !state.paused -> "正在批量导入"
                            state.done < state.totalPages -> "正在暂停…"
                            else -> "已暂停"
                        }
                    )
                },
                text = {
                    Column {
                        Text(
                            text = "第 ${state.index} / ${state.total} 本",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(state.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(12.dp))
                        if (state.totalPages > 0) {
                            LinearProgressIndicator(
                                progress = { state.done.toFloat() / state.totalPages.coerceAtLeast(1) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "${state.done} / ${state.totalPages} 页",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Text(
                                text = "正在解析…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (state.paused) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = if (state.done < state.totalPages) {
                                    "当前这本导完就停，已导入的书都在书架上。"
                                } else {
                                    "点「继续」接着导入。已导入的书都在书架上，不会丢。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (state.skipped > 0) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "已跳过 ${state.skipped} 本（之前导过）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                confirmButton = {
                    Row {
                        TextButton(
                            onClick = {
                                if (state.paused) viewModel.resumeImport() else viewModel.pauseImport()
                            }
                        ) {
                            Text(if (state.paused) "继续" else "暂停")
                        }
                        TextButton(onClick = { viewModel.cancelImport() }) {
                            Text("取消", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            )
        }

        is ImportUiState.Finished -> {
            val parts = buildList {
                add("成功导入 ${state.imported} 本")
                if (state.skipped > 0) add("跳过 ${state.skipped} 本（已存在）")
                if (state.failed > 0) add("失败 ${state.failed} 本")
            }
            AlertDialog(
                onDismissRequest = { viewModel.dismissImportDialog() },
                title = { Text(if (state.cancelled) "已取消" else "批量导入完成") },
                text = { Text(parts.joinToString("，")) },
                confirmButton = {
                    Row {
                        // 有失败项才给重试入口，否则"重试"按钮点了也没事发生
                        if (state.failed > 0 && state.batchId != null) {
                            TextButton(onClick = { viewModel.retryFailedOf(state) }) {
                                Text("重试失败项")
                            }
                        }
                        TextButton(onClick = { viewModel.dismissImportDialog() }) { Text("好") }
                    }
                }
            )
        }

        is ImportUiState.Failed -> {
            AlertDialog(
                onDismissRequest = { viewModel.dismissImportDialog() },
                title = { Text("导入失败") },
                text = { Text(state.message) },
                confirmButton = {
                    TextButton(onClick = { viewModel.dismissImportDialog() }) { Text("知道了") }
                }
            )
        }

        ImportUiState.Idle -> Unit
    }

    val optionsBook = books.firstOrNull { it.id == optionsBookId }
    if (optionsBook != null) {
        BookOptionsDialog(
            book = optionsBook,
            onDismiss = { optionsBookId = null },
            onRename = { title -> viewModel.renameBook(optionsBook, title) },
            onSaveMeta = { author, tags -> viewModel.updateBookMeta(optionsBook, author, tags) },
            onToggleDirection = { viewModel.toggleDirection(optionsBook) },
            onSetReadMode = { mode -> viewModel.setReadMode(optionsBook, mode) },
            onManagePages = {
                optionsBookId = null
                onManagePages(optionsBook.id)
            },
            onExport = {
                optionsBookId = null
                exportBooks = listOf(optionsBook)
            },
            onSaveToGallery = {
                saveChoiceBookId = optionsBook.id
                optionsBookId = null
            },
            onDelete = {
                viewModel.deleteBook(optionsBook)
                optionsBookId = null
            }
        )
    }

    // 导出流程：格式 → 选目录 → 进度 → 结果
    if (exportBooks.isNotEmpty() && exportFormat == null) {
        ExportFormatDialog(
            title = if (exportBooks.size == 1) exportBooks.first().title else "导出 ${exportBooks.size} 本书",
            hasOriginalPdf = exportBooks.size == 1 && viewModel.hasOriginalPdf(exportBooks.first()),
            onPick = { format ->
                exportFormat = format
                exportTreePicker.launch(null)
            },
            onDismiss = { exportBooks = emptyList() }
        )
    }
    when (val ex = exportState) {
        is ExportState.Running -> ExportProgressDialog(ex.progress) { viewModel.cancelExport() }
        is ExportState.Finished -> ExportResultDialog(ex.results) { viewModel.dismissExport() }
        null -> Unit
    }

    // 保存到相册：先问范围，避免手滑把几百页塞进相册
    val saveBook = books.firstOrNull { it.id == saveChoiceBookId }
    if (saveBook != null) {
        AlertDialog(
            onDismissRequest = { saveChoiceBookId = null },
            title = { Text("保存到相册") },
            text = {
                Text("《${saveBook.title}》共 ${saveBook.pageCount} 页。\n导出到 Pictures/MangaShelf，相册里能直接看。")
            },
            confirmButton = {
                TextButton(onClick = {
                    startSave(saveBook, true)
                    saveChoiceBookId = null
                }) { Text("全部 ${saveBook.pageCount} 页") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { saveChoiceBookId = null }) { Text("取消") }
                    TextButton(onClick = {
                        startSave(saveBook, false)
                        saveChoiceBookId = null
                    }) { Text("只存封面") }
                }
            }
        )
    }

    // 导出进度：不可取消，但显示到第几张，避免用户以为卡死
    val saving = saveState
    if (saving != null) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text("正在保存到相册") },
            text = {
                Column {
                    Text("《${saving.title}》 ${saving.done}/${saving.total}")
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = {
                            if (saving.total == 0) 0f else saving.done.toFloat() / saving.total
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = { }
        )
    }

    // Toast 型提示统一从这里出
    LaunchedEffect(message) {        val text = message ?: return@LaunchedEffect
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        viewModel.clearMessage()
    }

    // 导入前的排序选择
    val pending = pendingSort
    if (pending != null) {
        val isFolder = pending is PendingImport.Folder
        ImportSortDialog(
            isFolder = isFolder,
            initialMode = if (isFolder) {
                ImportSortPrefs.folderMode(context)
            } else {
                ImportSortPrefs.imageMode(context)
            },
            initialAsc = if (isFolder) {
                ImportSortPrefs.folderAsc(context)
            } else {
                ImportSortPrefs.imageAsc(context)
            },
            onConfirm = { mode, asc ->
                when (pending) {
                    is PendingImport.Images -> viewModel.importImages(pending.uris, mode, asc)
                    is PendingImport.Folder -> viewModel.importFolder(pending.uri, mode, asc)
                }
                pendingSort = null
            },
            onDismiss = { pendingSort = null }
        )
    }

    if (showImportSortSettings) {
        ImportSortSettingsDialog(onDismiss = { showImportSortSettings = false })
    }

    val pageOrderBook = books.firstOrNull { it.id == pageOrderBookId }
    if (pageOrderBook != null) {
        PageOrderDialog(
            book = pageOrderBook,
            onDismiss = { pageOrderBookId = null },
            onApply = { mode, asc ->
                viewModel.reorderPages(pageOrderBook, mode, asc)
                Toast.makeText(context, "已按「${mode.label}」重排 ${pageOrderBook.pageCount} 页", Toast.LENGTH_SHORT).show()
                pageOrderBookId = null
            }
        )
    }
}

@Composable
private fun EmptyShelf(
    onPickFolder: () -> Unit,
    onPickPdf: () -> Unit,
    onPickImages: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(text = "📚", fontSize = 64.sp)
        Spacer(Modifier.height(16.dp))
        Text(
            text = "书架还是空的",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "把一个 PDF、一批图片，或者一整个文件夹导进来，\n就能像翻书一样看。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onPickFolder, modifier = Modifier.fillMaxWidth()) {
            Text("导入文件夹")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onPickPdf, modifier = Modifier.fillMaxWidth()) {
            Text("导入 PDF")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onPickImages, modifier = Modifier.fillMaxWidth()) {
            Text("导入图片")
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "文件夹会按文件名顺序排成一本书（2.png → 10.png），\n子文件夹按名字顺序接在后面。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * 书架顶部的「继续阅读」卡片：接着上次那一本、那一页往下看。
 *
 * 只在"最近读过且没读完"时出现；搜索时不出现（那时用户在找别的书）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContinueReadingCard(
    book: Book,
    coverPath: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surface)
            .combinedClickable(onClick = onClick, onLongClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(54.dp)
                .aspectRatio(0.72f)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            AsyncImage(
                model = if (coverPath.isNotEmpty()) File(coverPath) else null,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                error = ColorPainter(MaterialTheme.colorScheme.surfaceVariant)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "继续阅读",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = book.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "第 ${book.lastPage + 1} / ${book.pageCount} 页",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = book.progressFraction,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(CircleShape),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BookCard(
    book: Book,
    coverPath: String,
    showCover: Boolean,
    /** 封面宽高比。瀑布流里按书取不同比例，让相邻两列错落开 */
    coverRatio: Float = 0.72f,
    /** v1.5.6 多选：选中时描边 + 右上角打勾 */
    selected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surface)
            .then(
                if (selected) {
                    Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp))
                } else {
                    Modifier
                }
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(coverRatio)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            AsyncImage(
                model = if (showCover) File(coverPath) else null,
                contentDescription = book.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                // 封面文件被清掉（比如用户清了 App 存储）时给个纯色块，别闪白也别崩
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
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(ComicScrim)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "读到 ${book.lastPage + 1} 页",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = book.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "共 ${book.pageCount} 页 · ${if (book.rtl) "右→左" else "左→右"}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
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

/** v1.5.6：书架多选后的批量操作栏（底部悬浮） */
@Composable
private fun BatchActionBar(
    count: Int,
    total: Int,
    onSelectAll: () -> Unit,
    onSave: () -> Unit,
    onTag: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 6.dp,
        shadowElevation = 6.dp
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "已选 $count / $total 本",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onSelectAll) { Text("全选") }
                TextButton(onClick = onCancel) { Text("取消") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onSave, enabled = count > 0) { Text("存封面") }
                TextButton(onClick = onTag, enabled = count > 0) { Text("打标签") }
                TextButton(onClick = onExport, enabled = count > 0) { Text("导出") }
                TextButton(onClick = onDelete, enabled = count > 0) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

private fun formatBookDate(at: Long): String =
    java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(at))

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BookRow(
    book: Book,
    coverPath: String,
    showCover: Boolean,
    selected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface)
            .then(
                if (selected) {
                    Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp))
                } else {
                    Modifier
                }
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(56.dp)
                .height(78.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            AsyncImage(
                model = if (showCover) File(coverPath) else null,
                contentDescription = book.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                error = ColorPainter(MaterialTheme.colorScheme.surfaceVariant)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = book.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = buildString {
                    append("${book.pageCount} 页")
                    if (book.lastPage > 0) append(" · 读到第 ${book.lastPage + 1} 页")
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (book.pageCount > 1 && book.lastPage > 0) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { book.progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                )
            }
        }
    }
}

@Composable
private fun BookOptionsDialog(
    book: Book,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit,
    onSaveMeta: (String, String) -> Unit,
    onToggleDirection: () -> Unit,
    onSetReadMode: (String) -> Unit,
    onManagePages: () -> Unit,
    onExport: () -> Unit,
    onSaveToGallery: () -> Unit,
    onDelete: () -> Unit
) {
    var title by remember(book.id) { mutableStateOf(book.title) }
    var author by remember(book.id) { mutableStateOf(book.author) }
    var tags by remember(book.id) { mutableStateOf(book.tags) }
    var confirmingDelete by remember(book.id) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("漫画设置") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("书名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                // v1.5.5：作者 / 标签，书架顶部搜索会一起匹配
                OutlinedTextField(
                    value = author,
                    onValueChange = { author = it },
                    label = { Text("作者（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = tags,
                    onValueChange = { tags = it },
                    label = { Text("标签（可选）") },
                    singleLine = true,
                    supportingText = { Text("多个标签用逗号或空格分隔，搜索时按包含匹配") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "当前阅读方向：${if (book.rtl) "从右往左（日漫）" else "从左往右（国漫/美漫）"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = onToggleDirection) {
                    Text(if (book.rtl) "改为从左往右" else "改为从右往左")
                }
                Spacer(Modifier.height(10.dp))
                // v1.5.5 需求三：阅读模式三选一（按书保存）
                Text(
                    text = "阅读模式",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "HORIZONTAL" to "左右翻页",
                        "VERTICAL" to "上下滚动",
                        "DOUBLE" to "双页并排"
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = book.readMode == mode,
                            onClick = { onSetReadMode(mode) },
                            label = {
                                Text(label, style = MaterialTheme.typography.labelMedium)
                            }
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Text(
                    text = "${book.pageCount} 页 · ${book.sourceType} · 导入于 ${formatBookDate(book.createdAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "页序：${PageSortMode.fromStorage(book.sortMode).label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = onManagePages) {
                    Text("页面管理（排序 / 删除 / 封面）")
                }
                TextButton(onClick = onExport) {
                    Text("导出（PDF / 压缩包 / 长图）")
                }
                TextButton(onClick = onSaveToGallery) {
                    Text("保存到相册")
                }
                TextButton(onClick = {
                    // 二次确认：第一次点只是变成「确认删除」，避免手滑
                    if (!confirmingDelete) confirmingDelete = true else onDelete()
                }) {
                    Text(
                        text = if (confirmingDelete) "再点一次确认删除（图片一起删）" else "从书架删除",
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val newTitle = title.trim()
                    onRename(newTitle.ifBlank { book.title })
                    onSaveMeta(author.trim(), tags.trim())
                    onDismiss()
                }
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun PageOrderDialog(
    book: Book,
    onDismiss: () -> Unit,
    onApply: (PageSortMode, Boolean) -> Unit
) {
    val current = PageSortMode.fromStorage(book.sortMode)
    var mode by remember(book.id) { mutableStateOf(current) }
    var asc by remember(book.id) { mutableStateOf(book.sortAsc) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("页面顺序") },
        text = {
            Column {
                Text(
                    "这本书的 ${book.pageCount} 页按什么排？只改顺序，不重命名文件。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                PageSortMode.entries.forEach { m ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                mode = m
                                asc = m.defaultAsc
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = mode == m, onClick = {
                            mode = m
                            asc = m.defaultAsc
                        })
                        Column {
                            Text(m.label)
                            Text(
                                m.hint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(if (asc) "正序（小 → 大）" else "倒序（大 → 小）")
                    Switch(
                        checked = asc,
                        onCheckedChange = { asc = it },
                        enabled = mode != PageSortMode.FIXED
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onApply(mode, asc) }) { Text("应用") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun SafeModeBanner(modifier: Modifier = Modifier, onExport: () -> Unit) {    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "安全模式：封面已关闭、图片缓存已清理",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onExport) {
            Text("导出诊断包", color = MaterialTheme.colorScheme.primary)
        }
    }
}

/**
 * 上次导入被打断后的提示条。
 *
 * 只陈述事实（差几本、哪几本）并给两个出口，不做自动重试：
 * 自动重试会在用户不知情的情况下占用前台服务和存储，反而更吓人。
 */
@Composable
private fun InterruptedBanner(
    modifier: Modifier = Modifier,
    info: InterruptedBatch,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 3.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                text = "上次有 ${info.count} 本没导完",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (info.titles.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = info.titles.joinToString("、") +
                        if (info.count > info.titles.size) " 等" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onRetry) { Text("重试") }
                TextButton(onClick = onDismiss) { Text("跳过") }
            }
        }
    }
}

/** 等用户选排序规则的待导入项（选完文件、还没开始导） */
private sealed interface PendingImport {
    data class Images(val uris: List<Uri>) : PendingImport
    data class Folder(val uri: Uri) : PendingImport
}

/**
 * 导入前的排序选择。
 *
 * 默认值取「上次用的规则」，用户改一次只影响这一次；要改长期默认请去菜单里的
 * 「导入排序设置」——分开是刻意的，免得一次例外把习惯改掉。
 */
@Composable
private fun ImportSortDialog(
    isFolder: Boolean,
    initialMode: PageSortMode,
    initialAsc: Boolean,
    onConfirm: (PageSortMode, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var mode by remember { mutableStateOf(initialMode) }
    var asc by remember { mutableStateOf(initialAsc) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isFolder) "文件夹排序" else "图片排序") },
        text = {
            Column {
                Text(
                    text = "按什么顺序排页。之后也能在书的菜单里改。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                ImportSortPrefs.choices.forEach { choice ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { mode = choice }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = mode == choice, onClick = { mode = choice })
                        Column(modifier = Modifier.padding(start = 2.dp)) {
                            Text(choice.label, style = MaterialTheme.typography.titleSmall)
                            Text(
                                choice.hint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = asc, onCheckedChange = { asc = it })
                    Text(
                        text = if (asc) "升序" else "降序",
                        modifier = Modifier.padding(start = 10.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(mode, asc) }) { Text("开始导入") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/**
 * 导入默认排序设置：文件夹和图片分开配，互不影响。
 */
@Composable
private fun ImportSortSettingsDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导入排序设置") },
        text = {
            Column {
                Text(
                    text = "下次导入时默认用这套规则，导入前还能临时改。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                ImportSortSection(
                    label = "文件夹",
                    initialMode = ImportSortPrefs.folderMode(context),
                    initialAsc = ImportSortPrefs.folderAsc(context),
                    onChange = { mode, asc -> ImportSortPrefs.saveFolder(context, mode, asc) }
                )
                HorizontalDivider(Modifier.padding(vertical = 10.dp))
                ImportSortSection(
                    label = "图片",
                    initialMode = ImportSortPrefs.imageMode(context),
                    initialAsc = ImportSortPrefs.imageAsc(context),
                    onChange = { mode, asc -> ImportSortPrefs.saveImage(context, mode, asc) }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        }
    )
}

@Composable
private fun ImportSortSection(
    label: String,
    initialMode: PageSortMode,
    initialAsc: Boolean,
    onChange: (PageSortMode, Boolean) -> Unit
) {
    var mode by remember { mutableStateOf(initialMode) }
    var asc by remember { mutableStateOf(initialAsc) }

    Column {
        Text(label, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ImportSortPrefs.choices.forEach { choice ->
                FilterChip(
                    selected = mode == choice,
                    onClick = {
                        mode = choice
                        onChange(choice, asc)
                    },
                    label = { Text(choice.label) }
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (asc) "升序" else "降序",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(end = 8.dp)
            )
            Switch(
                checked = asc,
                onCheckedChange = {
                    asc = it
                    onChange(mode, it)
                }
            )
        }
    }
}
