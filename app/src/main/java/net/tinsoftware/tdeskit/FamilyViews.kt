package net.tinsoftware.tdeskit

import android.annotation.SuppressLint
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Calendar
import java.util.Locale

/** Chữ trên lớp hiện đè theo ngôn ngữ của màn hình tTVKit; bảng chọn trong app ([tv]) theo ngôn ngữ của TV. */
class Words(ctx: Context, tv: Boolean = false) {
    private val c = if (tv) ctx else ctx.createConfigurationContext(Configuration(ctx.resources.configuration).apply { setLocale(Locale(if (Store.config.lang == "en") "en" else "vi")) })
    fun get(id: Int, vararg a: Any): String = if (a.isEmpty()) c.getString(id) else c.getString(id, *a)

    /** 95 phút → "1 giờ 35 phút" */
    fun span(min: Int): String = when {
        min < 60 -> get(R.string.fam_min, min)
        min % 60 == 0 -> get(R.string.fam_hour, min / 60)
        else -> get(R.string.fam_hour, min / 60) + " " + get(R.string.fam_min, min % 60)
    }
}

private fun LinearLayout.put(v: View, top: Int = 0, w: Int = -2, h: Int = -2) = addView(v, LinearLayout.LayoutParams(w, h).apply { topMargin = top })

internal fun pill(ui: Ui, label: String, color: Int = 0xFF1E293B.toInt(), act: () -> Unit): TextView = ui.text(32, ui.bold).apply {
    text = label
    gravity = Gravity.CENTER
    maxLines = 1
    ellipsize = TextUtils.TruncateAt.END
    setPadding(ui.px(36), ui.px(16), ui.px(36), ui.px(16))
    background = focusable(ui, 18, color, 0xFF2563EB.toInt())
    isFocusable = true
    setOnClickListener { act() }
}

/** Dòng nhắc nhỏ ở mép trên, không cướp phím của app đang xem. */
fun bannerView(ctx: Context, text: String): View {
    val ui = Ui(ctx, Store.shown.font)
    return ui.text(34, ui.bold).apply {
        this.text = text
        gravity = Gravity.CENTER
        maxWidth = ui.px(1300)
        setPadding(ui.px(44), ui.px(20), ui.px(44), ui.px(20))
        background = ui.box(0xF20B1220.toInt(), 40, 0xFFFBBF24.toInt())
    }
}

/** Bàn phím số cho remote: chọn bằng mũi tên hoặc bấm phím số. [check] trả về câu báo lỗi, null = xong. */
@SuppressLint("ViewConstructor")
class PinPad(ctx: Context, private val ui: Ui, private val w: Words, title: String, private val check: (String) -> String?) : LinearLayout(ctx) {
    private val head = ui.text(40, ui.bold)
    private val dots = ui.text(64, ui.bold, 0xFFFDE047.toInt())
    private val note = ui.text(28, ui.body, 0xFFFCA5A5.toInt())
    private var typed = ""
    private val first: View

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        background = ui.box(0xF80F172A.toInt(), 32, 0xFF334155.toInt())
        setPadding(ui.px(56), ui.px(40), ui.px(56), ui.px(44))
        put(head)
        head.text = title
        head.gravity = Gravity.CENTER
        head.maxWidth = ui.px(760)
        put(dots, ui.px(14))
        put(note, ui.px(4))
        note.gravity = Gravity.CENTER
        note.minHeight = ui.px(38)
        note.maxWidth = ui.px(760)
        var mid: View? = null
        for (line in listOf("123", "456", "789", "<0")) {
            val row = LinearLayout(ctx)
            for (ch in line) {
                val b = pill(ui, if (ch == '<') w.get(R.string.fam_erase) else "$ch") { press(ch) }
                b.setPadding(0, 0, 0, 0)
                if (ch == '5') mid = b
                row.addView(b, LayoutParams(ui.px(if (ch == '<') 246 else 118), ui.px(78)).apply { setMargins(ui.px(5), ui.px(5), ui.px(5), ui.px(5)) })
            }
            // xóa rộng hai ô, số 0 ở cột cuối: hàng nào cũng dài bằng nhau
            put(row)
        }
        first = mid!!
        show()
    }

    fun ask(title: String) { head.text = title; typed = ""; show() }
    fun focus() { first.requestFocus() }

    private fun show() { dots.text = (0 until 4).joinToString("  ") { if (it < typed.length) "●" else "○" } }

    fun press(ch: Char) {
        if (ch == '<') typed = typed.dropLast(1) else if (typed.length < 4) typed += ch
        note.text = ""
        show()
        if (typed.length == 4) {
            val p = typed
            typed = ""
            check(p)?.let { note.text = it }
            show()
        }
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val d = when (e.keyCode) { in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> '0' + (e.keyCode - KeyEvent.KEYCODE_0); in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> '0' + (e.keyCode - KeyEvent.KEYCODE_NUMPAD_0); KeyEvent.KEYCODE_DEL -> '<'; else -> null }
        if (d != null) { if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) press(d); return true }
        return super.dispatchKeyEvent(e)
    }

    companion object {
        /** Hỏi mã của bố mẹ; đúng thì gọi [ok]. */
        fun login(ctx: Context, ui: Ui, w: Words, ok: () -> Unit) = PinPad(ctx, ui, w, w.get(R.string.fam_pin_ask)) { p ->
            try {
                Family.login(p)
                Family.openTill = System.currentTimeMillis() + Family.OPEN
                ok()
                null
            } catch (e: Family.Bad) { w.get(if (e.code == 429) R.string.fam_pin_wait else R.string.fam_pin_bad) }
        }
    }
}

/** Màn khóa: chiếu kín, nhận hết phím trừ phím màn hình chính (bấm thì vẫn bị che). */
@SuppressLint("ViewConstructor")
class LockView(private val ctx: Context, private val s: FamilyService) : FrameLayout(ctx) {
    private val c = Store.shown
    private val ui = Ui(ctx, c.font)
    private val w = Words(ctx)
    private val ink = Color.parseColor(c.textColor)
    private val clock = ui.shadow(ui.text(120, ui.head, Color.parseColor(c.clockColor)))
    private val title = ui.shadow(ui.text(64, ui.head, ink))
    private val sub = ui.shadow(ui.text(34, ui.body, c.softColor()))
    private val info = ui.shadow(ui.text(32, ui.bold, 0xFFFDE047.toInt()))
    private val buttons = LinearLayout(ctx)
    private var panel: View? = null
    private var state = ""
    private var why = ""
    /** Lần bấm phím gần nhất: đang có người thao tác thì chưa tắt màn hình. */
    var touched = 0L; private set

    init {
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.parseColor(c.color1), Color.parseColor(c.color2)))
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(ui.px(140), 0, ui.px(140), 0) }
        if (Store.logo.exists()) Ui.logo(Store.logo, c, ui.px(460), ui.px(130))?.let {
            col.put(ImageView(ctx).apply { setImageBitmap(it); scaleType = ImageView.ScaleType.FIT_CENTER }, 0, ui.px(460), ui.px(130))
        }
        col.put(clock, ui.px(34))
        listOf(title, sub, info).forEach { it.gravity = Gravity.CENTER }
        col.put(title, ui.px(30))
        col.put(sub, ui.px(18))
        col.put(info, ui.px(22))
        info.minHeight = ui.px(42)
        col.put(buttons, ui.px(26))
        addView(col, LayoutParams(-1, -2, Gravity.CENTER))
        isFocusableInTouchMode = true
    }

    fun update(reason: String) {
        val t = Calendar.getInstance()
        val now = Dates.clock(t.get(Calendar.HOUR_OF_DAY), t.get(Calendar.MINUTE), c.clock24)
        if (clock.text.toString() != now) clock.text = now
        val a = Family.clock.ask
        val key = "$reason|${a?.state}|${a?.at}|${Family.clock.canAsk()}|${Family.clock.rules.hashCode()}"
        if (key == state) return
        state = key
        val r = Family.clock.rules
        // vừa chuyển lý do (bố mẹ khóa, tới giờ ngủ): đóng bảng đang mở
        if (reason != why) { why = reason; close() }
        title.text = w.get(when (reason) { "bed" -> R.string.fam_l_bed; "manual" -> R.string.fam_l_manual; "test" -> R.string.fam_l_test; else -> R.string.fam_l_time })
        sub.text = if (reason == "test") w.get(R.string.fam_l_test_sub) else r.lockText.ifEmpty { w.get(if (reason == "bed") R.string.fam_l_bed_sub else R.string.fam_l_sub) }
        info.text = when (a?.state) {
            "wait" -> w.get(R.string.fam_ask_wait)
            "no" -> w.get(R.string.fam_ask_no)
            else -> ""
        }
        if (panel != null) return
        fill()
    }

    private fun fill() {
        val r = Family.clock.rules
        buttons.removeAllViews()
        fun add(id: Int, color: Int = 0xCC1E293B.toInt(), act: () -> Unit) =
            buttons.addView(pill(ui, w.get(id), color, act), LinearLayout.LayoutParams(-2, -2).apply { setMargins(ui.px(12), ui.px(6), ui.px(12), ui.px(6)) })
        if (why == "test") add(R.string.fam_b_close) { Family.endTest() }
        else {
            if (Family.clock.canAsk()) {
                add(R.string.fam_b_ask) { Family.askFor("", 15) }
                if (r.choreList().isNotEmpty()) add(R.string.fam_b_chore, act = ::chores)
            }
            add(R.string.fam_b_parent, act = ::parents)
        }
        buttons.getChildAt(0)?.requestFocus()
    }

    private fun open(v: View) {
        close()
        panel = v
        buttons.removeAllViews()
        addView(FrameLayout(ctx).apply { setBackgroundColor(0xB3000000.toInt()); addView(v, LayoutParams(-2, -2, Gravity.CENTER)); tag = "panel" }, LayoutParams(-1, -1))
    }

    private fun close(): Boolean {
        val had = panel != null
        panel = null
        findViewWithTag<View>("panel")?.let(::removeView)
        return had
    }

    private fun menu(head: String, items: List<Pair<String, () -> Unit>>): View = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        background = ui.box(0xF80F172A.toInt(), 32, 0xFF334155.toInt())
        setPadding(ui.px(56), ui.px(40), ui.px(56), ui.px(48))
        put(ui.text(40, ui.bold).apply { text = head; gravity = Gravity.CENTER; maxWidth = ui.px(900) })
        for ((i, x) in items.withIndex()) put(pill(ui, x.first) { x.second() }, ui.px(if (i == 0) 28 else 12), ui.px(820))
    }.also { v -> v.post { v.getChildAt(1)?.requestFocus() } }

    private fun chores() = open(menu(w.get(R.string.fam_chore_pick), Family.clock.rules.choreList().map { (n, m) ->
        (n + "  ·  +" + w.span(m)) to { close(); Family.askFor(n, m); fill() }
    }))

    private fun parents() {
        val p = PinPad.login(ctx, ui, w) {
            fun act(op: String, min: Int) = Family.act(org.json.JSONObject().put("op", op).put("min", min))
            open(menu(w.get(R.string.fam_p_title), listOf(
                w.get(R.string.fam_p_add, w.span(15)) to { act("grant", 15); Unit },
                w.get(R.string.fam_p_add, w.span(30)) to { act("grant", 30); Unit },
                w.get(R.string.fam_p_add, w.span(60)) to { act("grant", 60); Unit },
                w.get(R.string.fam_p_parent) to { act("parent", 120); Unit },
                w.get(R.string.fam_p_set) to {
                    act("parent", 10)
                    ctx.startActivity(Intent(ctx, FamilyActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                })))
        }
        open(p)
        p.post { p.focus() }
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        touched = SystemClock.elapsedRealtime()
        if (e.keyCode == KeyEvent.KEYCODE_BACK) {
            if (e.action == KeyEvent.ACTION_UP) { if (close()) fill() else if (why == "test") Family.endTest() }
            return true
        }
        val used = super.dispatchKeyEvent(e)
        // mũi tên trả lại cho hệ thống để chuyển nút; phím phát / tìm kiếm thì chặn, kẻo phim chạy tiếp sau màn khóa
        return used || e.keyCode !in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT && e.keyCode !in KeyEvent.KEYCODE_VOLUME_UP..KeyEvent.KEYCODE_VOLUME_DOWN && e.keyCode != KeyEvent.KEYCODE_VOLUME_MUTE
    }
}

/** Che Cài đặt của TV cho tới khi nhập đúng mã. */
@SuppressLint("ViewConstructor")
class GuardView(ctx: Context, ok: () -> Unit, private val back: () -> Unit) : FrameLayout(ctx) {
    init {
        val ui = Ui(ctx)
        val w = Words(ctx)
        setBackgroundColor(0xFF0B1220.toInt())
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        col.put(ui.text(34, ui.body, 0xFFCBD5E1.toInt()).apply { text = w.get(R.string.fam_guard); gravity = Gravity.CENTER; maxWidth = ui.px(1200) })
        val p = PinPad.login(ctx, ui, w, ok)
        col.put(p, ui.px(30))
        addView(col, LayoutParams(-2, -2, Gravity.CENTER))
        p.post { p.focus() }
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.keyCode == KeyEvent.KEYCODE_BACK) { if (e.action == KeyEvent.ACTION_UP) back(); return true }
        return super.dispatchKeyEvent(e)
    }
}

/** Tin nhắn của bố mẹ, chiếu kín màn hình. OK hoặc Back = đã xem. */
@SuppressLint("ViewConstructor")
class MessageView(ctx: Context, m: Family.Msg, usedMs: Long, private val seen: () -> Unit) : FrameLayout(ctx) {
    private val ui = Ui(ctx, Store.shown.font)
    private val w = Words(ctx)
    private val born = SystemClock.elapsedRealtime()
    private val timer = ui.text(30, ui.bold)
    private val off = m.after.isNotEmpty()

    init {
        val c = Store.shown
        val acc = if (m.important) 0xFFFBBF24.toInt() else Color.parseColor(c.accent)
        setBackgroundColor(0xE6050A14.toInt())
        val p = ui.px(60)
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = ui.box(0xFF0F1E3D.toInt(), 40, acc)
            setPadding(p, ui.px(44), p, ui.px(44))
        }
        val top = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
        val who = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        who.addView(ui.text(46, ui.bold, acc).apply { text = m.from.ifEmpty { w.get(R.string.fam_m_from) }; maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        val line = listOfNotNull(if (m.important) w.get(R.string.fam_m_important) else null, if (usedMs >= 0) w.get(R.string.fam_m_used, w.span((usedMs / 60_000).toInt())) else null)
        if (line.isNotEmpty()) who.put(ui.text(28, ui.body, 0xFFCBD5E1.toInt()).apply { text = line.joinToString("  ·  ") }, ui.px(8))
        top.addView(who, LinearLayout.LayoutParams(0, -2, 1f))
        timer.setPadding(ui.px(30), ui.px(14), ui.px(30), ui.px(14))
        timer.background = ui.box(0xFF1E3A6E.toInt(), 30)
        top.addView(timer)
        card.put(top, 0, -1)
        val pic = if (m.photo) runCatching { BitmapFactory.decodeFile(Family.photo(m.id).path) }.getOrNull() else null
        val size = if (pic == null) (if (m.text.length <= 40) 96 else if (m.text.length <= 110) 72 else 54) else if (m.text.length <= 60) 52 else 38
        val text = ui.text(size, ui.bold).apply { text = m.text; gravity = Gravity.CENTER; setLineSpacing(0f, 1.15f); maxLines = if (pic == null) 8 else 3; ellipsize = TextUtils.TruncateAt.END }
        if (pic == null) card.addView(text, LinearLayout.LayoutParams(-1, 0, 1f))
        else {
            if (m.text.isNotEmpty()) card.put(text, ui.px(24), -1)
            card.addView(ImageView(ctx).apply { setImageBitmap(pic); scaleType = ImageView.ScaleType.FIT_CENTER }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = ui.px(24) })
        }
        card.put(ui.text(28, ui.body, 0xFF94A3B8.toInt()).apply { setText(w.get(R.string.fam_m_ok)); gravity = Gravity.CENTER }, ui.px(24), -1)
        val g = ui.px(56)
        addView(card, LayoutParams(-1, -1).apply { setMargins(g, g, g, g) })
        isFocusable = true
        isFocusableInTouchMode = true
        requestFocus()
    }

    fun left(sec: Int) { timer.text = w.get(if (off) R.string.fam_m_off else R.string.fam_m_left, "%d:%02d".format(sec / 60, sec % 60)) }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val ok = e.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || e.keyCode == KeyEvent.KEYCODE_ENTER || e.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER || e.keyCode == KeyEvent.KEYCODE_BACK
        // vừa hiện ra thì chưa nhận phím: con đang bấm dở cho app khác
        if (ok && e.action == KeyEvent.ACTION_UP && SystemClock.elapsedRealtime() - born > 2000) seen()
        // phím âm lượng vẫn dùng được
        return ok || e.keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT || super.dispatchKeyEvent(e)
    }
}

/** "TV sắp tắt": phần còn lại của màn hình vẫn xem được. OK hoặc Back = xem tiếp. */
@SuppressLint("ViewConstructor")
class OffView(ctx: Context, private val keep: () -> Unit) : FrameLayout(ctx) {
    private val ui = Ui(ctx, Store.shown.font)
    private val w = Words(ctx)
    private val born = SystemClock.elapsedRealtime()
    private val line = ui.text(44, ui.bold).apply { gravity = Gravity.CENTER }

    init {
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = ui.box(0xF20B1220.toInt(), 40, 0xFFFBBF24.toInt())
            setPadding(ui.px(60), ui.px(28), ui.px(60), ui.px(28))
        }
        left(60)
        line.maxLines = 1
        col.addView(line, LinearLayout.LayoutParams(-2, -2))
        col.put(ui.text(30, ui.body, 0xFFCBD5E1.toInt()).apply { text = w.get(R.string.pw_keep); gravity = Gravity.CENTER }, ui.px(8))
        addView(col, LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = ui.px(70) })
        isFocusable = true
        isFocusableInTouchMode = true
        requestFocus()
    }

    fun left(sec: Int) { line.text = w.get(R.string.pw_soon, sec) }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val ok = e.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || e.keyCode == KeyEvent.KEYCODE_ENTER || e.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER || e.keyCode == KeyEvent.KEYCODE_BACK
        // vừa hiện ra thì chưa nhận phím: có thể đang bấm dở cho app khác
        if (ok && e.action == KeyEvent.ACTION_UP && SystemClock.elapsedRealtime() - born > 1500) keep()
        return ok || super.dispatchKeyEvent(e)
    }
}

/** Phần Gia đình trong bảng chọn của app: bật tắt, cấp quyền, đặt mã, hạn mức. Chỉnh kỹ hơn thì dùng điện thoại hoặc PC. */
class FamilyActivity : ServedActivity() {
    private lateinit var ui: Ui
    private lateinit var w: Words
    private var inside = false
    private var pad: PinPad? = null
    private var focus = 0
    private var newPin = ""

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        // vừa nhập mã ở màn khóa thì vào thẳng
        inside = !Family.pinSet || System.currentTimeMillis() < Family.openTill
    }

    override val reread get() = true
    private var usageAsked = false

    override fun onResume() {
        super.onResume()
        if (!usageAsked) return
        usageAsked = false
        // TV có khi ghi nhận quyền chậm một nhịp: chờ rồi mới xem lại
        window.decorView.postDelayed({
            if (isFinishing) return@postDelayed
            if (inside && pad == null) rows()
            if (!Family.usage()) android.app.AlertDialog.Builder(this).setTitle(R.string.fam_perm_usage)
                .setMessage(getString(R.string.fam_usage_still, Family.usageMode())).setPositiveButton(android.R.string.ok, null).show()
        }, 1500)
    }

    override fun onStop() {
        // rời màn hình này để cấp quyền rồi quay lại thì chưa hỏi lại
        inside = inside && System.currentTimeMillis() < Family.openTill
        super.onStop()
    }

    override fun render() {
        ui = Ui(this)
        w = Words(this, true)
        paired()
        if (pad != null && Family.pinSet && !inside) return
        if (pad != null && inside) return
        if (Family.pinSet && !inside) { gate(); return }
        rows()
    }

    private fun full(v: PinPad) {
        pad = v
        setContentView(FrameLayout(this).apply { setBackgroundColor(0xFF0F172A.toInt()); addView(v, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)) })
        v.focus()
    }

    private fun gate() = full(PinPad.login(this, ui, w) { inside = true; pad = null; rows() })

    private fun askPin() {
        newPin = ""
        lateinit var p: PinPad
        p = PinPad(this, ui, w, getString(R.string.fam_pin_new)) { v ->
            if (newPin.isEmpty()) { newPin = v; p.ask(getString(R.string.fam_pin_again)); null }
            else if (newPin != v) { newPin = ""; p.ask(getString(R.string.fam_pin_new)); getString(R.string.fam_pin_diff) }
            else {
                Family.setPin(v)
                Family.openTill = System.currentTimeMillis() + Family.OPEN
                inside = true
                pad = null
                Toast.makeText(this, R.string.done, Toast.LENGTH_SHORT).show()
                rows()
                null
            }
        }
        full(p)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (pad != null && inside) { pad = null; rows() } else @Suppress("DEPRECATION") super.onBackPressed()
    }

    private fun rows() {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.put(ui.text(52, ui.head).apply { setText(R.string.fam_title) })
        col.put(ui.text(28, ui.body, 0xFFCBD5E1.toInt()).apply { setText(R.string.fam_intro); setLineSpacing(0f, 1.2f) }, ui.px(8), ui.px(1500))
        val views = ArrayList<View>()
        fun head(id: Int) = col.put(ui.text(28, ui.bold, 0xFF93C5FD.toInt()).apply { setText(id) }, ui.px(24))
        fun row(label: String, value: String, color: Int = 0xFFFDE047.toInt(), side: ((Int) -> Unit)? = null, act: () -> Unit) {
            val i = views.size
            val v = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = focusable(ui, 16, 0xFF1E293B.toInt(), 0xFF2563EB.toInt())
                setPadding(ui.px(28), 0, ui.px(28), 0)
                isFocusable = true
                contentDescription = "$label, $value"
                addView(ui.text(30, ui.bold).apply { text = label; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(ui.text(30, ui.bold, color).apply { text = if (side == null) value else "‹  $value  ›" })
                setOnClickListener { focus = i; act() }
                setOnFocusChangeListener { _, f -> if (f) focus = i }
                if (side != null) setOnKeyListener { _, k, e ->
                    val d = if (k == KeyEvent.KEYCODE_DPAD_LEFT) -1 else if (k == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else 0
                    if (d != 0 && e.action == KeyEvent.ACTION_DOWN) { focus = i; side(d) }
                    d != 0
                }
            }
            views += v
            col.put(v, ui.px(8), ui.px(1500), ui.px(62))
        }
        val yes = 0xFF4ADE80.toInt()
        val no = 0xFFFBBF24.toInt()
        val grey = 0xFF94A3B8.toInt()
        fun sw(id: Int, on: Boolean, act: () -> Unit) = row(getString(id), getString(if (on) R.string.sw_on else R.string.sw_off), if (on) yes else grey, null, act)
        fun need(id: Int, ok: Boolean, act: () -> Unit) = row(getString(id), getString(if (ok) R.string.fam_ok else R.string.auto_grant), if (ok) yes else no, null) { if (!ok) act() }

        sw(R.string.fam_msg, Family.msgOn) { Family.setMsg(!Family.msgOn); rows() }
        sw(R.string.fam_time, Family.timeOn) { Family.setTime(!Family.timeOn); rows() }
        head(R.string.fam_perm)
        need(R.string.fam_perm_over, Family.overlay()) { ask(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "SYSTEM_ALERT_WINDOW") }
        need(R.string.fam_perm_usage, Family.usage()) { usageAsked = true; ask(Settings.ACTION_USAGE_ACCESS_SETTINGS, "GET_USAGE_STATS") }
        need(R.string.fam_perm_admin, Family.admin()) {
            Family.openTill = System.currentTimeMillis() + Family.OPEN
            runCatching {
                startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, Family.adminName)
                    .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, getString(R.string.fam_admin_why)))
            }.onFailure { tell("adb shell dpm set-active-admin --user 0 $packageName/.FamilyAdmin") }
        }
        head(R.string.fam_remote)
        sw(R.string.fam_remote_sw, Remote.on) { Remote.set(!Remote.on); Family.start(); rows() }
        if (Remote.on) {
            row(getString(R.string.fam_remote_pair), getString(if (Remote.online) R.string.fam_remote_ok else R.string.fam_remote_wait), if (Remote.online) yes else no) { pairPhone() }
            for (d in Remote.list()) row(d.name, getString(R.string.fam_remote_used, java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(d.at))), grey) {
                android.app.AlertDialog.Builder(this).setTitle(d.name).setMessage(R.string.fam_remote_del)
                    .setPositiveButton(R.string.fam_remote_drop) { _, _ -> Remote.forget(d.id) }.setNegativeButton(R.string.auto_keep, null).show()
            }
        }
        head(R.string.pw_title)
        val left = if (Power.sleepAt > 0) ((Power.sleepAt - System.currentTimeMillis() + 59_999) / 60_000).toInt() else 0
        row(getString(R.string.pw_sleep), if (left <= 0) getString(R.string.sw_off) else w.span(left), if (left > 0) yes else grey, side = { d ->
            val steps = listOf(0, 15, 30, 60, 90, 120)
            Power.sleep(if (d > 0) steps.firstOrNull { it > left } ?: 0 else steps.lastOrNull { it < left } ?: if (left == 0) 120 else 0)
            Family.start(); rows()
        }) {}
        sw(R.string.pw_plan, Power.plan.active) {
            if (Power.plan.list.isEmpty()) Toast.makeText(this, R.string.pw_plan_none, Toast.LENGTH_LONG).show()
            else { Power.setPlan(Power.plan.copy(on = !Power.plan.on)); Family.start(); rows() }
        }
        Power.plan.takeIf { it.active }?.next(System.currentTimeMillis())?.let { (at, r) ->
            col.put(ui.text(26, ui.body, 0xFFCBD5E1.toInt()).apply {
                text = getString(if (r.on) R.string.pw_next_on else R.string.pw_next_off, java.text.SimpleDateFormat("EEE HH:mm", java.util.Locale.getDefault()).format(java.util.Date(at)))
            }, ui.px(8), ui.px(1500))
        }
        if (Power.active && !Family.admin()) col.put(ui.text(26, ui.body, no).apply { setText(R.string.pw_admin) }, ui.px(8), ui.px(1500))
        head(R.string.fam_rules)
        row(getString(R.string.fam_pin), getString(if (Family.pinSet) R.string.fam_pin_change else R.string.fam_pin_none), if (Family.pinSet) yes else no) { askPin() }
        if (Family.timeOn) {
            val r = Family.clock.rules
            fun lim(v: Int) = if (v == 0) getString(R.string.fam_nolimit) else w.span(v)
            fun step(v: Int, d: Int, by: Int, max: Int) = (v + d * by).coerceIn(0, max)
            row(getString(R.string.fam_work), lim(r.workMin), side = { Family.setRules(r.copy(workMin = step(r.workMin, it, 15, 720))); rows() }) {}
            row(getString(R.string.fam_rest), lim(r.restMin), side = { Family.setRules(r.copy(restMin = step(r.restMin, it, 15, 720))); rows() }) {}
            row(getString(R.string.fam_every), if (r.breakEvery == 0) getString(R.string.sw_off) else w.span(r.breakEvery), side = { Family.setRules(r.copy(breakEvery = step(r.breakEvery, it, 5, 120))); rows() }) {}
            sw(R.string.fam_bed, r.bed) { Family.setRules(r.copy(bed = !r.bed)); rows() }
            if (r.bed) {
                fun shift(t: String, d: Int) = ((FamilyRules.minutes(t) + d * 15 + 1440) % 1440).let { "%02d:%02d".format(it / 60, it % 60) }
                row(getString(R.string.fam_bed_from), r.bedFrom, side = { Family.setRules(r.copy(bedFrom = shift(r.bedFrom, it))); rows() }) {}
                row(getString(R.string.fam_bed_to), r.bedTo, side = { Family.setRules(r.copy(bedTo = shift(r.bedTo, it))); rows() }) {}
            }
            sw(R.string.fam_guard_sw, r.guard) { Family.setRules(r.copy(guard = !r.guard)); rows() }
            row(getString(R.string.fam_test), "") { act("test") }
            row(getString(R.string.fam_p_parent), if (Family.clock.parent(System.currentTimeMillis())) getString(R.string.sw_on) else "", yes) {
                act("parent", if (Family.clock.parent(System.currentTimeMillis())) 0 else 120)
            }
        }
        if (Family.active || Family.admin()) row(getString(R.string.fam_off), "", no) { act("off") }
        val url = WebServer.url()
        col.put(ui.text(26, ui.body, 0xFFCBD5E1.toInt()).apply {
            text = getString(R.string.fam_more, url ?: "–", WebServer.pin.chunked(3).joinToString(" ")); setLineSpacing(0f, 1.2f)
        }, ui.px(24), ui.px(1500))
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            isFocusable = false
            setBackgroundColor(0xFF0F172A.toInt())
            setPadding(ui.px(210), ui.px(50), ui.px(210), ui.px(40))
            clipToPadding = false
            addView(col)
        }
        setContentView(scroll)
        views[focus.coerceAtMost(views.size - 1)].requestFocus()
    }

    private var pairing: android.app.AlertDialog? = null
    private var pairLink = ""

    private fun pairPhone() {
        pairLink = runCatching { Remote.invite() }.getOrElse { Toast.makeText(this, R.string.fam_remote_many, Toast.LENGTH_LONG).show(); return }
        val v = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(ui.px(40), ui.px(24), ui.px(40), 0)
            addView(ui.qr(pairLink, 430))
            addView(ui.text(28, ui.body).apply { setText(R.string.fam_remote_how); setLineSpacing(0f, 1.25f) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.px(24) })
        }
        pairing = android.app.AlertDialog.Builder(this).setTitle(R.string.fam_remote_pair).setView(v).setNegativeButton(R.string.auto_keep, null).show()
    }

    /** Điện thoại vừa ghép xong: đóng mã QR. */
    private fun paired() {
        if (pairing?.isShowing == true && !Remote.waiting(pairLink)) {
            pairing?.dismiss()
            Toast.makeText(this, R.string.fam_remote_done, Toast.LENGTH_LONG).show()
        }
    }

    private fun act(op: String, min: Int = 0) {
        val e = runCatching { Family.act(org.json.JSONObject().put("op", op).put("min", min)) }.exceptionOrNull()
        if (e != null) Toast.makeText(this, when (e.message) { "nopin" -> R.string.fam_need_pin; "overlay" -> R.string.fam_need_over; else -> R.string.fam_need_on }, Toast.LENGTH_LONG).show()
        rows()
    }

    /** Nhiều TV bỏ các trang cấp quyền: chỉ rõ cách làm từ máy tính. */
    private fun ask(page: String, op: String) {
        Family.openTill = System.currentTimeMillis() + Family.OPEN
        val ok = listOf(Intent(page, Uri.parse("package:$packageName")), Intent(page)).any { runCatching { startActivity(it) }.isSuccess }
        if (ok) Toast.makeText(this, R.string.fam_find, Toast.LENGTH_LONG).show() else tell("adb shell appops set $packageName $op allow")
    }

    private fun tell(cmd: String) = android.app.AlertDialog.Builder(this).setTitle(R.string.fam_perm).setMessage(getString(R.string.fam_no_page) + "\n\n" + cmd).show()
}
