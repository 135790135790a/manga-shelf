package com.mangashelf.reader.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/** 本机首次运行某个版本时留下的一条记录。 */
data class VersionRecord(
    val versionName: String,
    val versionCode: Long,
    val updatedAt: Long,
    val notes: String
)

private const val MISSING_VERSION_NOTES =
    "该版本未内置更新说明，请在项目仓库的 CHANGELOG.md 查看。"

/** 安装包内置的更新说明；没有收录的版本显示 [MISSING_VERSION_NOTES]。 */
private val BUILTIN_VERSION_NOTES = mapOf(
    31L to "1. 分批导入列表支持长按多选、全选/取消全选与批量导入。\n" +
        "2. 后台导入通知补充页级进度与常亮保护，首次导入会请求通知权限。\n" +
        "3. 设置中新增「版本更新记录」。\n" +
        "4. 修复导入重试、取消与异常兜底。",
    30L to "切页模式固定为每页 4 本（2×2）自适应排版；新增阅读时屏幕常亮。",
    29L to "新增固定漫画排序、书架切页/翻页模式，并保留返回书架时的浏览位置。",
    28L to "修复稳定性问题，优化阅读与导入体验。"
)

internal fun builtinVersionNotes(versionCode: Long): String =
    BUILTIN_VERSION_NOTES[versionCode] ?: MISSING_VERSION_NOTES

/**
 * 新增/更新一条版本记录，返回按 versionCode 从新到旧排列的列表（同版本只保留一条）。
 *
 * `firstInstall` 为 true 时在说明前标记「首次安装」，但不会重复追加记录。
 * 降级安装到已有版本时也只更新已有记录的时间和说明，不产生重复记录。
 */
internal fun addOrUpdateVersionRecord(
    records: List<VersionRecord>,
    versionName: String,
    versionCode: Long,
    now: Long,
    firstInstall: Boolean,
    notes: String
): List<VersionRecord> {
    val existing = records.firstOrNull { it.versionCode == versionCode }
    val cleanNotes = notes.trim().ifEmpty { MISSING_VERSION_NOTES }
    val markedNotes = if (firstInstall) "首次安装。$cleanNotes" else cleanNotes
    val current = existing?.copy(
        versionName = versionName,
        updatedAt = now.coerceAtLeast(0L),
        notes = markedNotes
    ) ?: VersionRecord(
        versionName = versionName,
        versionCode = versionCode,
        updatedAt = now.coerceAtLeast(0L),
        notes = markedNotes
    )
    return (records.filterNot { it.versionCode == versionCode } + current)
        .sortedWith(
            compareByDescending<VersionRecord> { it.versionCode }
                .thenByDescending { it.updatedAt }
        )
}

internal fun encodeVersionRecords(records: List<VersionRecord>): String {
    val array = JSONArray()
    records.forEach { record ->
        array.put(
            JSONObject()
                .put("versionName", record.versionName)
                .put("versionCode", record.versionCode)
                .put("updatedAt", record.updatedAt)
                .put("notes", record.notes)
        )
    }
    return array.toString()
}

/** 逐项校验类型；单个坏条目跳过，整体格式不对或类型不符时返回空列表，不向启动流程抛异常。 */
internal fun decodeVersionRecords(raw: String?): List<VersionRecord> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(raw)
        val parsed = ArrayList<VersionRecord>(array.length())
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val name = item.optString("versionName", "").trim()
            val code = item.optLong("versionCode", 0L)
            val updatedAt = item.optLong("updatedAt", 0L)
            if (name.isEmpty() || code <= 0L || updatedAt < 0L) continue
            parsed += VersionRecord(
                versionName = name,
                versionCode = code,
                updatedAt = updatedAt,
                notes = item.optString("notes", "").ifBlank { MISSING_VERSION_NOTES }
            )
        }
        parsed.sortedWith(
            compareByDescending<VersionRecord> { it.versionCode }
                .thenByDescending { it.updatedAt }
        ).distinctBy { it.versionCode }
    }.getOrDefault(emptyList())
}

/**
 * 启动时记录当前版本（每个 versionCode 第一次运行才新增，之后重启不重复写）。
 *
 * 只用 SharedPreferences，不依赖数据库初始化；所有异常都在这里兜底并记日志，
 * 绝不让版本记录逻辑影响主启动流程。
 */
object VersionHistory {
    private const val PREFS = "version_history"
    private const val KEY_RECORDS = "records"
    private const val KEY_LAST_SEEN = "last_seen_version_code"
    private const val TAG = "VersionHistory"

    fun load(context: Context): List<VersionRecord> = runCatching {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        decodeVersionRecords(prefs.getString(KEY_RECORDS, null))
    }.getOrDefault(emptyList())

    fun recordIfNeeded(context: Context) {
        runCatching {
            val app = context.applicationContext
            @Suppress("DEPRECATION")
            val info = app.packageManager.getPackageInfo(app.packageName, 0)
            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                info.versionCode.toLong()
            }
            val versionName = info.versionName?.trim().orEmpty().ifEmpty { versionCode.toString() }
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val records = decodeVersionRecords(runCatching {
                prefs.getString(KEY_RECORDS, null)
            }.getOrNull())
            val lastSeen = runCatching { prefs.getLong(KEY_LAST_SEEN, 0L) }.getOrDefault(0L)
            if (lastSeen == versionCode && records.any { it.versionCode == versionCode }) return

            // 首次安装的判断：安装时间与最近更新时间相差很小；升级/降级安装通常相差很大。
            val firstInstall = runCatching {
                val elapsed = info.lastUpdateTime - info.firstInstallTime
                info.firstInstallTime > 0L && elapsed in 0L..10_000L
            }.getOrDefault(false)
            val merged = addOrUpdateVersionRecord(
                records = records,
                versionName = versionName,
                versionCode = versionCode,
                now = System.currentTimeMillis(),
                firstInstall = firstInstall,
                notes = builtinVersionNotes(versionCode)
            )
            val saved = prefs.edit()
                .putString(KEY_RECORDS, encodeVersionRecords(merged))
                .putLong(KEY_LAST_SEEN, versionCode)
                .commit()
            if (!saved) Log.w(TAG, "版本更新记录保存失败")
        }.onFailure { Log.w(TAG, "记录版本更新失败", it) }
    }
}
