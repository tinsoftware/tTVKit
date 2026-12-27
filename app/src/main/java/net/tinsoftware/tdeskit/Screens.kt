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

    /** Màn hình có hiện PIN, tình trạng cập nhật. */
    protected open val status get() = true

    override fun onStart() {
        super.onStart()
        WebServer.acquire(applicationContext)
        Store.listen(reload)
        if (status) Store.watch(reload)
        render()
    }

    /** Màn hình có hiện quyền: trang Cài đặt của TV thường chỉ đè lên, không qua onStop / onStart, nên quay lại thì phải đọc lại. */
    protected open val reread get() = false
    private var left = false

    override fun onPause() { left = true; super.onPause() }

    override fun onResume() {
        super.onResume()
        Updater.shown()
        if (left && reread) render()
        left = false
    }

    override fun onStop() {
        Store.unlisten(reload)
        Store.unwatch(reload)
        WebServer.release()
        super.onStop()
    }
}

/** Xem thử toàn màn hình – sửa trên điện thoại thì TV đổi theo ngay. */
class PreviewActivity : ServedActivity() {
    override val status get() = false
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
            val fresh = event?.mode != mode
            event?.stop()
            event = LiveView(this, Store.shown, mode).also(::setContentView)
            if (fresh) event?.hint()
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
        if (mode.isNotEmpty()) {
            val name = when (k) {
                android.view.KeyEvent.KEYCODE_DPAD_LEFT -> "left"
                android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> "right"
                android.view.KeyEvent.KEYCODE_DPAD_UP -> "up"
                android.view.KeyEvent.KEYCODE_DPAD_DOWN -> "down"
                else -> ""
            }
            // giữ phím chỉ lặp khi chỉnh giờ, điểm; không để lỡ gọi liền nhiều số
            if (name.isNotEmpty()) { if (e?.repeatCount == 0 || mode == "timer" || mode == "score") event?.key(name); return true }
            if (isOk(k)) { if (e?.repeatCount == 0) e.startTracking(); return true }
            return super.onKeyDown(k, e)
        }
        if (k == android.view.KeyEvent.KEYCODE_DPAD_DOWN) { openApps(); return true }
        if (k == android.view.KeyEvent.KEYCODE_DPAD_UP && closeApps()) return true
        return super.onKeyDown(k, e)
    }

    private fun isOk(k: Int) = k == android.view.KeyEvent.KEYCODE_DPAD_CENTER || k == android.view.KeyEvent.KEYCODE_ENTER || k == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER

    override fun onKeyLongPress(k: Int, e: android.view.KeyEvent?): Boolean {
        val v = event
        if (v == null || !isOk(k) || v.mode == "wall") return super.onKeyLongPress(k, e)
        v.key("hold")
        return true
    }

    override fun onKeyUp(k: Int, e: android.view.KeyEvent?): Boolean {
        if (bar != null) return super.onKeyUp(k, e)
        event?.let {
            if (isOk(k)) { if (e?.isTracking == true && !e.isCanceled) it.key("ok"); return true }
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
    override val reread get() = true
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
        askUpdate()
        main.postDelayed(::watch, 2000)
    }

    private fun askUpdate() {
        if (!hasWindowFocus()) return
        val r = Updater.waiting(this) ?: return
        Updater.answer(r)
        android.app.AlertDialog.Builder(this).setTitle(getString(R.string.up_ready, r.version)).setMessage(R.string.up_ready_hint)
            .setPositiveButton(R.string.up_do) { _, _ -> Updater.now(this) }.setNegativeButton(R.string.up_later, null).show()
    }

    /** Tự cài không hỏi cần Android 12 và hai quyền; thiếu gì thì mở đúng trang đó. */
    private fun autoUpdate() {
        val on = Updater.autoOn(this)
        if (on && Updater.need(this).isEmpty()) { Updater.setAuto(this, false); return render() }
        Updater.setAuto(this, true)
        render()
        val need = Updater.need(this)
        if (need.isEmpty()) return
        val b = android.app.AlertDialog.Builder(this).setTitle(R.string.up_auto)
            .setNeutralButton(R.string.auto_turn_off) { _, _ -> Updater.setAuto(this, false); render() }
        when (need) {
            "old" -> b.setMessage(R.string.up_need_old).setPositiveButton(R.string.auto_keep, null)
            "install" -> b.setMessage(R.string.up_need_install).setPositiveButton(R.string.auto_grant) { _, _ ->
                val ok = listOf(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")), Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES), Intent(Settings.ACTION_SECURITY_SETTINGS))
                    .any { runCatching { startActivity(it) }.isSuccess }
                if (!ok) Toast.makeText(this, R.string.up_need_page, Toast.LENGTH_LONG).show()
            }
            else -> b.setMessage(R.string.up_need_over).setPositiveButton(R.string.auto_grant) { _, _ -> askOverlay() }
        }
        b.show()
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
        // đặt được thì trạng thái nằm ngay ở công tắc bên dưới
        if (!DreamSetting.allowed(this)) left.addView(ui.text(32, ui.bold, if (on) 0xFF4ADE80.toInt() else 0xFFFBBF24.toInt()).apply {
            setText(if (on) R.string.dream_on else R.string.dream_off)
        }, gap(26))

        val buttons = ArrayList<View>()
        var tint = 0
        var first = false
        // mỗi nhóm chức năng một màu biểu tượng, cách nhau một khoảng; nền nút giữ chung để ô đang chọn luôn nổi nhất
        fun group(color: Long) { tint = color.toInt(); first = buttons.isNotEmpty() }
        fun add(icon: Int, label: String, sw: Int = -1, act: () -> Unit) {
            val i = buttons.size
            val b = button(label, icon, tint, sw) { focus = i; act() }
            b.setOnFocusChangeListener { _, f -> if (f) focus = i }
            buttons += b
            left.addView(b, LinearLayout.LayoutParams(ui.px(700), ui.px(56)).apply { topMargin = ui.px(if (buttons.size == 1) 26 else if (first) 20 else 8) })
            first = false
        }
        fun add(icon: Int, label: Int, sw: Int = -1, act: () -> Unit) = add(icon, getString(label), sw, act)
        group(0xFF60A5FA) // xem ngay
        add(R.drawable.ic_tv, R.string.preview) { startActivity(Intent(this, PreviewActivity::class.java)) }
        add(R.drawable.ic_presentation, R.string.join) { startActivity(Intent(this, JoinActivity::class.java)) }
        add(R.drawable.ic_mic_vocal, R.string.karaoke) { startActivity(Intent(this, KaraokeActivity::class.java)) }
        val events = listOf("wheel" to R.string.ev_wheel, "queue" to R.string.ev_queue, "timer" to R.string.ev_timer, "score" to R.string.ev_score, "wall" to R.string.ev_wall)
        add(R.drawable.ic_party_popper, R.string.events) {
            android.app.AlertDialog.Builder(this).setTitle(R.string.events).setItems(events.map { getString(it.second) }.toTypedArray()) { _, i ->
                Live.openHere(events[i].first)
                startActivity(Intent(this, PreviewActivity::class.java))
            }.show()
        }
        group(0xFFFBBF24) // khi nào hiện, hiện gì
        if (DreamSetting.allowed(this)) {
            add(R.drawable.ic_moon, R.string.set_dream, if (on) 1 else 0) { attempt { if (on) DreamSetting.restore(this) else DreamSetting.set(this) } }
        }
        val vi = java.util.Locale.getDefault().language == "vi"
        val occ = Occasion.ALL.find { it.id == Store.config.occasion }
        add(R.drawable.ic_sparkles, getString(R.string.occasion, occ?.let { if (vi) it.vi else it.en } ?: getString(R.string.occasion_none))) {
            val names = listOf(getString(R.string.occasion_off)) + Occasion.ALL.map { if (vi) it.vi else it.en }
            android.app.AlertDialog.Builder(this).setTitle(R.string.occasion_title).setItems(names.toTypedArray()) { _, i ->
                Store.occasion(if (i == 0) "" else Occasion.ALL[i - 1].id)
                startActivity(Intent(this, PreviewActivity::class.java))
            }.show()
        }
        val auto = AutoShow.on(this)
        val may = AutoShow.allowed(this)
        add(R.drawable.ic_power, if (auto && !may) R.string.auto_need else R.string.auto_title, if (!auto) 0 else if (may) 1 else 2) {
            if (auto && may) { AutoShow.set(this, false); render() }
            else {
                AutoShow.set(this, true)
                render()
                val b = android.app.AlertDialog.Builder(this).setTitle(R.string.auto_title).setMessage(AutoShow.status(this))
                if (may) b.setPositiveButton(R.string.auto_test) { _, _ ->
                    AutoShow.test(this)
                    Toast.makeText(this, R.string.auto_testing, Toast.LENGTH_LONG).show()
                    runCatching { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }.setNegativeButton(R.string.auto_keep, null)
                else b.setPositiveButton(R.string.auto_grant) { _, _ -> askOverlay() }
                    .setNeutralButton(R.string.auto_turn_off) { _, _ -> AutoShow.set(this, false); render() }
                b.show()
            }
        }
        val fam = Family.active
        add(R.drawable.ic_users, R.string.fam_title, if (!fam) 0 else if (Family.overlay()) 1 else 2) { startActivity(Intent(this, FamilyActivity::class.java)) }
        group(0xFFC4B5FD) // màn hình chính
        add(R.drawable.ic_house, R.string.open_home) { startActivity(Intent(this, HomeActivity::class.java)) }
        val home = HomeSetting.enabled(this)
        add(R.drawable.ic_layout_grid, R.string.use_home, if (home) 1 else 0) {
            attempt { HomeSetting.set(this, !home) }
            if (!home) Toast.makeText(this, R.string.home_hint, Toast.LENGTH_LONG).show()
        }
        group(0xFF4ADE80) // cập nhật
        add(R.drawable.ic_refresh_cw, updateLabel()) { if (!Updater.busy) Updater.now(this) }
        add(R.drawable.ic_cloud_download, when (if (Updater.autoOn(this)) Updater.need(this) else "") { "" -> R.string.up_auto; "old" -> R.string.up_auto_old; else -> R.string.up_auto_need },
            if (!Updater.autoOn(this)) 0 else if (Updater.need(this) in listOf("", "old")) 1 else 2) { autoUpdate() }
        if (WebServer.paired(this)) {
            group(0xFFF87171) // gỡ bỏ
            add(R.drawable.ic_unplug, R.string.forget) {
                // con không được tự ngắt điện thoại của bố mẹ
                if (Family.timeOn && Family.pinSet && System.currentTimeMillis() > Family.openTill) {
                    Toast.makeText(this, R.string.fam_forget, Toast.LENGTH_LONG).show()
                    startActivity(Intent(this, FamilyActivity::class.java))
                } else attempt { WebServer.forget(this) }
            }
        }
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

    private fun button(label: String, icon: Int, tint: Int, sw: Int, act: () -> Unit) = ui.text(30, ui.bold).apply {
        text = label
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        setPadding(ui.px(24), 0, ui.px(24), 0)
        setCompoundDrawables(getDrawable(icon)!!.mutate().apply { setBounds(0, 0, ui.px(32), ui.px(32)) }, null, null, null)
        if (sw >= 0) contentDescription = label + ", " + getString(if (sw == 0) R.string.sw_off else R.string.sw_on)
        compoundDrawablePadding = ui.px(20)
        compoundDrawableTintList = android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()), intArrayOf(Color.WHITE, tint))
        background = focusable(ui, 16, 0xFF1E293B.toInt(), 0xFF2563EB.toInt())
        if (sw >= 0) {
            setPadding(ui.px(24), 0, ui.px(110), 0)
            foreground = SwitchMark(ui, sw)
        }
        isFocusable = true
        isFocusableInTouchMode = false
        setOnClickListener { act() }
    }
}

/** Công tắc ở mép phải một dòng: 0 tắt, 1 bật, 2 đã bật nhưng còn thiếu quyền. */
private class SwitchMark(private val ui: Ui, private val state: Int) : android.graphics.drawable.Drawable() {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    override fun draw(cv: android.graphics.Canvas) {
        val w = ui.px(60).toFloat()
        val h = ui.px(32).toFloat()
        val r = h / 2
        val x = bounds.right - ui.px(24) - w
        val y = bounds.exactCenterY() - r
        paint.color = longArrayOf(0xFF94A3B8, 0xFF22C55E, 0xFFF59E0B)[state].toInt()
        cv.drawRoundRect(x, y, x + w, y + h, r, r, paint)
        paint.color = Color.WHITE
        cv.drawCircle(if (state == 0) x + r else x + w - r, y + r, r - ui.px(4), paint)
    }
    override fun setAlpha(a: Int) {}
    override fun setColorFilter(f: android.graphics.ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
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
        header.addView(ui.name(c, 46, ui.head, ink, 145).apply { maxLines = 1 }, LinearLayout.LayoutParams(0, -2, 1f))
        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
        val clock = ui.shadow(ui.text(72, ui.head, Color.parseColor(c.clockColor)))
        val date = ui.shadow(ui.text(28, ui.bold, c.softColor()))
        ui.style(clock, c.clockText, true, 72, 100, if (c.clock24) "00:00" else "00:00 AM", 620)
        ui.style(date, c.dateText, false, 28, 100, Dates.LONG_EN, 620)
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
