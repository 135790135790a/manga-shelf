package com.mangashelf.reader.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.luminance
import com.mangashelf.reader.data.SplashPrefs
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mangashelf.reader.data.CoverPrefs
import com.mangashelf.reader.data.CoverQuality
import com.mangashelf.reader.data.EyeCarePrefs
import com.mangashelf.reader.data.EyeLevel
import com.mangashelf.reader.data.EyePolicy
import com.mangashelf.reader.data.EyeScope
import com.mangashelf.reader.data.ImportSortPrefs
import com.mangashelf.reader.data.PageSortMode
import com.mangashelf.reader.data.SearchHistory
import com.mangashelf.reader.data.AppDatabase
import com.mangashelf.reader.data.StorageStats
import com.mangashelf.reader.data.WallpaperTarget
import com.mangashelf.reader.ui.theme.ThemeMode
import kotlinx.coroutines.launch

/**
 * 统一设置页（v1.5.8）。
 *
 * 之前这些开关分散在书架顶栏的 10 个文字按钮里，屏幕一窄就挤成「…」，
 * 用户根本看不到护眼、封面质量这些入口。这里按「外观 / 阅读 / 导入 / 搜索 / 数据 / 关于」
 * 分组收拢，每行右侧直接显示当前值。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    themeMode: ThemeMode,
    onThemeChange: (ThemeMode) -> Unit,
    pinOrder: Boolean,
    onPinOrderChange: (Boolean) -> Unit,
    displayMode: ShelfDisplayMode,
    onDisplayModeChange: (ShelfDisplayMode) -> Unit,
    onBack: () -> Unit,
    onBackupNow: () -> Unit,
    onRestoreLocal: () -> Unit,
    onExportZip: () -> Unit,
    onImportZip: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenManage: () -> Unit,
) {
    val context = LocalContext.current

    // v1.5.8：设置项一律 runCatching 兜底。SharedPreferences 本身几乎不抛，
    // 但只要有人手动改过 prefs 或跨版本降级安装，类型对不上就是一次冷启动崩溃，
    // 一个设置页不值得把整个 App 带走。
    var layout by remember {
        mutableStateOf(runCatching { ShelfLayoutPrefs.load(context) }.getOrDefault(ShelfLayout.GRID))
    }
    var coverQuality by remember {
        mutableStateOf(runCatching { CoverPrefs.load(context) }.getOrDefault(CoverQuality.THUMB))
    }
    var sensitivity by remember {
        mutableStateOf(
            runCatching { PagePrefs.sensitivity(context) }.getOrDefault(PageSensitivity.MEDIUM)
        )
    }
    var volumeKeys by remember {
        mutableStateOf(runCatching { PagePrefs.volumeKeys(context) }.getOrDefault(true))
    }
    var longPressTurn by remember {
        mutableStateOf(runCatching { PagePrefs.longPressTurn(context) }.getOrDefault(false))
    }
    var keepScreenOn by remember {
        mutableStateOf(runCatching { PagePrefs.keepScreenOn(context) }.getOrDefault(true))
    }
    var folderMode by remember {
        mutableStateOf(
            runCatching { ImportSortPrefs.folderMode(context) }.getOrDefault(PageSortMode.NATURAL)
        )
    }
    var folderAsc by remember {
        mutableStateOf(runCatching { ImportSortPrefs.folderAsc(context) }.getOrDefault(true))
    }
    var imageMode by remember {
        mutableStateOf(
            runCatching { ImportSortPrefs.imageMode(context) }.getOrDefault(PageSortMode.NATURAL)
        )
    }
    var imageAsc by remember {
        mutableStateOf(runCatching { ImportSortPrefs.imageAsc(context) }.getOrDefault(true))
    }
    var eyeHome by remember {
        mutableStateOf(
            runCatching { EyeCarePrefs.load(context, EyeScope.HOME) }.getOrDefault(EyeCarePrefs.State())
        )
    }
    var eyeReader by remember {
        mutableStateOf(
            runCatching { EyeCarePrefs.load(context, EyeScope.READER) }.getOrDefault(EyeCarePrefs.State())
        )
    }
    var searchCount by remember {
        mutableStateOf(runCatching { SearchHistory.load(context).size }.getOrDefault(0))
    }
    var lastBackup by remember { mutableStateOf(runCatching { AutoBackupProxy.lastName(context) }.getOrNull().orEmpty()) }
    var showDataStatus by remember { mutableStateOf(false) }

    // v1.5.9 追加：开场界面时长 + 预览
    var splashMs by remember { mutableStateOf(runCatching { SplashPrefs.load(context) }.getOrDefault(SplashPrefs.DEFAULT_MS)) }
    var splashPreview by remember { mutableStateOf(false) }

    // v1.5.9：存储占比。统计放 IO 线程，进页面先扫一次，之后可手动刷新。
    // v1.5.9 追加：带上全部书才能按漫画统计；结果有 5 分钟缓存，刷新走 force。
    var storageSample by remember { mutableStateOf<StorageStats.Sample?>(null) }
    var storageLoading by remember { mutableStateOf(false) }
    var storageBooks by remember { mutableStateOf<StorageStats.Sample?>(null) }
    var storageFocusBook by remember { mutableStateOf<Long?>(null) }
    val storageScope = rememberCoroutineScope()
    val refreshStorage: () -> Unit = {
        if (!storageLoading) {
            storageLoading = true
            storageScope.launch {
                storageSample = runCatching {
                    val books = AppDatabase.get(context).bookDao().allBooks()
                    StorageStats.collect(context, books, force = true)
                }.getOrNull()
                storageLoading = false
            }
        }
    }
    LaunchedEffect(Unit) { refreshStorage() }

    storageBooks?.let { sample ->
        StorageBooksScreen(
            initial = sample,
            focusBookId = storageFocusBook,
            onBack = {
                storageBooks = null
                storageFocusBook = null
                refreshStorage()
            }
        )
        return
    }

    var dialog by remember { mutableStateOf(SettingsDialog.NONE) }
    var confirmReset by remember { mutableStateOf(false) }

    val versionName = remember(context) {
        runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()
    }

    Box(Modifier.fillMaxSize()) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("设置") },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Text("返回", color = MaterialTheme.colorScheme.onBackground)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // ---------- 外观与显示 ----------
            item { GroupHeader("外观与显示") }
            item {
                SettingsRow("主题", themeMode.label) { dialog = SettingsDialog.THEME }
            }
            item {
                SettingsRow("书架视图", layout.label) { dialog = SettingsDialog.LAYOUT }
            }
            item {
                SettingsRow("书架展示模式", displayMode.label) {
                    dialog = SettingsDialog.DISPLAY_MODE
                }
            }
            item {
                // 开关的修改立即写入 ViewModel 与 SharedPreferences，没有「保存」按钮，也没有延迟生效。
                SwitchRow(
                    title = "固定漫画排序",
                    subtitle = if (pinOrder) "已开启 · 立即生效：阅读后不移动位置，固定当前顺序"
                    else "已关闭 · 立即生效：最近阅读的漫画会置顶",
                    checked = pinOrder,
                    onChange = onPinOrderChange
                )
            }
            item {
                Text(
                    text = "开启：立即锁定当前书架顺序，进入详情/阅读再返回，被读的书不置顶；" +
                        "关闭：立即恢复「最近阅读」置顶。两种选择都会保存到下次启动。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 6.dp)
                )
            }
            item {
                SettingsRow("封面质量", coverQuality.label) { dialog = SettingsDialog.COVER }
            }

            // ---------- 启动与开场 ----------
            item { GroupHeader("启动与开场") }
            item {
                SettingsRow("开场界面时长", SplashPrefs.label(splashMs)) { dialog = SettingsDialog.SPLASH }
            }
            item {
                SettingsRow("重新查看开场", "不重启应用，预览启动画面") { splashPreview = true }
            }

            // ---------- 阅读与手势 ----------
            item { GroupHeader("阅读与手势") }
            item {
                SettingsRow("翻页灵敏度", sensitivity.label) { dialog = SettingsDialog.SENSITIVITY }
            }
            item {
                SwitchRow("音量键翻页", "音量+上一页、音量-下一页", volumeKeys) {
                    volumeKeys = it
                    PagePrefs.setVolumeKeys(context, it)
                }
            }
            item {
                SwitchRow("长按连翻", "按住屏幕边缘连续翻页", longPressTurn) {
                    longPressTurn = it
                    PagePrefs.setLongPressTurn(context, it)
                }
            }
            item {
                SwitchRow("阅读时保持常亮", "进入阅读页后屏幕不自动熄灭", keepScreenOn) {
                    keepScreenOn = it
                    PagePrefs.setKeepScreenOn(context, it)
                }
            }
            item {
                SettingsRow("护眼 · 书架", eyeHome.summary()) { dialog = SettingsDialog.EYE_HOME }
            }
            item {
                SettingsRow("护眼 · 阅读器", eyeReader.summary()) { dialog = SettingsDialog.EYE_READER }
            }

            // ---------- 导入 ----------
            item { GroupHeader("导入") }
            item {
                SettingsRow(
                    "文件夹默认排序",
                    folderMode.label + if (folderAsc) " · 正序" else " · 倒序"
                ) { dialog = SettingsDialog.IMPORT_FOLDER }
            }
            item {
                SettingsRow(
                    "图片默认排序",
                    imageMode.label + if (imageAsc) " · 正序" else " · 倒序"
                ) { dialog = SettingsDialog.IMPORT_IMAGE }
            }
            item { SettingsRow("批次队列", "查看正在导入与已完成的批次") { onOpenQueue() } }
            item { SettingsRow("导入历史", "每次导入的页数、失败数与耗时") { onOpenHistory() } }

            // ---------- 搜索 ----------
            item { GroupHeader("搜索") }
            item {
                SettingsRow("搜索历史", if (searchCount == 0) "暂无记录" else "$searchCount 条") {
                    SearchHistory.clear(context)
                    searchCount = 0
                }
            }

            // ---------- 数据与备份 ----------
            item { GroupHeader("数据与备份") }
            item { SettingsRow("漫画管理", "拖动调整书架顺序，同时作用于列表与翻页模式") { onOpenManage() } }
            item {
                SettingsRow("立即备份数据库", if (lastBackup.isEmpty()) "还没有备份" else "最近：$lastBackup") {
                    onBackupNow()
                    lastBackup = runCatching { AutoBackupProxy.lastName(context) }.getOrNull().orEmpty()
                }
            }
            item { SettingsRow("从最近备份恢复", "只恢复数据库，不含图片") { onRestoreLocal() } }
            item { SettingsRow("导出完整备份", "数据库 + 全部图片，zip 存到所选目录") { onExportZip() } }
            item { SettingsRow("从完整备份恢复", "选择之前导出的 zip") { onImportZip() } }
            // v1.6.4：数据状态（图片工作栏占用、数据库大小、自动快照份数）
            item { SettingsRow("数据状态", "图片工作栏 · 数据库 · 自动快照") { showDataStatus = true } }

            // ---------- 壁纸（v1.6.5）----------
            item { GroupHeader("壁纸") }
            item {
                var powerSave by remember { mutableStateOf(WallpaperTarget.powerSave(context)) }
                SwitchRow(
                    title = "省电模式（系统静态壁纸）",
                    subtitle = "开启后静态图交给系统壁纸，最省电但无视差；动图仍走内置壁纸服务",
                    checked = powerSave,
                    onChange = {
                        powerSave = it
                        WallpaperTarget.setPowerSave(context, it)
                    }
                )
            }
            item {
                val target = remember { WallpaperTarget.current(context) }
                SettingsRow(
                    "当前壁纸",
                    if (target == null) "还没有设置过壁纸"
                    else "${target.kind.label} · ${if (target.parallax) "视差开" else "视差关"} · " +
                        "缩放 ${"%.2f".format(target.transform.scale)}×"
                ) { /* 只读展示 */ }
            }

            // ---------- 存储空间（v1.5.9）----------
            item { GroupHeader("存储空间") }
            item {
                StoragePieSection(
                    sample = storageSample,
                    loading = storageLoading,
                    onRefresh = refreshStorage,
                    onOpenBooks = { bookId ->
                        storageSample?.let { s ->
                            storageFocusBook = bookId
                            storageBooks = s
                        }
                    },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
            }

            // ---------- 权限（v1.6.0）----------
            item { GroupHeader("权限") }
            item { PermissionSection() }

            // ---------- 关于 ----------
            item { GroupHeader("关于") }
            item { SettingsRow("版本", "v$versionName（versionCode 22）") {} }
            item {
                SettingsRow("版本更新记录", "查看本机各版本首次运行的记录与更新内容") {
                    dialog = SettingsDialog.VERSION_HISTORY
                }
            }
            item { SettingsRow("数据库", "Room v9 · 无云端同步 · 不联网") {} }
            // v1.6.3：常驻诊断入口。无 adb 设备时靠它把「为什么不动」的证据取出来
            item {
                SettingsRow("图片诊断", "只读：列出每张图的文件头、格式、帧数与缩略图状态") {
                    onOpenDiagnostics()
                }
            }
            item {
                SettingsRow("恢复默认设置", "主题、视图、展示模式、护眼、手势、排序全部复位") {
                    confirmReset = true
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    // ---------------- 各类选择对话框 ----------------
    if (showDataStatus) {
        DataStatusDialog(onDismiss = { showDataStatus = false })
    }
    when (dialog) {
        SettingsDialog.THEME -> ChoiceDialog(
            title = "主题",
            options = ThemeMode.entries.map { it to it.label },
            current = themeMode
        ) {
            onThemeChange(it)
            dialog = SettingsDialog.NONE
        }

        SettingsDialog.LAYOUT -> ChoiceDialog(
            title = "书架视图",
            options = ShelfLayout.entries.map { it to it.label },
            current = layout
        ) {
            layout = it
            ShelfLayoutPrefs.save(context, it)
            dialog = SettingsDialog.NONE
        }

        SettingsDialog.COVER -> ChoiceDialog(
            title = "封面质量",
            options = CoverQuality.entries.map { it to it.label },
            current = coverQuality
        ) {
            coverQuality = it
            CoverPrefs.save(context, it)
            dialog = SettingsDialog.NONE
        }

        SettingsDialog.DISPLAY_MODE -> ChoiceDialog(
            title = "书架展示模式",
            options = ShelfDisplayMode.entries.map { it to it.label },
            current = displayMode,
            descriptions = ShelfDisplayMode.entries.associateWith { it.description }
        ) {
            onDisplayModeChange(it)
            dialog = SettingsDialog.NONE
        }

        SettingsDialog.SPLASH -> ChoiceDialog(
            title = "开场界面时长",
            options = SplashPrefs.OPTIONS.map { it to SplashPrefs.label(it) },
            current = splashMs
        ) {
            splashMs = it
            SplashPrefs.save(context, it)
            dialog = SettingsDialog.NONE
        }

        SettingsDialog.SENSITIVITY -> ChoiceDialog(
            title = "翻页灵敏度",
            options = PageSensitivity.entries.map { it to it.label },
            current = sensitivity
        ) {
            sensitivity = it
            PagePrefs.setSensitivity(context, it)
            dialog = SettingsDialog.NONE
        }

        SettingsDialog.IMPORT_FOLDER -> SortDialog(
            title = "文件夹默认排序",
            mode = folderMode,
            asc = folderAsc
        ) { m, a ->
            folderMode = m
            folderAsc = a
            ImportSortPrefs.saveFolder(context, m, a)
            dialog = SettingsDialog.NONE
        }

        SettingsDialog.IMPORT_IMAGE -> SortDialog(
            title = "图片默认排序",
            mode = imageMode,
            asc = imageAsc
        ) { m, a ->
            imageMode = m
            imageAsc = a
            ImportSortPrefs.saveImage(context, m, a)
            dialog = SettingsDialog.NONE
        }

        SettingsDialog.EYE_HOME -> EyeDialog(
            title = "护眼 · 书架",
            state = eyeHome
        ) {
            eyeHome = it
            EyeCarePrefs.save(context, EyeScope.HOME, it)
            dialog = SettingsDialog.NONE
        }

        SettingsDialog.EYE_READER -> EyeDialog(
            title = "护眼 · 阅读器",
            state = eyeReader
        ) {
            eyeReader = it
            EyeCarePrefs.save(context, EyeScope.READER, it)
            dialog = SettingsDialog.NONE
        }

        SettingsDialog.VERSION_HISTORY -> VersionHistoryDialog(
            onDismiss = { dialog = SettingsDialog.NONE }
        )

        SettingsDialog.NONE -> Unit
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("恢复默认设置") },
            text = { Text("主题、书架视图、展示模式、封面质量、固定排序、手势、阅读常亮、导入排序、护眼、搜索历史都会复位。图书与阅读进度不受影响。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    onThemeChange(ThemeMode.SYSTEM)
                    onPinOrderChange(true)
                    onDisplayModeChange(ShelfDisplayMode.LIST)
                    ShelfLayoutPrefs.save(context, ShelfLayout.GRID)
                    CoverPrefs.save(context, CoverQuality.THUMB)
                    PagePrefs.setSensitivity(context, PageSensitivity.MEDIUM)
                    PagePrefs.setVolumeKeys(context, true)
                    PagePrefs.setLongPressTurn(context, false)
                    PagePrefs.setKeepScreenOn(context, true)
                    ImportSortPrefs.saveFolder(context, PageSortMode.NATURAL, true)
                    ImportSortPrefs.saveImage(context, PageSortMode.NATURAL, true)
                    EyeCarePrefs.resetAll(context)
                    SearchHistory.clear(context)
                    layout = ShelfLayout.GRID
                    coverQuality = CoverQuality.THUMB
                    sensitivity = PageSensitivity.MEDIUM
                    volumeKeys = true
                    longPressTurn = false
                    keepScreenOn = true
                    folderMode = PageSortMode.NATURAL
                    folderAsc = true
                    imageMode = PageSortMode.NATURAL
                    imageAsc = true
                    eyeHome = EyeCarePrefs.load(context, EyeScope.HOME)
                    eyeReader = EyeCarePrefs.load(context, EyeScope.READER)
                    searchCount = 0
                    dialog = SettingsDialog.NONE
                }) { Text("恢复") }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text("取消") }
            }
        )
    }

    // v1.5.9 追加：开场预览（覆盖整页，点「关闭」返回设置）
    if (splashPreview) {
        SplashOverlay(
            durationMs = 0,
            night = MaterialTheme.colorScheme.background.luminance() < 0.5f,
            preview = true,
            onFinish = { splashPreview = false }
        )
    }
    }
}

/** 设置页内部用到的对话框枚举 */
private enum class SettingsDialog {
    NONE, THEME, LAYOUT, COVER, DISPLAY_MODE, SPLASH, SENSITIVITY, IMPORT_FOLDER, IMPORT_IMAGE, EYE_HOME, EYE_READER,
    VERSION_HISTORY
}

/** 因为 AutoBackup 的 list() 在 data 包，这里包一层只是为了「最近一次备份」的展示。 */
private object AutoBackupProxy {
    fun lastName(context: android.content.Context): String =
        com.mangashelf.reader.data.AutoBackup.list(context).firstOrNull()?.name.orEmpty()
}

@Composable
private fun GroupHeader(title: String) {
    Column {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 20.dp, top = 18.dp, bottom = 6.dp)
        )
    }
}

@Composable
private fun SettingsRow(title: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (value.isNotEmpty()) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    current: T,
    descriptions: Map<T, String> = emptyMap(),
    onPick: (T) -> Unit,
) {
    AlertDialog(
        onDismissRequest = { onPick(current) },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                options.forEach { (value, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(value) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = value == current, onClick = { onPick(value) })
                        Column(Modifier.weight(1f)) {
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                            descriptions[value]?.let { description ->
                                Text(
                                    text = description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(current) }) { Text("关闭") }
        }
    )
}

@Composable
private fun SortDialog(
    title: String,
    mode: PageSortMode,
    asc: Boolean,
    onApply: (PageSortMode, Boolean) -> Unit,
) {
    var m by remember { mutableStateOf(mode) }
    var a by remember { mutableStateOf(asc) }
    AlertDialog(
        onDismissRequest = { onApply(mode, asc) },
        title = { Text(title) },
        text = {
            Column {
                PageSortMode.entries.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { m = option }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = m == option, onClick = { m = option })
                        Text(option.label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { a = true }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = a, onClick = { a = true })
                    Text("正序（小在前）", style = MaterialTheme.typography.bodyLarge)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { a = false }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = !a, onClick = { a = false })
                    Text("倒序（大在前）", style = MaterialTheme.typography.bodyLarge)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onApply(m, a) }) { Text("应用") }
        },
        dismissButton = {
            TextButton(onClick = { onApply(mode, asc) }) { Text("取消") }
        }
    )
}

@Composable
private fun EyeDialog(
    title: String,
    state: EyeCarePrefs.State,
    onApply: (EyeCarePrefs.State) -> Unit,
) {
    var enabled by remember { mutableStateOf(state.enabled) }
    var level by remember { mutableStateOf(state.level) }
    var policy by remember { mutableStateOf(state.policy) }
    AlertDialog(
        onDismissRequest = { onApply(state) },
        title = { Text(title) },
        text = {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { enabled = !enabled }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("开启护眼", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text("色温", style = MaterialTheme.typography.labelMedium)
                EyeLevel.entries.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { level = option }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = level == option, onClick = { level = option })
                        Text(option.label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text("生效方式", style = MaterialTheme.typography.labelMedium)
                EyePolicy.entries.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { policy = option }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = policy == option, onClick = { policy = option })
                        Text(
                            text = if (option == EyePolicy.TIMED) {
                                "${option.label}（${state.fromHour}:00 – ${state.toHour}:00）"
                            } else {
                                option.label
                            },
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onApply(state.copy(enabled = enabled, level = level, policy = policy))
            }) { Text("应用") }
        },
        dismissButton = {
            TextButton(onClick = { onApply(state) }) { Text("取消") }
        }
    )
}
