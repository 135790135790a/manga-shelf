## v1.6.9 — 2027-01-01

> 本轮相对 v1.6.8（versionCode 30）包含分批导入的多选与后台导入、版本更新记录及导入稳定性，并增补五项修复：完整备份/恢复进度与后台、漫画管理拖拽排序、CBZ/ZIP 分组导入、备份 ZLIB 修复与完整性校验、稳定性兜底；versionCode 31。未新增第三方依赖，数据库版本升至 11。

### 新增

- 「分批导入」待导入列表支持长按进入多选：多选状态单击切换勾选，顶部显示已选数量，提供全选、取消全选、退出多选和“批量导入（N 项）”；普通单击/移除/添加文件夹等原操作保留，返回键先退出多选。选择状态用 `Set<String>`（URI 字符串），列表沿用 `LazyColumn`，全选/反选/清理为 O(n)，适配 100+ 项。
- 设置 → 关于 → **「版本更新记录」**：本机每次首次运行一个新版本记录一次（versionName / versionCode / 更新时间 / 更新说明）；说明优先取内置版本说明，缺省使用明确的缺省文案；新到旧排序、空态、再次启动不重复、重装后按首次安装标记；纯本地 `SharedPreferences`，读写/解析失败只记录日志不阻断启动。首次安装、升级安装、同版本重复启动、降级重装均有单独判定注释。

### 优化

- 后台导入提速与保命：新增 `PageRenderQueue` 有界并发（`MAX_PARALLEL_PAGES = 2`，每路 `Dispatchers.IO`），按索引领取页面、进度加锁后上报、完成后按原顺序以 `out.size` 顺延重命名连续页码；坏页和单张 OOM 跳过不影响其余页，取消时删除自己的临时文件。`FolderImporter.materialize()` 与 `ImageImporter.import()` 均切到并发队列，输出结果与原串行一致。
- `ImportForegroundService` 增加带 6 小时超时的 `PARTIAL_WAKE_LOCK`（暂停/完成/取消/失败/服务销毁时释放）及进度通知 `setProgress`；保留现有前台服务与暂停/继续动作。Manifest 新增普通权限 `WAKE_LOCK`。
- 首次进入导入时在 Android 13+ 请求一次 `POST_NOTIFICATIONS`；拒绝时 Toast 说明“导入会继续，但状态栏看不到进度”，不影响流程也不反复打扰。
- 后台根因（静态定位）：旧导入链路逐页串行、每页多次 SAF 读取+解码+JPEG 压缩；前台服务只挂通知、没有唤醒锁。息屏后 CPU 可休眠/进入 Doze，协程会被暂停或拖慢——**该机制归因标“疑似”**（本机无 Android 设备，未做真机前后对比）；已用并发、唤醒锁、进度通知缓解并给出验证清单。

### 修复

- 中断恢复只取第一批的问题：`InterruptedBatch.batchIds` 记录全部批次，`retryInterrupted()` 按批次恢复所有 PENDING/RUNNING 任务，并改为 `deep=true` 重试文件夹书；累计计数、结束后 `finishBatch` 落库。
- 单批重试与“重试失败项”的计数原先只看本次子集：改为在旧计数上累加并 `finishBatch` 落库；重试任务的 `QueueItem` 补 `uri` 与 `deep=true`，文件夹书不会再因浅扫描失败。
- 重试开始后 `importJob` 未挂载导致 `isBusy()` 看不到任务、连点可能并发导入：改为 `importJob = viewModelScope.launch`。
- 取消导入：`CancellationException` 用 `NonCancellable` 清理当前任务临时目录并把当前任务标为 CANCELLED（已入库的保留为 DONE）；第一页前取消时外层捕获并回到 Idle；修复 `runBatch` 的 `activeTaskId` 归属。
- 多批全部成功时此前不会释放前台服务/通知；`runBatches` 与单批（`keepService=false`）现在用 `finally` 释放暂停标记并停止服务。启动失败也释放唤醒锁并清掉失效的 service 实例。
- 导入开始/重试/中断恢复前统一清 `paused` 状态，避免上一次暂停状态让下一次导入一启动就停。
- `verify-release.ps1` 白名单补上 v1.6.5 起就有却漏列的 `SET_WALLPAPER`，以及本版新增的 `WAKE_LOCK`，脚本重新可用。

### 构建

- `:app:lintRelease --offline` BUILD SUCCESSFUL（11m 19s）；`:app:assembleRelease :app:compileDebugUnitTestKotlin --offline` BUILD SUCCESSFUL（9m 47s，含 `lintVitalRelease`）。
- 纯 JVM 单测此前实际执行 `OK (69 tests)`（`JUnitCore`，新增 12 个：VersionHistory 5、PageRenderQueue 4、BatchImportSelection 3）。标准 `testDebugUnitTest` 在本机仍被离线缓存与 Gradle worker 的中文路径编码问题阻挡，未改项目依赖，改用同 classpath 的 JUnitCore 手工执行。五项修复新增的 `ArchiveGroupingTest` 6 个 JVM 单测通过。
- 最终 release APK `漫画书架-v1.6.9-五项修复-release.apk`：`10,186,454` 字节（约 9.7 MB），SHA-256 `BA639D21E5A760B34889F832D362CBF850562E83441B141A772FB872920A0C72`。包名 `com.mangashelf.reader`、版本 `1.6.9` / versionCode `31`、minSdk 24 / targetSdk 34，证书 SHA-256 `ec13aa98eea9a8952904a39b56a69e30aa1dcada1593cd0f4c4ead7731caa2bd`，与原 APK 同证书可覆盖安装。
- **真机未验证**：`adb devices` 为空，后台保活、UI 多选、拖拽、进程被杀续传、通知权限拒绝、4000+ 张实际备份恢复等均需真机；逐条 P0/P1 自测步骤与已知取舍见 `测试报告-v1.6.9.md` 及 `漫画书架-v1.6.9-五项修复说明与自测清单.md`。

### 五项修复补充

- **完整备份导出/恢复进度与后台**：新增 `BackupTaskManager`、`BackupForegroundService`、`BackupTaskDialog`；显示百分比、进度条、条目数、当前文件、大小、耗时与状态，支持取消、重试、完成结果、分享/打开位置、通知栏进度和持久化状态；导出在私有目录写临时 ZIP、校验后原子改名再复制目标，取消/失败清理临时文件并删除未完成目标。
- **漫画管理**：设置新增入口和 `BookManageScreen`，显示封面、书名、页数与阅读进度；手柄或长按拖动、浮起/半透明、插入指示、边缘自动滚动、保存/取消/返回确认与恢复默认二次确认；数据库 v11 新增 `Book.sortOrder`，保存时事务写入连续唯一顺序，手动顺序在列表与翻页两种模式生效且不被自动排序覆盖；导入/删除并发时按全量当前 ID 合并去重并追加新书。
- **CBZ/ZIP 分组导入**：新增 `ArchiveGrouping` 与 `ArchiveGroupPreviewDialog`；文件夹优先、根目录前缀命名分组、不可靠时回退单本；忽略 `__MACOSX/`、`.DS_Store`、`Thumbs.db`、隐藏/非图片文件；自然排序、分组预览支持重命名/合并/拆分/不导入，复用分批与后台导入并支持取消和进度。
- **备份 ZLIB 修复**：旧导出直接写目标且无校验，恢复用无预检的 `ZipInputStream`，被截断的 deflate 条目会抛 `Unexpected end of ZLIB input stream`。新格式写 `backup-manifest.json`（清单版本 2、条目数、总大小、整体 SHA-256，兼容旧 `backup.json`）；恢复使用 `ZipFile` 逐条流式解压并预检完整性，损坏条目跳过并汇总，ZIP/EOF/ZLIB 异常转为中文提示；暂存目录 + Room 事务提交，异常/启动清理 staging 安全回滚，不留半恢复数据。
- **稳定性**：启动清理与备份恢复状态兜底、前台服务启动失败/通知权限拒绝不崩溃、Zip/流句柄均用 `use` 关闭、循环内响应取消、流式读写不整包加载；所有新增异常路径给中文 UI 提示。仍存在未真机验证项，详见说明文档。
- **验证**：`:app:assembleDebug` 与 `:app:assembleRelease` 均 `BUILD SUCCESSFUL`；`ArchiveGroupingTest` 6 项通过；未在真机/模拟器实测运行时验收项（4000+ 张恢复、5000+ 场景、3 分钟后台、500 本拖拽等）。

## v1.6.7 — 2026-12-22

> 仅改书架排序、书架展示模式、书架浏览位置、相关设置读取的异常兜底与版本号。未新增依赖，未改数据库版本、阅读器、导入导出、备份、壁纸等模块。versionCode 29。

### 新增

- 设置 → 外观与显示 → **「固定漫画排序」**（默认开启，独立 prefs 持久化）。开启时锁定当前书架顺序：进入详情/阅读再返回只更新阅读进度等附属信息，不置顶、不重排；关闭后立即恢复「最近阅读」置顶。设置页常驻两种模式的说明，切换时 Toast 提示并立即生效。
- 排序基类补全稳定性：升降序合并进比较器（不再用 `reversed()` 翻转并列项），主键相同时恒以唯一 `id` 兜底。固定模式按有序 ID 快照排序；新书按基础排序放最前，删除/重复 ID 自动清理，搜索过滤不污染快照；切换排序或方向时立即重排并重捕快照。
- 设置 → 外观与显示 → **「书架展示模式」**：「下滑列表模式」（默认，原行为）/「切页/翻页模式」。独立 prefs 持久化，选项带说明文字。
- 切页/翻页模式：按可用宽高、当前布局（列表 / 两列网格 / 两列瀑布流）与字体缩放自动计算单页容量，一页一屏，支持左右滑、上一页/下一页、点击底部页码数字直接跳页（当前页 primary 圆形高亮、当前数字自动滚入可见）；「自定义跳页」对话框对空串、非数字、0、负数、超过总页数、整数溢出逐一校验并给出友好提示。
- 页码随增删书、搜索过滤、屏幕尺寸/布局变化动态计算与夹取；数据为空时不创建 Pager、不显示页码条，沿用原空态。切换展示模式明确选择「回到第一页/列表顶部」，代码注释说明理由；阅读返回不切模式，保留原页码并恢复整页（页内不可滚动、位置固定页首）。

### 修复

- `ShelfOrder.fromStorage()` 遇到非法排序名或损坏布尔值时整条回退默认；修好设置页修改「书架视图」返回后不刷新、分页容量不跟随的问题。
- 主题、书架排序、封面质量、书架视图、阅读页手势、搜索历史等设置读取包 `runCatching`，类型不符或损坏时回退默认值，避免启动/进入设置/阅读页时崩（**疑似**崩溃路径，已静态定位并补兜底，未在真机注入脏配置复现）。
- 新建分页逻辑处理空数据除零、总页数越界、快速连点/并发动画（带 `nonce` 的跳页请求、单一 `currentPage` 同步、边界按钮禁用与二次夹取）。
- 新增 17 个纯 JVM 单测（`ui/ShelfSortTest.kt` 8 个、`ui/ShelfPagingTest.kt` 9 个）。阅读器预取大图未指定 `size` 的疑似 OOM 风险只记录验证方法，本次未改。

### 构建

- 初轮：`compileDebugKotlin` BUILD SUCCESSFUL；`assembleRelease` BUILD SUCCESSFUL（16m 24s）；单测 `OK (17 tests)`。浏览位置增补后重编：`compileDebugKotlin` BUILD SUCCESSFUL（5m 29s）、`compileDebugUnitTestKotlin` BUILD SUCCESSFUL、`assembleRelease` BUILD SUCCESSFUL（8m 14s，48 tasks：12 executed，36 up-to-date）；JUnitCore `OK (26 tests)`。标准 `testDebugUnitTest` 在本机因离线缓存缺少 junit/hamcrest jar、Gradle 测试 worker 中文路径编码问题未直接跑通（未改项目依赖规避）。
- `verify-release.ps1`（重编后包）：包名、版本 `1.6.7` / versionCode `29`、minSdk 24 / targetSdk 34、大小、签名证书校验均通过；唯一失败是权限白名单的 `SET_WALLPAPER`（`AndroidManifest.xml:23` 既有声明，v1.6.5、v1.6.6 的 APK 也用同样权限），属旧脚本白名单过时、非本次引入，未改脚本。
- APK `漫画书架-v1.6.7.apk`（按确认覆盖旧包；GitHub 首发 lint 修复后于 2026-12-23 重编覆盖）：`10,042,618` 字节（约 9.58 MB），SHA-256 `361B46D3EF56B7939154E463758643CDAE58FDBE43AB8FD4B90D78860340E48C`；`verify-release.ps1` 显示的哈希与之相同。
- 2026-12-23 GitHub 发布：main 与 `v1.6.7` tag 已推送，Release 已发布。首次 tag 工作流的 `lintRelease` 因 3 处 `StateFlowValueCalledInComposition`（在组合中直接读 `viewModel.scrollAnchor.value`）失败；改为从 `ShelfViewModel.currentScrollAnchor()` 读取一次性快照（行为不变，不订阅滚动）后重新构建并更新 tag，最终 APK 为上一条的大小和哈希。
- 真机未验证（`adb devices` 为空）；逐条定位、改动说明与 P0/P1 自测清单见 `测试报告-v1.6.7.md`（增补见第 6 节）。

### 增补 — 漫画列表浏览位置保留（2026-12-22）

- 根因：书架三种连续布局（网格 / 列表 / 瀑布流）的 `Lazy*` 组件都没有显式传 `state`，用的是各自内部默认 remember 的 LazyState；打开一本漫画时 `MainActivity` 把 `ShelfScreen` 换成 `ReaderScreen`，整棵 ShelfScreen 组合被移除、LazyState 丢失，返回时从 index 0 / offset 0 重建 → 回顶。`ShelfViewModel` 仍持有 books，但没有滚动锚点。
- 新增 `ui/ShelfBrowsePosition.kt`：`ShelfScrollAnchor(layout, index, offset, topBookId, onContinueCard, loadedCount)`；按书 id / 继续阅读卡稳定 key 重新解析目标 index，布局不匹配/空数据返回 null，删书或搜索后回退原 index 并 `coerceIn`，负 offset 夹 0；带版本号的字符串序列化与严格解析（坏值→null，从顶部开始）。
- `ShelfScreen.kt`：三种布局显式传入 `rememberLazyGridState` / `rememberLazyListState` / `rememberLazyStaggeredGridState`（initial index/offset 从 ViewModel 锚点取）；用 `key(browseResetVersion)` 包住 `when(layout)`，只有重置条件变化才重建到顶部；从 Reader 返回时读取已保存锚点初值，不经过“先回顶再滚动”。`snapshotFlow` 监听首可见 index / offset / key（含 `layoutInfo`，第一次未测量为空时不写），经 `rememberUpdatedState` 回调更新锚点，不在顶层 collect 锚点。继续阅读卡 key 统一用常量。
- `ShelfViewModel.kt`：构造器增加 `SavedStateHandle`；新增 `scrollAnchor`、`browseResetVersion`、`updateScrollAnchor()`、`resetBrowsePosition()`；`setQuery` 仅在新旧 `trim()` 关键词不同时赋值并重置（避免首次/返回时 `setQuery("")` 误清）；`setSort`、`setDisplayMode`、设置中改变书架布局时重置位置；`setPinOrder` 不强制重置（按书 id 可在重排后重新定位）；`pagedPage` 一并写入 `SavedStateHandle` 做进程回收后的尽力恢复。位置以 Activity 级 ViewModel 内存为主，不为每一像素写磁盘；强行停止/正常冷启动回顶是明确取舍。
- 未改 SearchScreen（搜索条件变化允许回顶）；书架没有下拉刷新/分类入口（已 grep 确认），本次未新增。`loadedCount` 记录采样时 `books.size`（本地 Room 全量列表、非网络分页，无额外请求/已加载页截断）；封面 Box 固定比例/尺寸、文字 maxLines=2、已有稳定 item key，图片异步加载不改行高，已核查为既有防护。
- 新增 `ui/ShelfBrowsePositionTest.kt` 9 个纯 JVM 单测；累计 26 个通过 `JUnitCore` 实际执行 `OK (26 tests)`（旧 17 + 新 9）。根因、改动点、兼容性取舍与逐条 P0/P1 自测步骤见 `测试报告-v1.6.7.md` 第 6 节。

## v1.6.5 — 2026-11-09

> 只动图片导入工作栏的壁纸链路（预览 / 编辑页、WallpaperService、静态壁纸设置、动图解码与渲染）；漫画书架、阅读器、漫画导入导出、页面管理零改动（`git diff v1.6.4` 已验证为空）。versionCode 28。

### 变更

- **壁纸主路径统一为内置 `WallpaperService`**：静态图不再默认走 `WallpaperManager.setBitmap`。原因：系统静态壁纸的视差由桌面启动器决定，应用无法控制；只有动态壁纸能在 `onOffsetsChanged` 里决定「随桌面平移」还是「固定」。
- **新增 `WallpaperTransform`**：缩放（1×–5×）、归一化位移（±1）、水平/垂直翻转、0/90/180/270 旋转、三种填充（COVER/FIT/ORIGINAL），序列化成 JSON 存进 `wallpaper_prefs`，编辑页与壁纸服务共用同一套换算（`placeFrame`）。
- **新增壁纸编辑页 `ui/WallpaperEditorScreen.kt`**：画布恒等于屏幕比例，双指缩放、单指拖动、翻转、旋转、填充切换、视差开关、复位；动图在编辑页实时播放，确认后设置。
- **视差**：开启时内容额外放大 `1 + 2×PARALLAX_RATIO`（12%），桌面滑动时按 `xOffset` 平移；关闭时固定。启动器 3 秒内不回调 offsets 则自动判定为「不支持位移」，退化为固定画面（不抖动、不报错）。
- **省电模式**：设置 → 壁纸 → 「省电模式（系统静态壁纸）」。开启后静态图走 `setBitmap`（把变换烘焙进一张屏幕尺寸的位图），无视差但最省电；动图仍走服务。
- **动图清晰度**：壁纸解码尺寸改为「屏幕宽 ×(1+2×12%)」，替代原来的原图 1:1 解码，兼顾内存与清晰度。

### 设置页

- 新增「壁纸」分组：省电模式开关、当前壁纸信息（类型 / 视差 / 缩放）。

### 已知限制

- SVGA 动画仍不能设为壁纸（`SVGADrawable` 在 2.6.1 无手动推进接口，壁纸服务里没有 View），会给出明确提示。
- 系统静态壁纸（省电模式）下视差由桌面启动器决定，应用无法控制。

### 构建

- `compileDebugKotlin` BUILD SUCCESSFUL；`assembleRelease` 通过；单测 4/4；`verify-release.ps1` 全部通过。
- APK `10,000,174` 字节（9.54 MB），SHA-256 `DBBD1D4EA725898DC66E569094EC8EEEE9F74D7D0EDD6AF4AEE1E287646C92DD`。
- 真机未验证（`adb devices` 为空），详见 `测试报告-v1.6.5.md`。

## v1.6.4 — 2026-11-07

> 只动图片导入工作栏（手势 / 壁纸 / 数据持久化）；漫画书架、阅读器、漫画导入导出、页面管理零改动（`git diff v1.6.3` 已验证为空）。

### 修复

- **长按拖动后仍弹出「图片操作」菜单**（v1.6.2 / v1.6.3 两次都没修掉的真因）：`onDragCancel = { onDragEnd(false) }` 把「手势被取消」当成了「没有移动」。移动成功后列表重组会销毁被拖拽的格子，从而触发 cancel，于是又走一次「没移动 → 弹菜单」，出现「已移动 1 张图片」Toast 与菜单同屏的现象。现在 `onDragCancel` 独立成 `onCancel()`，只清视觉态，不弹菜单、不改选中。
- 手势加了 `Log.i("TileGesture", ...)` 打点，`adb logcat -s TileGesture` 可核对事件序列（LONG_PRESS / UP dist/slop/moved / DROP action / CANCEL）。

### 新增

- **设为壁纸**：预览页底部信息条。静态图走 `WallpaperManager.setBitmap`（桌面 + 锁屏）；GIF / 动图 WebP / APNG / Ugoira / Lottie 走新增的 `service/GalleryWallpaperService.kt`（`WallpaperService`，25fps 自绘）。Ugoira 只缓存当前帧与预取帧，避免几百帧一起解进内存。SVGA 的动画只能由 `SVGAImageView` 驱动，壁纸里做不到，会明确提示。
- **数据状态面板**：设置 → 数据与备份 → 数据状态，展示图片工作栏张数与占用、数据库大小、自动快照份数，可手动立即快照。

### 变更

- `BackupManager.export/restore` 增加可选 `gallery` 参数：整库备份现在同时打包 `gallery/` 下的图片与 `gallery/ugoira/<uuid>/` 的帧目录；不传时行为与旧版完全一致，老备份仍可恢复。
- `BookRepository` 增加 `imageDao` / `galleryStorage` 两个可空属性，由 `MangaShelfApp` 注入。

### 权限

- 新增 `SET_WALLPAPER`（安装即授予，非运行时权限）；`GalleryWallpaperService` 由系统以 `BIND_WALLPAPER` 绑定。

### 数据库

- 无变化（仍 version 10）。

### 产物

- `漫画书架-v1.6.4.apk` · 9.52 MB（9,986,870 字节）
- versionCode 27 / versionName 1.6.4
- SHA-256 `A2E72138015F57EF1360C376441A4E2F42FB306C9F0D25EE165ACD0489FE771C`

## v1.6.3 — 2026-11-05

> 只动图片工作栏与相册读取；漫画书架 / 阅读器 / 漫画导入导出 / 页面管理零改动（`git diff` 已验证）。

### 修复

- **相簿预览空白 + 无法导入**：`AlbumRepository` 重写。原实现把 `LIMIT $PAGE OFFSET ...` 拼进 `sortOrder`，OEM 定制 MediaProvider 会抛 `SQLiteException`，又被 `runCatching{}.getOrDefault(emptyList())` 吞掉 → 界面拿到空表且没有任何错误提示；同时用 `getColumnIndexOrThrow` 取 WIDTH/HEIGHT/SIZE/MIME_TYPE，部分 ROM 不返回这些列导致整页失败。现在分页参数失败自动退回全量读 + 手动切片，取列全部容错，`BUCKET_ID` → `BUCKET_DISPLAY_NAME` → 全部图片三级兜底，并把错误原样带出到界面。
- **相簿页没有空态**：加载中 / 空 / 出错 / 降级四种状态都有对应界面，出错可重试。
- **动图预览不播放**：预览态用的是自建带 Gif 解码器的 `ImageLoader`，但没禁用磁盘缓存，Coil 直接用同一个 `File` key 命中列表页写入的静态首帧缓存。现在播放态 `diskCachePolicy(DISABLED)` 并加独立 `memoryCacheKey`。

### 新增

- `service/GalleryImportService.kt`：图片导入前台服务（通知进度、完成通知、点击回到 App），与漫画侧服务分离。
- `data/GalleryDiagnostics.kt` + `ui/GalleryDiagnosticsScreen.kt`：常驻诊断面板（设置 → 诊断信息），逐张输出文件头、重新嗅探结果、数据库元数据与帧目录，一键复制。

### 数据库

- 无变化（仍 version 10）。

### 产物

- APK 9957662 字节（9.50 MB），SHA-256 `3CB24D3205C0955955984E6007722DDFAF9E11F34AB3E51BAD28FE529252E37F`

### 追加修复 — 2026-11-05（versionCode 26）

### 修复

- **WebP 动图被判成静态图**：`AnimationSniffer.webpAnimFrames` 一直在 `ANIM` 块里读帧数，但 WebP 的 `ANIM` 块结构是「背景色 4 字节 + 循环次数 2 字节」——**没有帧数字段**，而循环次数通常写 0（无限循环），于是读出来永远是 0，所有 WebP 动图都落进 `STATIC` 分支，预览页自然不动。现在改为按标准统计 `ANMF` 块个数（每帧一个），并用 `seek` 而不是 `skipBytes` 跳块，避免靠近文件末尾时少跳。
- **存量数据不会自动变好**：`GalleryViewModel.repairKindsOnce()` 在首次进入图片工作栏时扫一遍 `kind='STATIC'` 的记录，重新嗅探，凡是动图就回写 `kind / frames / durationMs` 并刷新，只执行一次（prefs 打标记），完成后提示「已修正 N 张动图的类型」。

### 数据库

- 无结构变化（仍 version 10），只回写已有行的 `kind/frames/durationMs`。

### 产物

- APK 9,960,206 字节（9.50 MB），SHA-256 `1AF8E84D62E98B2E0EF0A6C9731168F4DB825C98E1EDC0828BF31F8CCA06A465`

## v1.6.2 — 2026-11-04

> 只动图片工作栏，漫画书架 / 阅读器 / 导入 / 导出 / 页面管理零改动。

### 修复

- **长按移动误弹详情**：`ImageTile` 原来是 `combinedClickable(onLongClick)` 与 `detectDragGesturesAfterLongPress` 抢同一个 500ms 判定，菜单先弹出、拖拽被 Dialog 吞掉后又经 `onDragEnd(false)` 再弹一次。现在长按只由拖拽检测器处理，`combinedClickable` 的 `onLongClick` 置空；详情从菜单里移除，改到预览页底部信息条。拖动阈值改用 `viewConfiguration.touchSlop`。
- **文件夹没有返回上一级**：`navigationIcon` 原来无论哪层都退出整个工作栏。现在三分支（多选 / 子目录回上级 / 根目录退出），并补 `BackHandler`。
- **相册只显示相机/截图/下载**：原来走系统 Photo Picker，分类由系统决定。新增 `data/AlbumRepository.kt` + `ui/AlbumPickerScreen.kt`，按 `MediaStore.BUCKET_ID` 列真实相簿（封面 + 张数 + 分页），权限按需申请。
- **Ugoira 变 WebP 且不动**：存储层本来就没转码，问题是列表直接展示帧文件、播放延时用「总时长÷帧数」平均、单帧时不播。现在解包写 `frames.json` 记每帧延时，按真实延时播放，>500 帧降采样 30fps，类型保持 Ugoira。

### 新增

- `data/AlbumRepository.kt`、`ui/AlbumPickerScreen.kt`
- `UgoiraParser.saveManifest` / `loadManifest`（`frames.json`）
- 预览页底部信息条：格式 / 尺寸 / 大小 / 帧数 / 时长 / 导入时间 / 所属文件夹

### 权限

- 新增 `READ_MEDIA_IMAGES`（Android 13+）与 `READ_EXTERNAL_STORAGE`（`maxSdkVersion=32`），**只在进入「按相簿浏览」时申请**；`verify-release.ps1` 白名单同步。

### 数据库

- 无变化（仍 version 10，无新列）；`frames.json` 是新增文件，老数据自动走兜底逻辑，不需要迁移。

### 产物

- APK 9,939,150 字节（9.48 MB），SHA-256 `A4554E09DB3C8699E6F721EC52D4CBACD53C427675ED7D8A8D604F1A73543DAD`

## v1.6.1 — 2026-11-03

### 新增

- **图片预览页**：`ui/ImagePreviewScreen.kt`。点缩略图进全屏，`HorizontalPager` 左右翻页，双指缩放 1×–4×，双击 1×↔2.5×，缩放态禁翻页；顶部返回 + 页码 + 动图类型标签，底部文件名 / 尺寸 / 大小 / 时长；返回保持原位置。
- **长按菜单**：存到相册（`Pictures/MangaShelf`）、重命名、移动到、删除；多选栏新增「相册」，批量写入并汇报成功数。
- **批量导入**：相册走 `PickMultipleVisualMedia(50)`，文件走 `OpenMultipleDocuments`，两个入口都先弹确认框（张数 + `OpenableColumns.SIZE` 预估大小），导入过程可取消，已完成的保留。
- **拖拽归档**：网格视图长按图片开始拖动，目标文件夹高亮描边，松手移动；拖到空白处松手则弹出长按菜单。
- **新建文件夹入口**：从「视图」下拉菜单提到顶栏 `+ 文件夹`，解决「找不到新建文件夹」。
- **六类动图**：GIF / 动图 WebP / APNG / Ugoira / Lottie / SVGA。`data/AnimationSniffer.kt` 按**文件内容**判型（不只看扩展名），`ui/AnimatedImage.kt` 统一渲染，列表只出首帧并带播放角标，预览才播放，离开页面在 `DisposableEffect` 释放。

### 数据

- `image_items` 新增 4 列：`mimeType` / `kind` / `frames` / `durationMs`，`MIGRATION_9_10` 四条 `ALTER TABLE`（均带 `DEFAULT`，与 `@ColumnInfo(defaultValue)` 对齐）。
- 数据库版本 9 → **10**。
- Ugoira 解包目录：`files/gallery/ugoira/<uuid>/`。

### 依赖

- `io.coil-kt:coil-gif:2.6.0`（GIF / APNG / 动图 WebP）
- `com.airbnb.android:lottie-compose:6.4.0`
- `com.github.svga:SVGAPlayer-Android:2.6.1`（JitPack，`settings.gradle.kts` 新增 `maven("https://jitpack.io")`）

### 变更

- `versionName` → 1.6.1，`versionCode` → 23。
- 导出 ZIP 含动图时保留原始文件；导出 PDF / 长图时取首帧。

### 已验证 / 未验证

- 已验证：`assembleRelease` 通过、单测 4/4、`verify-release.ps1` 七项通过、schema 10 与迁移 SQL 逐字一致。
- 未验证：真机（`adb devices` 为空）、500+ 张压测、Lottie/SVGA 实际渲染效果。

## v1.6.0 — 2026-11-02

### 新增

- **漫画导出（四种格式）**：`export/Exporter.kt` + `ui/ExportDialogs.kt`。入口三处（长按菜单 / 多选批量栏 / 页面管理页菜单）。
  - 原始 PDF：直接复制 `comics/<书>/source.pdf`，没有源文件时置灰
  - 重排 PDF：`PdfDocument` 按当前页序把可见页合成，`drawColor(WHITE)` 打底避免透明变黑
  - ZIP：`ZipOutputStream` 逐页写入，可选带 `thumbs/`
  - 长图：先只读尺寸算分片，`MAX_SLICE_HEIGHT = 8000`、`MAX_WIDTH = 1440`，逐页解码绘制后立即 `recycle()`
  - 每次弹系统目录选择器（`OpenDocumentTree`），进度可取消，批量逐本继续、失败不中断
- **图片工作栏**：`data/ImageFolder.kt`、`ImageItem.kt`、`ImageDao.kt`、`GalleryStorage.kt`、`GalleryPrefs.kt`、`GalleryRepository.kt` + `ui/GalleryViewModel.kt`、`GalleryScreen.kt`。与漫画书架完全隔离：独立表、独立目录 `files/gallery/`、独立偏好 `gallery_prefs`。
  - 支持多级文件夹（`parentId` 递归，64 层护栏），移动只改整数列、不复制文件
  - 四种排序 + 三档视图 + 多选批量
- **权限面板**：`ui/PermissionSection.kt`。设置 → 权限，显示通知 / 相册读取状态，可按需申请。冷启动零权限申请。
- **存储统计**：新增「图片工作栏」切片。

### 数据库

- `version 8 → 9`，`MIGRATION_8_9` 建 `image_folders` / `image_items` 两表与三条索引。

### 其他

- 顶栏工作栏切换做成搜索左侧的分段控件（`ui/WorkspaceSwitch.kt`），漫画页与图片页共用
- 图片导入完成后写一条 `import_batches` 记录（`sourceType = "GALLERY"`），「导入历史」里可与漫画导入区分
- `ShelfScreen` 顶栏新增「图片」入口；`MainActivity` 增加图片工作栏状态（`rememberSaveable`）
- `PageManageScreen` 排序菜单新增「导出这本书」

### 校验

- `assembleRelease` 通过，`testDebugUnitTest` 4/4
- `verify-release.ps1` 七项通过
- APK 8,803,564 B（8.40 MB），SHA-256 `B01AB3F4C9BE080C58DEEF8FCC8B32A9AA5EFEFECE677E235E352A1C7720A081`

## v1.5.9 — 2026-11-01

### 修复

- **分批导入不可用**：旧实现把 `vnd.android.document/directory` 传给 `OpenMultipleDocuments`（即 `ACTION_OPEN_DOCUMENT`），这个 Intent 在 Android 上只能选文件、选不了目录；能选目录的 `ACTION_OPEN_DOCUMENT_TREE` 又不支持多选。结果就是系统选择器里什么都选不中，回调拿不到任意 URI，界面上也没有"开始导入"这一步，看起来就是"点了没反应"。
  - 现在：选父目录 → 弹窗列出子文件夹（`FolderImporter.listChildFolders`）→ 多选 → 「开始导入（N 批）」→ 走 v1.5.6 已有的批次队列（`ShelfViewModel.importFolders`），批次进度、页级进度、暂停/继续、跳过、单批重试全部沿用。
  - 新增 `FolderImporter.inspect()`：只查元数据不解码，返回书册数、页数、总字节，最多扫 4000 个条目、每 64 条 yield。
  - 新增 `ui/BatchImportDialog.kt`：已选列表 + 移除/清空/继续添加 + 汇总行。

### 新增

- **鲸鱼娘启动图**：`res/drawable-{mdpi,hdpi,xhdpi,xxhdpi}/splash_whale.jpg` 与 `splash_whale_night.jpg`。原图 1216×1952，按 360dp 宽等比生成五档里的四档，`layer-list` 居中不拉伸。浅色底 `#F6F4EF`、深色底 `#16161B`；深色版用连通域洪水填充把四周白底换成 `#16161B`、角色压暗到 0.78。JPEG q88 控制体积，全套 1.13 MB。
- **设置页「存储空间」**：`data/StorageStats.kt` + `ui/StorageSection.kt`。按字节统计 source / pages / thumbs / database / backup / other，外加 `StatFs` 的可用与总量；IO 线程扫描、每 256 个文件 yield；点图例高亮扇区；带刷新与「上次统计」时间；空态与加载态齐备。
- **存储占比细化到单本**：`StorageStats` 增加 `BookStat`（名称/页数/导入时间/原文件/页面/缩略图/合计）与 5 分钟结果缓存；`ui/StorageSection.kt` 增加「分类占比 / 按漫画占比」切换（Top8 + 其他）；新增 `ui/StorageBooksScreen.kt` 全屏列表（搜索、四种排序、单本详情、清理缩略图）与 `data/StorageCleaner.kt`；`BookDao.allBooks()` 供一次取全。
  - 修口径：旧代码 `else pages += child.length()` 把 `comics/<书>/` 下的 `source.pdf` 也算进漫画页面，现在单列「原文件」，无副本时用 `Book.sourceSizeBytes` 兜底并标「估算」。
- **开场界面可调**：`data/SplashPrefs.kt`（0/1/2/3/5 秒，默认 2 秒）+ `ui/SplashOverlay.kt`（Compose 层，同图同位置接 `windowBackground`，淡出后可跳过）；`MainActivity` 冷启动挂载、`MangaShelfApp.splashShown` 保证一进程只播一次；设置页「启动与开场」分组含时长选择与「重新查看开场」预览。

### 其他

- `ShelfViewModel.importFolders` 增加空列表短路。
- 设置页「版本」行同步到 versionCode 20。

### 校验

- `verify-release.ps1` 七项全过
- APK：8,667,988 字节（8.27 MB）
- SHA-256：`84D76ECB1BEDEB48C4AB8A033D446E94660488194FBC9FA8C13E46F83099DE36`

## v1.5.8 — 2026-10-31

### 新增
- 设置页：主题 / 护眼 / 备份 / 布局 / 导入排序 / 存储 / 关于集中管理
- 独立搜索页：整页搜索 + 300ms 防抖 + 搜索历史（20 条，可删可清空）
- 主页护眼：书架/搜索/设置也套暖色叠加，按页面分别记忆
- 文件页批量：删除（二次确认，删源文件）、存相册（`Pictures/漫画书架/`）
- 文件页顶栏「选择」按钮，不必再靠长按进多选

### 修复
- 阅读器与主页护眼状态分离，互不覆盖

### 校验
- `assembleRelease testDebugUnitTest` 通过，单测 4/4；`verify-release.ps1` 七项全过
- APK 7,859,808 字节 / SHA-256 `644D275331D88E2DB0F8F54CCE6DA9467AC70629D0E9CF4225EEFF58DDCBF880`

## v1.5.7 — 2026-10-30

### 新增
- 文件页：根目录授权 + 树形浏览 + 排序（名称/时间/大小/导入顺序）+ 多选批量导入
- 导入排序与滚动位置持久化（按目录分别保存）
- 搜索历史（20 条，可复用/删除/清空）
- 启动图（跟随白天/夜晚，冷启动不再闪黑）
- 阅读页护眼模式（四档循环，叠加层不影响手势）
- 数据库每日自动备份（保留 3 份）+ 手动备份/恢复
- 文件页多选显示预估大小；搜索防抖 300ms
- 护眼改为菜单：三档色温 + 三种策略（手动/定时/跟随系统）
- 启动关键路径加超时（修库 20s / 清残留 30s / 清任务 15s / 备份 60s）
- 修 CI：`settings.gradle.kts` 在 CI 上改用官方仓库（阿里云镜像在 runner 上超时导致 KSP 解析失败）
- 修 lint：音量键翻页改覆写 `onKeyDown`，去掉 `super.dispatchKeyEvent` 的 RestrictedApi 错误

### 修复
- `EyeCareState.version` 改用 getter/setter，修复 Compose 不重组

### 校验
- `assembleRelease testDebugUnitTest` 通过；`verify-release.ps1` 七项全过
- APK 7679484 B，SHA-256 `DF55BB879D85580C01519542527DE9A3B6413B4A5992F41423F67FACD6F1F03E`

# 更新日志

本文件记录每个版本「用户能感觉到」的变化。安装包与校验值见 [版本记录.md](版本记录.md)。

## v1.5.6 — 2026-10-29

### 新增

- **多文件夹分批导入**：文件选择器里可以一次多选几个文件夹，每个文件夹排成一批；
  批次队列支持上移/下移调顺序、跳过某一批、单独重试失败的那批。
- **三级进度**：批次（第几批/共几批）→ 书册（第几本/共几本）→ 页（第几页/共几页），
  长任务不再只有一个转圈。
- **导入暂停 / 继续**：书册边界安全点暂停，通知栏也能点；暂停期间可以自由浏览书架。
- **导入历史页**：独立整页，环形图按「来源 / 格式 / 结果」三个维度统计，
  带图例数量与百分比、状态筛选、每页 20 条、一键导出 CSV。
- **书架多选**：顶栏「选择」进入，卡片描边打勾，底部批量栏可存封面 / 打标签 / 删除。

### 修复

- 冷启动崩溃：`ShelfViewModel` 初始化顺序问题（成员在 `init` 里被引用但还没赋值）。
- 批量导入全失败：`FolderImporter` 用了父目录的 SAF 授权去读子目录，子树授权失效。

### 稳定性

- 导入状态机加守卫，非法流转（例如把已完成的批次改回「导入中」）直接抛异常而不是静默写脏。
- 批量操作加门闩（CAS），连点「删除」不会并发跑两遍。
- 导入任务表持久化，进程被系统回收后重开会把未完成批次浮到书架顶部并可续传。

### 工程

- CI 扩成两条线：平时只跑单测 + debug 包，打 `v*` tag 时跑 lint + 单测 + release 并上传 Release。
- 签名支持用 Secrets 覆盖，没配就回退仓库内 keystore。

### 已知限制

- 国产 ROM 的后台管理仍可能把前台服务掐掉；已尽量保命，但无法保证「绝不中断」。
- 暂停只在书册边界生效，当前这本进行中时点暂停会等它导完。
- 真机验证仍缺失（本机 `adb devices` 为空），详见测试报告。

## v1.5.5 — 2026-10-28

- 稳定性加固：分页索引越界保护、排序/回收站索引保护、启动任务异常兜底、坏图跳过。
- 书架封面支持「普通画质 / 省空间」两档，扫书时不再连续解码大图。
- 书籍信息加作者与标签，搜索框可搜标签。
- 阅读模式三选一：左右翻页 / 上下滚动 / 双页并排。
- 后台导入进度细化到页级。

## v1.5.4 — 2026-10-28

- 继续阅读：书架顶部「最近在读」卡片。
- 双页并排模式（大屏看跨页图）。
- 页面管理：拖拽排序、置顶/置底、页级缩略图、CBZ 导入。

## v1.5.3 — 2026-10-27

- 页面管理页（删除/恢复页面、回收站）。
- 导入时保留原 PDF 副本，可重新解析。
- 页序支持上移/下移与简化拖拽。
- 书架长按菜单顶部内嵌书籍信息。

## v1.5.2 — 2026-10-26

- 导入任务持久化与中断恢复（进程被杀后可续）。
- 导入排序：文件夹/图片两套默认规则，导入前可临时覆盖。
- 整本书保存到相册（MediaStore）。
- 备份与恢复（zip 含图片）。

## v1.5.1 — 2026-10-26

- 书架搜索（书名/作者/标签）。
- 闪屏跟随主题、超大目录导入节流。

## v1.5.0 — 2026-10-26

- 数据层升级到 schema v2（页序间接层）。
- 批量导入队列、书架排序（时间/书名/页数）。
- 白天 / 夜晚 / 跟随系统三档主题。
- 防闪退：OOM 降采样、坏图占位、数据库损坏自愈、阅读越界保护。
