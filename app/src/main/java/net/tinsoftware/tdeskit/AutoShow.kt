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
        Store.status()
    }

    /** Android 10+ chỉ cho app nền mở màn hình khi có quyền "Hiện trên ứng dụng khác". */
    fun allowed(ctx: Context) = Build.VERSION.SDK_INT < 29 || Settings.canDrawOverlays(ctx)

    /** Ghi lại TV đã báo gì và có mở được không, để bảng chọn nói rõ đang vướng ở đâu. */
    fun note(ctx: Context, event: String?, result: String) {
        val e = ShareActivity.prefs(ctx).edit().putString("autoResult", result)
        if (event != null) e.putString("autoEvent", event).putLong("autoAt", System.currentTimeMillis())
        e.apply()
    }

    fun status(ctx: Context): String {
        val p = ShareActivity.prefs(ctx)
        val at = p.getLong("autoAt", 0)
        val lines = ArrayList<String>()
        lines += ctx.getString(if (!on(ctx)) R.string.auto_s_off else if (allowed(ctx)) R.string.auto_s_ok else R.string.auto_s_perm)
        if (on(ctx) && !allowed(ctx)) lines += "adb shell appops set ${ctx.packageName} SYSTEM_ALERT_WINDOW allow"
        if (!on(ctx)) return lines[0]
        if (at == 0L) lines += ctx.getString(R.string.auto_s_never)
        else lines += ctx.getString(
            when (p.getString("autoResult", "")) { "ok" -> R.string.auto_s_opened; "blocked" -> R.string.auto_s_blocked; else -> R.string.auto_s_wait },
            java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(at)),
            ctx.getString(when (p.getString("autoEvent", "")) { "boot" -> R.string.auto_e_boot; "test" -> R.string.auto_e_test; else -> R.string.auto_e_wake }))
        return lines.joinToString("\n\n")
    }

    fun test(ctx: Context) = start(ctx, "test")

    fun start(ctx: Context, event: String? = null) {
        if (!on(ctx)) return
        val i = Intent(ctx, WakeService::class.java).putExtra("event", event)
        runCatching { if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i) }
            .onFailure { Log.w("tDesKit", "autoshow: $it") }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        when (i.action) {
            Intent.ACTION_BOOT_COMPLETED, "android.intent.action.QUICKBOOT_POWERON" -> { AutoShow.start(ctx, "boot"); Family.start() }
            Intent.ACTION_MY_PACKAGE_REPLACED -> { AutoShow.start(ctx); Family.start() }
        }
    }
}

class WakeService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, i: Intent) {
            if (i.action == Intent.ACTION_SCREEN_OFF) {
                asleep(true)
                main.removeCallbacksAndMessages(null)
            } else {
                asleep(false)
                show("wake")
            }
        }
    }

    /** Ghi xuống đĩa: TV có thể đóng app lúc ngủ rồi mới dựng lại sau khi bật. */
    private fun asleep(v: Boolean) = ShareActivity.prefs(this).edit().putBoolean("autoAsleep", v).commit()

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
        update.post(::fresh)
    }

    /** Chạy nền thì cũng hỏi bản mới (Updater tự biết đã tới hạn chưa). */
    private val update = Handler(Looper.getMainLooper())
    private fun fresh() { Updater.tick(this); update.postDelayed(::fresh, 60_000) }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (!AutoShow.on(this)) stopSelf()
        else {
            val event = i?.getStringExtra("event")
            val awake = (getSystemService(POWER_SERVICE) as android.os.PowerManager).isInteractive
            if (event != null) { asleep(false); show(event) }
            else if (awake && ShareActivity.prefs(this).getBoolean("autoAsleep", false)) { asleep(false); show("wake") }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        update.removeCallbacksAndMessages(null)
        unregisterReceiver(screen)
        super.onDestroy()
    }

    /** Màn hình chính của TV thường mở sau và che mất: thử lại vài lần, rồi thôi để không tranh chỗ với người đang bấm remote. */
    private fun show(event: String) {
        main.removeCallbacksAndMessages(null)
        AutoShow.note(this, event, "")
        val times = when (event) { "boot" -> longArrayOf(1500, 6500, 13000); "test" -> longArrayOf(4000); else -> longArrayOf(700, 5700) }
        for (t in times) main.postDelayed({ AutoShow.note(this, null, if (PreviewActivity.visible) "ok" else "blocked") }, t + 3500)
        for (t in times) main.postDelayed({
            if (AutoShow.on(this) && !PreviewActivity.visible && !KaraokeActivity.visible && !ShareState.busy) runCatching {
                startActivity(Intent(this, PreviewActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }.onFailure { Log.w("tDesKit", "autoshow: $it") }
        }, t)
    }
}
