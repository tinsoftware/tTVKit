package net.tinsoftware.tdeskit

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/** Chạy nền khi "Gia đình" đang bật: nhận lệnh trong mạng nhà, đếm giờ, hiện tin nhắn và màn khóa đè lên app đang xem. */
class FamilyService : Service() {
    companion object {
        /** Bản đang chạy, chỉ dùng ở luồng giao diện. */
        var live: FamilyService? = null
            private set
    }

    private val main = Handler(Looper.getMainLooper())
    private val back = HandlerThread("tdk-family").apply { start() }
    private val work = Handler(back.looper)
    private lateinit var power: PowerManager
    private var lastTick = 0L
    private var lastSave = 0L
    private var updAt = 0L
    var dreaming = false
        private set
    private var offView: OffView? = null
    private var lockShown = ""
    private var lockAt = 0L
    private var lock: LockView? = null
    private var guard: View? = null
    private var msg: Family.Msg? = null
    private var msgView: MessageView? = null
    private var msgEnd = 0L
    private var banner: View? = null
    private var overAt = 0L
    private var focusFor = ""
    private val noFocus = AudioManager.OnAudioFocusChangeListener { }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_DREAMING_STARTED -> dreaming = true
                Intent.ACTION_DREAMING_STOPPED -> dreaming = false
                Intent.ACTION_SCREEN_OFF -> { Family.save(); dreaming = false; Power.screenOff(); Family.changed() }
                Intent.ACTION_SCREEN_ON -> { lockAt = SystemClock.elapsedRealtime(); Power.screenOn(); Family.changed() }
            }
            sync()
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        live = this
        power = getSystemService(POWER_SERVICE) as PowerManager
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        @Suppress("DEPRECATION")
        val b = if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel("family", getString(R.string.fam_title), NotificationManager.IMPORTANCE_MIN))
            Notification.Builder(this, "family")
        } else Notification.Builder(this)
        val n = b.setSmallIcon(R.drawable.icon).setContentTitle(getString(R.string.fam_running)).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(2, n)
        registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_ON).apply {
            addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_DREAMING_STARTED); addAction(Intent.ACTION_DREAMING_STOPPED)
        })
        WebServer.acquire(applicationContext, false)
        Sounds.init(applicationContext)
        lastTick = SystemClock.elapsedRealtime()
        tick()
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (!Family.active) stopSelf() else Remote.start()
        return START_STICKY
    }

    override fun onDestroy() {
        live = null
        Remote.stop()
        main.removeCallbacksAndMessages(null)
        back.quitSafely()
        unregisterReceiver(screen)
        msg?.let { Family.mark(it.id, "closed") }
        listOf(lock, guard, msgView, banner, offView).forEach(::drop)
        audio("")
        Family.save()
        WebServer.release(false)
        super.onDestroy()
    }

    // ── vòng lặp ──

    private fun tick() {
        val now = SystemClock.elapsedRealtime()
        // máy bận hoặc TV vừa ngủ dậy: không cộng cả quãng nghỉ vào giờ xem
        val dt = (now - lastTick).coerceIn(0, 3000)
        lastTick = now
        if (Family.timeOn) {
            if (Family.usage()) work.post(::look) else fg = ""
            Family.nowApp = if (awake()) label(fg) else ""
            Family.watching = awake() && !dreaming && counts()
            for (e in Family.tick(System.currentTimeMillis(), dt)) remind(e)
            if (now - lastSave > 15_000) { lastSave = now; Family.save() }
        } else { Family.watching = false; Family.nowApp = "" }
        sync()
        if (now - updAt > 60_000) { updAt = now; Updater.tick(this) }
        main.postDelayed(::tick, 1000)
    }

    private fun awake() = power.isInteractive

    private fun counts(): Boolean {
        if (fg.isEmpty()) return !App.visible
        return fg != packageName && fg !in homes && fg !in sensitive && fg !in Family.clock.rules.free
    }

    // ── app đang mở ──

    @Volatile private var fg = ""
    private var seenTo = 0L
    /** Cài đặt của TV và phần cài / gỡ app: vào đây là tắt được quyền hoặc gỡ app này. */
    private val sensitive by lazy {
        val launcher = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        (packagesOf(Intent(Settings.ACTION_SETTINGS)) - setOfNotNull(launcher)) +
            setOf("com.android.tv.settings", "com.android.settings", "com.android.packageinstaller", "com.google.android.packageinstaller")
    }
    /** Màn hình chính không tính giờ. Cài đặt của Android cũng khai là màn hình chính (chỉ dùng lúc khởi động) nên phải loại ra. */
    private val homes by lazy { packagesOf(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)) - packageName - sensitive }
    private val labels = HashMap<String, String>()

    private fun packagesOf(i: Intent) = packageManager.queryIntentActivities(i, 0).map { it.activityInfo.packageName }.toSet()

    private fun label(pkg: String): String = if (pkg.isEmpty() || pkg in homes) "" else labels.getOrPut(pkg) {
        runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
    }

    private fun look() {
        val now = System.currentTimeMillis()
        val from = if (seenTo == 0L || seenTo > now) now - 6 * 3600_000 else seenTo - 2000
        val m = getSystemService(USAGE_STATS_SERVICE) as UsageStatsManager
        val ev = runCatching { m.queryEvents(from, now) }.getOrNull() ?: return
        val e = UsageEvents.Event()
        var last = fg
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            @Suppress("DEPRECATION")
            if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) last = e.packageName
        }
        seenTo = now
        fg = last
    }

    // ── lớp hiện đè ──

    private fun show(v: View, focus: Boolean, gravity: Int = Gravity.FILL, w: Int = -1, h: Int = -1, y: Int = 0): Boolean {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
        val flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            if (focus) 0 else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return runCatching {
            wm.addView(v, WindowManager.LayoutParams(w, h, type, flags, PixelFormat.TRANSLUCENT).apply { this.gravity = gravity; this.y = y; title = "tDesKit" })
        }.onFailure { Log.w("tDesKit", "overlay: $it") }.isSuccess
    }

    private fun drop(v: View?) { if (v != null) runCatching { (getSystemService(WINDOW_SERVICE) as WindowManager).removeViewImmediate(v) } }

    /** Dừng tiếng app đang phát: [why] "lock" giữ tới khi mở khóa, "msg" trả lại sau khi tin nhắn đóng. */
    @Suppress("DEPRECATION")
    private fun audio(why: String) {
        if (why == focusFor) return
        focusFor = why
        val a = getSystemService(AUDIO_SERVICE) as AudioManager
        if (why.isEmpty()) a.abandonAudioFocus(noFocus)
        else a.requestAudioFocus(noFocus, AudioManager.STREAM_MUSIC, if (why == "lock") AudioManager.AUDIOFOCUS_GAIN else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
    }

    fun home() {
        runCatching { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Log.w("tDesKit", "home: $it") }
    }

    /** Cho màn hình khớp với trạng thái hiện tại. */
    fun sync() {
        if (!Family.active) { stopSelf(); return }
        syncLock()
        syncGuard()
        syncMsg()
        syncOff()
        if (Family.timeOn && !Family.canLock() && Family.clock.reason(System.currentTimeMillis()).isNotEmpty()) over()
    }

    /** Nhắc một phút trước khi hẹn giờ tắt TV; bấm OK thì xem tiếp. */
    private fun syncOff() {
        val at = Power.offAt
        if (at == 0L) { drop(offView); offView = null; return }
        val left = at - SystemClock.elapsedRealtime()
        if (left <= 0) { drop(offView); offView = null; Power.off(); return }
        if (offView == null && lock == null && Family.overlay()) {
            if (dreaming) return
            val v = OffView(this) { Power.keep() }
            if (show(v, true)) { offView = v; Sounds.play("ding") }
        }
        offView?.left(((left + 999) / 1000).toInt())
    }

    private fun syncLock() {
        val now = System.currentTimeMillis()
        val why = Family.lockReason(now)
        val t = SystemClock.elapsedRealtime()
        if (why.isEmpty()) {
            if (lock != null) { drop(lock); lock = null; audio(if (msgView != null && msg?.important == true) "msg" else "") }
            lockShown = ""
            return
        }
        if (!awake()) return
        if (lock == null) {
            val v = LockView(this, this)
            if (!show(v, true)) return
            lock = v
            lockAt = t
            audio("lock")
            // về màn hình chính để app đang phát dừng hẳn; khóa thử thì không đụng tới phim đang xem
            if (why != "test") home()
            // tin nhắn đang hiện phải nằm trên màn khóa
            msgView?.let { drop(it); show(it, true) }
        }
        lock?.update(why)
        lockShown = why
        val off = Family.clock.rules.offAfter
        if (why != "test" && off > 0 && msgView == null && t - maxOf(lockAt, lock?.touched ?: 0) > off * 60_000L) { lockAt = t; Family.screenOff() }
    }

    private fun syncGuard() {
        val now = System.currentTimeMillis()
        val need = Family.timeOn && Family.clock.rules.guard && Family.canLock() && lock == null && awake() &&
            fg in sensitive && now > Family.openTill && !Family.clock.parent(now)
        if (!need) { if (guard != null) { drop(guard); guard = null } }
        else if (guard == null) {
            val v = GuardView(this, { Family.openTill = System.currentTimeMillis() + Family.OPEN; sync() }, { fg = ""; home(); drop(guard); guard = null })
            if (show(v, true)) guard = v
        }
    }

    // ── tin nhắn ──

    private fun syncMsg() {
        val m = msg
        if (m != null) {
            val left = msgEnd - SystemClock.elapsedRealtime()
            if (Family.closed(m.id)) endMsg("closed") else if (left <= 0) endMsg("done") else msgView?.left(((left + 999) / 1000).toInt())
        }
        if (msg != null || !Family.overlay() || !awake()) return
        val n = Family.waiting() ?: return
        // màn hình chờ nằm trên mọi lớp: đánh thức TV thì tin mới thấy được
        if (dreaming) wake()
        val v = MessageView(this, n, if (Family.timeOn) Family.clock.usedMs else -1) { endMsg("seen") }
        if (!show(v, true)) return
        msg = n
        msgView = v
        msgEnd = SystemClock.elapsedRealtime() + n.sec * 1000L
        Family.mark(n.id, "show")
        if (n.important && lock == null) audio("msg")
        Sounds.play(if (n.important) "end" else "ding")
        v.left(n.sec)
    }

    private fun endMsg(state: String) {
        val m = msg ?: return
        msg = null
        drop(msgView)
        msgView = null
        Family.mark(m.id, state)
        if (lock == null) audio("")
        if (state != "closed" && m.after.isNotEmpty()) {
            home()
            if (m.after == "off") Family.screenOff()
        }
        main.post { sync() }
    }

    private fun wake() = Power.wake()

    // ── nhắc nhở ──

    private fun remind(e: String) {
        if (lock != null || !Family.overlay()) return
        val w = Words(this)
        when (e) {
            "warn10" -> toast(w.get(R.string.fam_warn, 10), 10)
            "warn2" -> { Sounds.play("ding"); toast(w.get(R.string.fam_warn, 2), 15) }
            "break" -> toast(w.get(R.string.fam_break), 20)
        }
    }

    /** Hết giờ mà chưa khóa được (chưa đặt mã): 5 phút nhắc một lần. */
    private fun over() {
        val t = SystemClock.elapsedRealtime()
        if (!Family.watching || !Family.overlay() || overAt != 0L && t - overAt < 300_000) return
        overAt = t
        Sounds.play("ding")
        toast(Words(this).get(R.string.fam_over), 15)
    }

    private fun toast(text: String, sec: Int) {
        drop(banner)
        val v = bannerView(this, text)
        banner = v
        if (!show(v, false, Gravity.TOP or Gravity.CENTER_HORIZONTAL, -2, -2, Ui(this).px(50))) { banner = null; return }
        main.postDelayed({ if (banner === v) { drop(v); banner = null } }, sec * 1000L)
    }
}
