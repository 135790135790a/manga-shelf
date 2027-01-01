package com.mangashelf.reader.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.mangashelf.reader.MainActivity

/**
 * 导入期间的前台服务。
 *
 * 唯一的职责是告诉系统「这个进程正在做用户看得见的事」，
 * 这样用户切去微信、锁屏、或者系统内存吃紧时，导入不会被当成后台进程收掉。
 *
 * 它自己不干活：真正的导入仍然跑在 ShelfViewModel 的协程里，这个服务只负责保命。
 *
 * v1.5.6 起通知栏多了一个「暂停 / 继续」按钮：导入可能跑几十分钟，用户想停下来
 * 干别的事不该只能取消（取消会把当前这本的进度丢掉）。
 */
class ImportForegroundService : Service() {

    companion object {
        private const val TAG = "ImportForegroundService"
        private const val CHANNEL_ID = "import_progress"
        private const val NOTIFICATION_ID = 2001
        private const val EXTRA_TEXT = "text"
        private const val EXTRA_PAUSED = "paused"
        private const val ACTION_PAUSE = "com.mangashelf.reader.action.PAUSE_IMPORT"
        private const val ACTION_RESUME = "com.mangashelf.reader.action.RESUME_IMPORT"

        /**
         * 当前活着的实例。
         *
         * 只用于更新通知文案：导入在协程里推进，但**不能**为了"更新一行字"再调
         * startService——服务没在跑时那样做会拉起一个没走 startForeground 的服务，
         * 5 秒后就是 ANR/崩溃。这里宁可什么都不做，也不要误启动。
         */
        @Volatile
        private var instance: ImportForegroundService? = null

        /** 只给前台导入用的部分唤醒锁，必须有超时；暂停/结束/销毁时立即释放。 */
        private const val WAKE_LOCK_TAG = "MangaShelf:import"
        private const val WAKE_LOCK_TIMEOUT_MS = 6 * 60 * 60 * 1000L

        /** 只在 Activity 前台可见时调用（Android 12+ 禁止从后台启动前台服务）。 */
        fun start(context: Context, text: String) {
            val intent = Intent(context, ImportForegroundService::class.java)
                .putExtra(EXTRA_TEXT, text)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    // Android 7.x 没有 startForegroundService，用普通 startService；
                    // 7.x 还没有后台执行限制，进程保命效果一样。
                    context.startService(intent)
                }
            }
        }

        /**
         * 刷新通知文案 / 暂停按钮 / 进度；服务没在跑就忽略。
         *
         * progress/total 为 null 时保留上一次的进度：暂停、继续只改文案，不能把进度条清掉。
         */
        fun update(
            text: String,
            paused: Boolean = ImportControl.paused,
            progress: Int? = null,
            total: Int? = null
        ) {
            runCatching { instance?.refresh(text, paused, progress, total) }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, ImportForegroundService::class.java))
            }
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var lastText: String = "正在导入漫画…"
    private var lastPaused: Boolean = false
    private var lastProgress: Int? = null
    private var lastTotal: Int? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        releaseWakeLock()
        if (instance === this) instance = null
        super.onDestroy()
    }

    /** 把最新进度写到通知上，并让 CPU 在后台导入期间保持唤醒（暂停时释放）。 */
    private fun refresh(text: String, paused: Boolean, progress: Int?, total: Int?) {
        lastText = text
        lastPaused = paused
        if (total != null && total > 0) {
            lastTotal = total
            lastProgress = (progress ?: 0).coerceIn(0, total)
        } else if (progress == null && total == null) {
            // 只改文案（应用暂停/继续按钮）：进度信息保持不变。
        } else {
            lastProgress = null
            lastTotal = null
        }
        if (startForegroundCompat(currentNotification())) {
            syncWakeLock(paused)
        } else {
            // 服务已经不能合法地当前台服务（权限被收回/系统限制等）时，
            // 既不能持唤醒锁，也不能留着一个假的实例；导入本身继续，只是失去后台保命。
            releaseWakeLock()
            if (instance === this) instance = null
            runCatching { stopSelf() }
        }
    }

    private fun currentNotification(): Notification =
        buildNotification(lastText, lastPaused, lastProgress, lastTotal)

    private fun syncWakeLock(paused: Boolean) {
        if (paused) releaseWakeLock() else acquireWakeLock()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        runCatching {
            val manager = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val lock = manager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
            lock.setReferenceCounted(false)
            // 有超时，避免任何异常路径下永久占着 CPU 唤醒锁。
            lock.acquire(WAKE_LOCK_TIMEOUT_MS)
            wakeLock = lock
        }.onFailure { Log.w(TAG, "无法获取导入唤醒锁", it) }
    }

    private fun releaseWakeLock() {
        val lock = wakeLock ?: return
        wakeLock = null
        runCatching { if (lock.isHeld) lock.release() }
            .onFailure { Log.w(TAG, "释放导入唤醒锁失败", it) }
    }

    private fun startForegroundCompat(notification: Notification): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        true
    }.getOrDefault(false)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 通知栏按钮点进来时 intent 里只有 action，没有文字 —— 这种请求不该重建通知
        when (intent?.action) {
            ACTION_PAUSE -> {
                runCatching { ImportControl.onPause?.invoke() }
                    .onFailure { Log.w(TAG, "暂停导入回调失败", it) }
                releaseWakeLock()
                return START_NOT_STICKY
            }
            ACTION_RESUME -> {
                runCatching { ImportControl.onResume?.invoke() }
                    .onFailure { Log.w(TAG, "继续导入回调失败", it) }
                return START_NOT_STICKY
            }
        }

        val text = intent?.getStringExtra(EXTRA_TEXT).orEmpty().ifBlank { "正在导入漫画…" }
        val paused = intent?.getBooleanExtra(EXTRA_PAUSED, false) ?: false
        lastText = text
        lastPaused = paused
        lastProgress = null
        lastTotal = null
        ensureChannel()
        instance = this
        val started = startForegroundCompat(currentNotification())

        if (!started) {
            // 前台服务起不来（权限被收回、系统限制）时自己退出。
            // 这时导入照旧能跑，只是没有保命——绝不能让保命机制本身把 App 带崩。
            releaseWakeLock()
            instance = null
            stopSelf()
        } else {
            syncWakeLock(paused)
        }
        return START_NOT_STICKY
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "导入进度",
            NotificationManager.IMPORTANCE_LOW
        )
        channel.setShowBadge(false)
        channel.enableVibration(false)
        channel.setSound(null, null)
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(
        text: String,
        paused: Boolean,
        progress: Int?,
        total: Int?
    ): Notification {
        // 点通知回到书架：导入结果就显示在书架上，不需要单独的结果页
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // 暂停/继续按钮：两个 action 各自发一个 startService 请求，由 onStartCommand 转给 ViewModel
        val toggle = if (paused) {
            NotificationCompat.Action(
                0,
                "继续",
                PendingIntent.getService(
                    this,
                    2,
                    Intent(this, ImportForegroundService::class.java).setAction(ACTION_RESUME),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
        } else {
            NotificationCompat.Action(
                0,
                "暂停",
                PendingIntent.getService(
                    this,
                    1,
                    Intent(this, ImportForegroundService::class.java).setAction(ACTION_PAUSE),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("漫画书架")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentIntent(open)
            .addAction(toggle)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (total != null && total > 0) {
            builder.setProgress(total, (progress ?: 0).coerceIn(0, total), false)
        }
        return builder.build()
    }
}
