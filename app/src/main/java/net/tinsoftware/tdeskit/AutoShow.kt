package net.tinsoftware.tdeskit

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log

/**
 * "Hiện tTVKit khi mở TV" – tắt sẵn, bật trong bảng chọn trên TV.
 * TV khởi động: BootReceiver. TV ngủ rồi bật lại: hệ thống chỉ báo cho app đang chạy, nên cần WakeService sống nền (không mở cổng mạng).
 */
object AutoShow {
    fun on(ctx: Context) = ShareActivity.prefs(ctx).getBoolean("autoShow", false)

    fun set(ctx: Context, on: Boolean) {
        ShareActivity.prefs(ctx).edit().putBoolean("autoShow", on).apply()
        if (on) start(ctx) else ctx.stopService(Intent(ctx, WakeService::class.java))
        Store.changed()
    }

    /** Android 10+ chỉ cho app nền mở màn hình khi có quyền "Hiện trên ứng dụng khác". */
    fun allowed(ctx: Context) = Build.VERSION.SDK_INT < 29 || Settings.canDrawOverlays(ctx)

    fun start(ctx: Context, boot: Boolean = false) {
        if (!on(ctx)) return
        val i = Intent(ctx, WakeService::class.java).putExtra("boot", boot)
        runCatching { if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i) }
            .onFailure { Log.w("tDesKit", "autoshow: $it") }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        when (i.action) {
            Intent.ACTION_BOOT_COMPLETED, "android.intent.action.QUICKBOOT_POWERON" -> AutoShow.start(ctx, true)
            Intent.ACTION_MY_PACKAGE_REPLACED -> AutoShow.start(ctx)
        }
    }
}

class WakeService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var offAt = 0L
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, i: Intent) {
            if (i.action == Intent.ACTION_SCREEN_OFF) {
                offAt = SystemClock.elapsedRealtime()
                main.removeCallbacksAndMessages(null)
            } else if (offAt > 0) {
                offAt = 0
                show(700)
            }
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        @Suppress("DEPRECATION")
        val b = if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel("auto", getString(R.string.auto_title), NotificationManager.IMPORTANCE_MIN))
            Notification.Builder(this, "auto")
        } else Notification.Builder(this)
        val n = b.setSmallIcon(R.drawable.icon).setContentTitle(getString(R.string.auto_title)).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(1, n)
        registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) })
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (!AutoShow.on(this)) stopSelf()
        else if (i?.getBooleanExtra("boot", false) == true) show(1500)
        return START_STICKY
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        unregisterReceiver(screen)
        super.onDestroy()
    }

    /** Màn hình chính của TV thường mở sau và che mất: thử lại một lần, rồi thôi để không tranh chỗ với người đang bấm remote. */
    private fun show(delay: Long) {
        main.removeCallbacksAndMessages(null)
        for (t in longArrayOf(delay, delay + 5000)) main.postDelayed({
            if (AutoShow.on(this) && !PreviewActivity.visible && ShareState.state == "idle") runCatching {
                startActivity(Intent(this, PreviewActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }.onFailure { Log.w("tDesKit", "autoshow: $it") }
        }, t)
    }
}
