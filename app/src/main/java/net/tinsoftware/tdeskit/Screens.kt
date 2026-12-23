package net.tinsoftware.tdeskit

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Color
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.dreams.DreamService
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Dịch vụ màn hình chờ của Android. */
class BrandDream : DreamService() {
    private var view: SaverView? = null
    private val reload = { show() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        isScreenBright = true
        Store.listen(reload)
        show()
    }

    private fun show() {
        view?.stop()
        view = SaverView(this, Store.shown).also { setContentView(it) }
    }

    override fun onDetachedFromWindow() {
        Store.unlisten(reload)
        view?.stop()
        view = null
        super.onDetachedFromWindow()
    }
}

/** Màn hình của app khi mở: trang chỉnh qua điện thoại chạy chừng nào còn một màn hình loại này đang hiện. */
abstract class ServedActivity : Activity() {
    private val reload = { render() }

    abstract fun render()

    override fun onStart() {
        super.onStart()
        WebServer.acquire(applicationContext)
        Store.listen(reload)
        render()
    }

    override fun onResume() {
        super.onResume()
        Updater.shown()
    }

    override fun onStop() {
        Store.unlisten(reload)
        WebServer.release()
        super.onStop()
    }
}

/** Xem thử toàn màn hình – sửa trên điện thoại thì TV đổi theo ngay. */
class PreviewActivity : ServedActivity() {
    private var tip: Toast? = null
    private var view: SaverView? = null
    private var event: LiveView? = null
    private var call: View? = null
    private var mode = ""
    private val live = { liveChanged() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onResume() {
        super.onResume()
        visible = true
    }

    override fun onPause() {
        visible = false
        super.onPause()
    }

    companion object {
        /** Đang ở trước mặt người xem (AutoShow hỏi để không mở chồng). */
        @Volatile
        var visible = false
            private set
        private var callSeen = 0
    }

    override fun onStart() {
        Sounds.init(applicationContext)
        Live.listen(live)
        super.onStart()
        announce()
        bell(null)
    }

    /** Chuông lúc đếm giờ vừa về 0, dù đang chiếu màn hình nào. */
    private fun bell(last: Int?) {
        val s = Live.timerLeft()
        if (s != null && last != null && s <= 0 && last > 0 && Live.timerRun) Sounds.play("end")
        main.postDelayed({ bell(s) }, 500)
    }

    private fun liveChanged() {
        if (Live.mode != mode) render() else event?.changed()
        announce()
    }

    /** Số mới được gọi: chuông, đọc số, và hiện ô lớn nếu đang chiếu màn hình thường. */
    private fun announce() {
        if (Live.callId == callSeen) return
        callSeen = Live.callId
        val c = Store.shown
        val en = c.lang == "en"
        Sounds.play("ding")
        if (Live.voice) {
            Voice.init(this, en)
            val t = Live.callText(en)
            main.postDelayed({ Voice.say(t) }, 1500)
        }
        if (mode == "queue") return
        dropCall()
        val v = CallCard(this, c)
        call = v
        addContentView(v, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        main.postDelayed({ if (call === v) dropCall() }, 11_000)
    }

    private fun dropCall() {
        call?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
        call = null
    }

    private var bar: View? = null
    private var hinted = false
    private val main = Handler(Looper.getMainLooper())

    override fun render() {
        val open = bar != null
        view?.stop()
        view = null
        mode = Live.mode
        if (mode.isNotEmpty()) {
            closeApps()
            dropCall()
            // chỉ sửa hồ sơ thì không dựng lại giữa lúc vòng đang quay
            if (event?.mode == mode && Live.spinning) return
            event?.stop()
            event = LiveView(this, Store.shown, mode).also(::setContentView)
            return
        }
        event?.stop()
        event = null
        bar = null
        val v = SaverView(this, Store.shown)
        view = v
        setContentView(FrameLayout(this).apply { addView(v, FrameLayout.LayoutParams(-1, -1)) })
        if (open) openApps() else if (!hinted) hint()
    }

    /** Nhắc cách mở app, chỉ khi vừa vào màn hình này. */
    private fun hint() {
        hinted = true
        val ui = Ui(this)
        val t = ui.text(26, ui.bold).apply {
            setText(R.string.apps_hint)
            background = ui.box(0xD90F172A.toInt(), 30)
            setPadding(ui.px(30), ui.px(14), ui.px(30), ui.px(14))
        }
        addContentView(t, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = ui.px(14) })
        main.postDelayed({ t.animate().alpha(0f).setDuration(600).start() }, 5000)
    }

    /** Hàng app ở đáy màn hình: trái / phải chọn, OK mở, Back hoặc mũi tên lên đóng. */
    private fun openApps() {
        if (bar != null) return
        val c = Store.config
        val ui = Ui(this, c.font)
        val apps = Apps.chosen(Apps.list(this), c.homeApps)
        val row = LinearLayout(this).apply { clipChildren = false; clipToPadding = false; setPadding(ui.px(96), ui.px(26), ui.px(96), ui.px(34)) }
        for (a in apps) row.addView(appTile(this, ui, Color.parseColor(c.accent), a.label, a) { Apps.open(this, a.pkg) },
            LinearLayout.LayoutParams(ui.px(240), ui.px(196)).apply { marginEnd = ui.px(22) })
        val s = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFocusable = false
            clipChildren = false
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xB30B1220.toInt(), 0xF20B1220.toInt()))
            addView(row)
        }
        bar = s
        addContentView(s, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        s.translationY = ui.px(260).toFloat()
        s.animate().translationY(0f).setDuration(180).start()
        row.getChildAt(0)?.requestFocus()
    }

    private fun closeApps(): Boolean {
        val b = bar ?: return false
        bar = null
        (b.parent as? android.view.ViewGroup)?.removeView(b)
        return true
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (mode.isNotEmpty()) Live.act(org.json.JSONObject().put("op", "show").put("mode", "")) else if (!closeApps()) @Suppress("DEPRECATION") super.onBackPressed() }

    override fun onKeyDown(k: Int, e: android.view.KeyEvent?): Boolean {
        if (mode.isNotEmpty()) return super.onKeyDown(k, e)
        if (k == android.view.KeyEvent.KEYCODE_DPAD_DOWN) { openApps(); return true }
        if (k == android.view.KeyEvent.KEYCODE_DPAD_UP && closeApps()) return true
        return super.onKeyDown(k, e)
    }

    override fun onKeyUp(k: Int, e: android.view.KeyEvent?): Boolean {
        if (bar != null) return super.onKeyUp(k, e)
        event?.let {
            if (k == android.view.KeyEvent.KEYCODE_DPAD_CENTER || k == android.view.KeyEvent.KEYCODE_ENTER || k == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER) { it.ok(); return true }
            return super.onKeyUp(k, e)
        }
        if (k == android.view.KeyEvent.KEYCODE_DPAD_CENTER || k == android.view.KeyEvent.KEYCODE_ENTER ||
            k == android.view.KeyEvent.KEYCODE_MENU) { finish(); return true }
        // mũi tên trái / phải: chuyển nhanh giữa các bố cục mẫu
        if (k == android.view.KeyEvent.KEYCODE_DPAD_LEFT || k == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) {
            // đang theo lịch phát thì đổi bố cục gốc cũng không thấy gì – nói rõ thay vì im lặng
            if (Schedule.now(Store.config, java.util.Calendar.getInstance()).isNotEmpty()) {
                tip?.cancel()
                tip = Toast.makeText(this, R.string.by_schedule, Toast.LENGTH_LONG).also { it.show() }
                return true
            }
            val (p, own) = Preset.step(Store.config, Store.own, k == android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
            Store.own = own
            Store.save(p.apply(Store.config))
            tip?.cancel()
            tip = Toast.makeText(this, if (java.util.Locale.getDefault().language == "vi") p.vi else p.en, Toast.LENGTH_SHORT).also { it.show() }
            return true
        }
        return super.onKeyUp(k, e)
    }

    override fun onStop() {
        view?.stop()
        view = null
        event?.stop()
        event = null
        Live.unlisten(live)
        main.removeCallbacksAndMessages(null)
        dropCall()
        closeApps()
        super.onStop()
    }
}

/** Đặt / khôi phục màn hình chờ – cần quyền WRITE_SECURE_SETTINGS cấp một lần qua ADB. */
object DreamSetting {
    private const val KEY = "screensaver_components"
    const val GRANT = "adb shell pm grant net.tinsoftware.tdeskit android.permission.WRITE_SECURE_SETTINGS"

    private fun mine(ctx: Context) = ComponentName(ctx, BrandDream::class.java)

    fun active(ctx: Context): Boolean = runCatching {
        Settings.Secure.getString(ctx.contentResolver, KEY)
            ?.split(',')?.firstOrNull()?.let(ComponentName::unflattenFromString) == mine(ctx)
    }.getOrDefault(false)

    fun allowed(ctx: Context) =
        ctx.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED

    fun set(ctx: Context) {
        val r = ctx.contentResolver
        val p = ctx.getSharedPreferences("dream", 0)
        if (!active(ctx)) {
            p.edit().putString("old", Settings.Secure.getString(r, KEY)?.takeUnless { it.startsWith("net.tinsoftware.ttvkit/") })
                .putString("oldOn", Settings.Secure.getString(r, "screensaver_enabled")).apply()
        }
        Settings.Secure.putString(r, KEY, mine(ctx).flattenToString())
        Settings.Secure.putString(r, "screensaver_enabled", "1")
    }

    fun restore(ctx: Context) {
        val r = ctx.contentResolver
        val p = ctx.getSharedPreferences("dream", 0)
        Settings.Secure.putString(r, KEY, p.getString("old", null))
        p.getString("oldOn", null)?.let { Settings.Secure.putString(r, "screensaver_enabled", it) }
    }
}

object HomeSetting {
    private fun alias(ctx: Context) = ComponentName(ctx, "net.tinsoftware.tdeskit.HomeAlias")
    fun enabled(ctx: Context) =
        ctx.packageManager.getComponentEnabledSetting(alias(ctx)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    fun set(ctx: Context, on: Boolean) = ctx.packageManager.setComponentEnabledSetting(
        alias(ctx),
        if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        PackageManager.DONT_KILL_APP,
    )
}

class MainActivity : ServedActivity() {
    private lateinit var ui: Ui
    private var focus = 0
    private val main = Handler(Looper.getMainLooper())
    private var shown: String? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        // đã soạn tTVKit thì mở app từ màn hình chính TV là hiện luôn; bấm Back / OK để ra bảng chọn này
        if (b == null && intent.action == Intent.ACTION_MAIN && Store.configured)
            startActivity(Intent(this, PreviewActivity::class.java))
    }

    override fun onStart() {
        super.onStart()
        watch()
    }

    override fun onStop() {
        main.removeCallbacksAndMessages(null)
        super.onStop()
    }

    /** TV vừa bật thường nối mạng chậm vài giây: có địa chỉ mới thì vẽ lại mã QR. */
    private fun watch() {
        if (WebServer.url() != shown) render()
        Updater.tick(this)
        main.postDelayed(::watch, 2000)
    }

    override fun render() {
        ui = Ui(this)
        val root = LinearLayout(this).apply {
            setBackgroundColor(0xFF0F172A.toInt())
            setPadding(ui.px(110), ui.px(70), ui.px(110), ui.px(60))
        }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val name = LinearLayout(this)
        name.addView(ui.text(60, ui.head, 0xFFFDE047.toInt()).apply { text = "t" })
        name.addView(ui.text(60, ui.head, 0xFF3D9BFF.toInt()).apply { text = "DesKit" })
        left.addView(name)
        left.addView(ui.text(30, ui.body, 0xFFCBD5E1.toInt()).apply { setText(R.string.tagline) }, gap(10))

        val on = DreamSetting.active(this)
        left.addView(ui.text(32, ui.bold, if (on) 0xFF4ADE80.toInt() else 0xFFFBBF24.toInt()).apply {
            setText(if (on) R.string.dream_on else R.string.dream_off)
        }, gap(26))

        val buttons = ArrayList<View>()
        fun add(label: String, act: () -> Unit) {
            val i = buttons.size
            val b = button(label) { focus = i; act() }
            b.setOnFocusChangeListener { _, f -> if (f) focus = i }
            buttons += b
            left.addView(b, LinearLayout.LayoutParams(ui.px(700), ui.px(56)).apply { topMargin = ui.px(8) })
        }
        fun add(label: Int, act: () -> Unit) = add(getString(label), act)
        add(R.string.preview) { startActivity(Intent(this, PreviewActivity::class.java)) }
        add(R.string.join) { startActivity(Intent(this, JoinActivity::class.java)) }
        if (DreamSetting.allowed(this)) {
            if (on) add(R.string.restore_dream) { attempt { DreamSetting.restore(this) } }
            else add(R.string.set_dream) { attempt { DreamSetting.set(this) } }
        }
        val vi = java.util.Locale.getDefault().language == "vi"
        val occ = Occasion.ALL.find { it.id == Store.config.occasion }
        add(getString(R.string.occasion, occ?.let { if (vi) it.vi else it.en } ?: getString(R.string.occasion_none))) {
            val names = listOf(getString(R.string.occasion_off)) + Occasion.ALL.map { if (vi) it.vi else it.en }
            android.app.AlertDialog.Builder(this).setTitle(R.string.occasion_title).setItems(names.toTypedArray()) { _, i ->
                Store.occasion(if (i == 0) "" else Occasion.ALL[i - 1].id)
                startActivity(Intent(this, PreviewActivity::class.java))
            }.show()
        }
        add(if (!AutoShow.on(this)) R.string.auto_off else if (AutoShow.allowed(this)) R.string.auto_on else R.string.auto_need) {
            val on2 = AutoShow.on(this)
            val b = android.app.AlertDialog.Builder(this).setTitle(R.string.auto_title).setMessage(AutoShow.status(this))
            val turn = android.content.DialogInterface.OnClickListener { _, _ ->
                AutoShow.set(this, !on2)
                if (!on2 && !AutoShow.allowed(this)) askOverlay()
            }
            if (on2) b.setNeutralButton(R.string.auto_turn_off, turn) else b.setPositiveButton(R.string.auto_turn_on, turn)
            if (on2 && !AutoShow.allowed(this)) b.setPositiveButton(R.string.auto_grant) { _, _ -> askOverlay() }
            else if (on2) b.setPositiveButton(R.string.auto_test) { _, _ ->
                AutoShow.test(this)
                Toast.makeText(this, R.string.auto_testing, Toast.LENGTH_LONG).show()
                runCatching { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            b.show()
        }
        add(R.string.open_home) { startActivity(Intent(this, HomeActivity::class.java)) }
        if (HomeSetting.enabled(this)) add(R.string.stop_home) { attempt { HomeSetting.set(this, false) } }
        else add(R.string.use_home) {
            attempt { HomeSetting.set(this, true) }
            Toast.makeText(this, R.string.home_hint, Toast.LENGTH_LONG).show()
        }
        add(updateLabel()) { if (!Updater.busy) Updater.now(this) }
        add(getString(if (Updater.autoOn(this)) R.string.up_auto_on else R.string.up_auto_off)) { Updater.setAuto(this, !Updater.autoOn(this)) }
        if (WebServer.paired(this)) add(R.string.forget) { attempt { WebServer.forget(this) } }
        if (!on && !DreamSetting.allowed(this)) {
            left.addView(ui.text(24, ui.body, 0xFFCBD5E1.toInt()).apply {
                setText(R.string.need_adb); setLineSpacing(0f, 1.2f)
            }, gap(18))
            left.addView(ui.text(20, ui.bold, 0xFF93C5FD.toInt()).apply { text = DreamSetting.GRANT; setLineSpacing(0f, 1.2f) }, gap(8))
        }
        root.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFocusable = false; addView(left) },
            LinearLayout.LayoutParams(0, -1, 1f))

        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = ui.box(0xFF1E293B.toInt(), 28)
            val p = ui.px(44)
            setPadding(p, p, p, p)
        }
        val url = WebServer.url()
        shown = url
        if (url == null) {
            right.addView(ui.text(34, ui.bold).apply { setText(R.string.no_net); gravity = Gravity.CENTER; setLineSpacing(0f, 1.2f) })
        } else {
            right.addView(ui.text(36, ui.bold).apply { setText(R.string.scan); gravity = Gravity.CENTER })
            right.addView(ui.qr("$url/#${WebServer.pin}", 380), gap(30))
            right.addView(ui.text(28, ui.body, 0xFFCBD5E1.toInt()).apply { setText(R.string.scan_or); gravity = Gravity.CENTER }, gap(30))
            right.addView(ui.text(36, ui.bold, 0xFF93C5FD.toInt()).apply { text = url }, gap(10))
            right.addView(ui.text(44, ui.head, 0xFFFDE047.toInt()).apply {
                text = getString(R.string.pin) + "  " + WebServer.pin.chunked(3).joinToString(" ")
            }, gap(26))
        }
        root.addView(right, LinearLayout.LayoutParams(ui.px(700), -1).apply { marginStart = ui.px(80) })
        setContentView(root)
        buttons[focus.coerceAtMost(buttons.size - 1)].requestFocus()
    }

    private fun updateLabel(): String = when (Updater.state) {
        "checking" -> getString(R.string.up_checking)
        "downloading" -> getString(R.string.up_downloading, Updater.percent)
        "installing", "confirm" -> getString(R.string.up_installing)
        "error" -> getString(R.string.up_title, BuildConfig.VERSION_NAME) + " · " + getString(Updater.message(Updater.error))
        else -> Updater.latest?.let { getString(R.string.up_new, it.version) } ?: getString(R.string.up_check, BuildConfig.VERSION_NAME)
    }

    private fun gap(v: Int) = LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.px(v) }

    /** Nhiều TV bỏ trang cấp quyền này: báo rõ kèm lệnh ADB, không im lặng. */
    private fun askOverlay() {
        val ok = listOf(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")), Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
            .any { runCatching { startActivity(it) }.isSuccess }
        if (ok) Toast.makeText(this, R.string.auto_hint, Toast.LENGTH_LONG).show()
        else android.app.AlertDialog.Builder(this).setTitle(R.string.auto_title).setMessage(getString(R.string.auto_no_page) + "\n\n" + AutoShow.status(this)).show()
    }

    private fun attempt(f: () -> Unit) {
        val e = runCatching(f).exceptionOrNull()
        Toast.makeText(this, if (e == null) getString(R.string.done) else getString(R.string.failed, e.message), Toast.LENGTH_LONG).show()
        render()
    }

    private fun button(label: String, act: () -> Unit) = ui.text(30, ui.bold).apply {
        text = label
        gravity = Gravity.CENTER_VERTICAL
        setPadding(ui.px(34), 0, ui.px(34), 0)
        background = focusable(ui, 16, 0xFF1E293B.toInt(), 0xFF2563EB.toInt())
        isFocusable = true
        isFocusableInTouchMode = false
        setOnClickListener { act() }
    }
}

internal fun focusable(ui: Ui, radius: Int, normal: Int, focused: Int) = StateListDrawable().apply {
    addState(intArrayOf(android.R.attr.state_focused), ui.box(focused, radius, Color.WHITE))
    addState(intArrayOf(android.R.attr.state_pressed), ui.box(focused, radius))
    addState(intArrayOf(), ui.box(normal, radius))
}

data class TvApp(val pkg: String, val label: String, val info: ResolveInfo)

object Apps {
    fun list(ctx: Context): List<TvApp> {
        val pm = ctx.packageManager
        fun q(cat: String) = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(cat), 0)
        return (q(Intent.CATEGORY_LEANBACK_LAUNCHER) + q(Intent.CATEGORY_LAUNCHER))
            .filter { it.activityInfo.packageName != ctx.packageName }
            .distinctBy { it.activityInfo.packageName }
            .map { TvApp(it.activityInfo.packageName, it.loadLabel(pm).toString(), it) }
            .sortedBy { it.label.lowercase() }
    }

    fun open(a: Activity, pkg: String) {
        val i = a.packageManager.getLeanbackLaunchIntentForPackage(pkg) ?: a.packageManager.getLaunchIntentForPackage(pkg)
        runCatching { a.startActivity(i) }
    }

    /** Theo đúng thứ tự người dùng chọn; chưa chọn app nào thì hiện tất cả. */
    fun chosen(all: List<TvApp>, pick: List<String>): List<TvApp> =
        if (pick.isEmpty()) all else pick.mapNotNull { p -> all.find { it.pkg == p } }
}

/** Màn hình chính mang thương hiệu: logo, đồng hồ, lưới ứng dụng. */
class HomeActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private var bg: BackgroundView? = null
    private val reload = { render() }

    override fun onStart() {
        super.onStart()
        Store.listen(reload)
        render()
    }

    override fun onStop() {
        Store.unlisten(reload)
        main.removeCallbacksAndMessages(null)
        bg?.stop()
        bg = null
        super.onStop()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // đang là màn hình chính thì nút Back không thoát ra ngoài
        if (!HomeSetting.enabled(this)) @Suppress("DEPRECATION") super.onBackPressed()
    }

    private fun render() {
        main.removeCallbacksAndMessages(null)
        bg?.stop()
        val c = Store.config
        val ui = Ui(this, c.font)
        val ink = Color.parseColor(c.textColor)
        val root = FrameLayout(this)
        bg = BackgroundView(this, c, c.backFiles(Store.mediaFiles())).also { root.addView(it, FrameLayout.LayoutParams(-1, -1)) }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.px(96), ui.px(60), ui.px(96), 0)
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        if (Store.logo.exists()) Ui.logo(Store.logo, c, ui.px(420), ui.px(120))?.let {
            header.addView(ImageView(this).apply {
                setImageBitmap(it); scaleType = ImageView.ScaleType.FIT_START; adjustViewBounds = true
            }, LinearLayout.LayoutParams(-2, ui.px(120)).apply { marginEnd = ui.px(30) })
        }
        header.addView(ui.shadow(ui.text(46, ui.head, ink)).apply { text = c.company; maxLines = 1 }, LinearLayout.LayoutParams(0, -2, 1f))
        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
        val clock = ui.shadow(ui.text(72, ui.head, Color.parseColor(c.clockColor)))
        val date = ui.shadow(ui.text(28, ui.bold, c.softColor()))
        right.addView(clock, LinearLayout.LayoutParams(-2, -2))
        right.addView(date, LinearLayout.LayoutParams(-2, -2))
        header.addView(right)
        col.addView(header, LinearLayout.LayoutParams(-1, ui.px(140)))
        fun time() {
            val t = java.util.Calendar.getInstance()
            clock.text = Dates.clock(t.get(java.util.Calendar.HOUR_OF_DAY), t.get(java.util.Calendar.MINUTE), c.clock24)
            date.text = Dates.date(t, c.lang)
            main.postDelayed(::time, 1000)
        }
        time()

        val accent = Color.parseColor(c.accent)
        val rows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            setPadding(ui.px(10), ui.px(30), 0, ui.px(60))
        }
        val tiles = ArrayList<View>()
        val apps = Apps.chosen(Apps.list(this), c.homeApps)
        val settings = Intent(Settings.ACTION_SETTINGS)
        for (a in apps) tiles += appTile(this, ui, accent, a.label, a) { Apps.open(this, a.pkg) }
        val settingsPkg = packageManager.resolveActivity(settings, 0)?.activityInfo?.packageName
        if (apps.none { it.pkg == settingsPkg }) tiles += appTile(this, ui, accent, getString(R.string.tv_settings), null, R.drawable.ic_settings) {
            runCatching { startActivity(settings) }
        }
        tiles += appTile(this, ui, accent, getString(R.string.customize), null, R.drawable.ic_palette) {
            startActivity(Intent(this, MainActivity::class.java))
        }
        for (line in tiles.chunked(5)) {
            val row = LinearLayout(this).apply { clipChildren = false }
            for (v in line) row.addView(v, LinearLayout.LayoutParams(ui.px(320), ui.px(250)).apply { marginEnd = ui.px(24) })
            rows.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.px(18) })
        }
        col.addView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipChildren = false
            isFocusable = false
            addView(rows)
        }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = ui.px(40) })
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        tiles.first().requestFocus()
    }
}

/** Ô app: ảnh bìa (hoặc biểu tượng) + tên, phóng nhẹ khi được chọn. */
internal fun appTile(ctx: Context, ui: Ui, accent: Int, label: String, app: TvApp?, icon: Int = 0, act: () -> Unit): View {
    val card = FrameLayout(ctx)
    val banner = app?.info?.activityInfo?.let { runCatching { it.loadBanner(ctx.packageManager) }.getOrNull() }
    val img = ImageView(ctx)
    if (banner != null) {
        img.setImageDrawable(banner)
        img.scaleType = ImageView.ScaleType.CENTER_CROP
        card.addView(img, FrameLayout.LayoutParams(-1, -1))
    } else {
        if (app != null) img.setImageDrawable(app.info.loadIcon(ctx.packageManager)) else img.setImageResource(icon)
        card.addView(img, FrameLayout.LayoutParams(ui.px(96), ui.px(96), Gravity.CENTER))
    }
    card.background = ui.box(0xB31E293B.toInt(), 16)
    card.clipToOutline = true
    val name: TextView = ui.shadow(ui.text(26, ui.bold)).apply {
        text = label; gravity = Gravity.CENTER_HORIZONTAL; maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }
    return LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        isFocusable = true
        contentDescription = label
        addView(card, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(name, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.px(18) })
        setOnClickListener { act() }
        setOnFocusChangeListener { v, f ->
            card.foreground = if (f) ui.box(Color.TRANSPARENT, 16, accent) else null
            v.animate().scaleX(if (f) 1.07f else 1f).scaleY(if (f) 1.07f else 1f).setDuration(120).start()
        }
    }
}
