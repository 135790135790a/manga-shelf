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
import com.mangashelf.reader.data.BackupTaskManager

/**
 * 导出 / 恢复备份期间的前台服务（v1.7）。
 *
 * 和导入服务一样，这里只负责「保活 + 通知栏进度」，真正的导出/恢复跑在
 * [BackupTaskManager] 的进程级协程里；服务被系统限制也绝不影响任务本身，
 * 只是失去后台保活。任务结束由管理器调用 [complete] 收掉进度通知并弹结果通知。
 */
class BackupForegroundService : Service() {

    companion object {
        private const val TAG = "BackupForegroundService"
        private const val CHANNEL_PROGRESS = "backup_progress"
        private const val CHANNEL_RESULT = "backup_result"
        private const val NOTIFICATION_ID = 2051
        private const val RESULT_ID = 2052
        private const val ACTION_CANCEL = "com.mangashelf.reader.action.CANCEL_BACKUP"
        private const val WAKE_LOCK_TAG = "MangaShelf:backup"
        private const val WAKE_LOCK_TIMEOUT_MS = 2 * 60 * 60 * 1000L

        @Volatile
        private var instance: BackupForegroundService? = null

        fun start(context: Context, title: String, percent: Int) {
            runCatching {
                val intent = Intent(context, BackupForegroundService::class.java)
                    .putExtra("title", title)
                    .putExtra("percent", percent)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure { Log.w(TAG, "启动备份前台服务失败，任务继续", it) }
        }

        fun update(title: String, percent: Int) {
            runCatching { instance?.refresh(title, percent) }
        }

        /** 任务结束：移除前台进度通知并停止服务。 */
        fun stop(context: Context) {
            runCatching {
                val inst = instance
                if (inst != null) {
                    inst.releaseWakeLock()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        inst.stopForeground(STOP_FOREGROUND_REMOVE)
                    } else {
                        @Suppress("DEPRECATION")
                        inst.stopForeground(true)
                    }
                    inst.stopSelf()
                } else {
                    context.stopService(Intent(context, BackupForegroundService::class.java))
                }
            }
        }

        /** 完成/失败/取消后的通知。通知权限被拒时只做界面提示，不抛异常。 */
        fun notifyResult(context: Context, title: String, text: String) {
            runCatching {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    ?: return
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val granted = context.checkSelfPermission("android.permission.POST_NOTIFICATIONS") ==
                        android.content.pm.PackageManager.PERMISSION_GRANTED
                    if (!granted) return
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    if (manager.getNotificationChannel(CHANNEL_RESULT) == null) {
                        manager.createNotificationChannel(
                            NotificationChannel(
                                CHANNEL_RESULT,
                                "备份结果",
                                NotificationManager.IMPORTANCE_DEFAULT
                            ).apply { setShowBadge(false) }
                        )
                    }
                }
                val open = PendingIntent.getActivity(
                    context,
                    0,
                    Intent(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val n = NotificationCompat.Builder(context, CHANNEL_RESULT)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .build()
                manager.notify(RESULT_ID, n)
            }.onFailure { Log.w(TAG, "备份结果通知失败", it) }
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var lastTitle: String = "备份任务进行中"
    private var lastPercent: Int = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        releaseWakeLock()
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun refresh(title: String, percent: Int) {
        lastTitle = title
        lastPercent = percent.coerceIn(0, 100)
        if (startForegroundCompat(buildProgress(lastTitle, lastPercent))) {
            acquireWakeLock()
        } else {
            releaseWakeLock()
            if (instance === this) instance = null
            runCatching { stopSelf() }
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        runCatching {
            val manager = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val lock = manager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
            lock.setReferenceCounted(false)
            lock.acquire(WAKE_LOCK_TIMEOUT_MS)
            wakeLock = lock
        }.onFailure { Log.w(TAG, "无法获取备份唤醒锁", it) }
    }

    private fun releaseWakeLock() {
        val lock = wakeLock ?: return
        wakeLock = null
        runCatching { if (lock.isHeld) lock.release() }
            .onFailure { Log.w(TAG, "释放备份唤醒锁失败", it) }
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
        if (intent?.action == ACTION_CANCEL) {
            runCatching { BackupTaskManager.cancel() }
            return START_NOT_STICKY
        }
        lastTitle = intent?.getStringExtra("title").orEmpty().ifBlank { "备份任务进行中" }
        lastPercent = (intent?.getIntExtra("percent", 0) ?: 0).coerceIn(0, 100)
        ensureChannel()
        instance = this
        if (!startForegroundCompat(buildProgress(lastTitle, lastPercent))) {
            releaseWakeLock()
            instance = null
            stopSelf()
        } else {
            acquireWakeLock()
        }
        return START_NOT_STICKY
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_PROGRESS) != null) return
        val channel = NotificationChannel(
            CHANNEL_PROGRESS,
            "备份任务进度",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildProgress(title: String, percent: Int): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancel = PendingIntent.getService(
            this,
            3,
            Intent(this, BackupForegroundService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_PROGRESS)
            .setContentTitle(title)
            .setContentText("$percent%")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, percent, false)
            .addAction(NotificationCompat.Action(0, "取消", cancel))
            .build()
    }
}
