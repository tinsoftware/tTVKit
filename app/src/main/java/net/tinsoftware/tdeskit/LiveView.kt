package net.tinsoftware.tdeskit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.widget.FrameLayout
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin

/** Màn hình sự kiện kín TV: vòng quay, tường lời chúc, gọi số, đếm giờ, tỉ số. Vẽ theo khung 1920 × 1080, màu và phông theo hồ sơ. */
@SuppressLint("ViewConstructor")
class LiveView(ctx: Context, private val c: Config, val mode: String) : FrameLayout(ctx) {
    private val ui = Ui(ctx, c.font)
    private val en = c.lang == "en"
    private val accent = Color.parseColor(c.accent)
    private val ink = Color.parseColor(c.textColor)
    private val soft = c.softColor()
    private val logo = if (Store.logo.exists()) Ui.decode(Store.logo, 700, 200) else null
    private val stage = Stage(ctx)
    private val party = EffectView(ctx, "confetti").apply { visibility = INVISIBLE }
    private val main = Handler(Looper.getMainLooper())
    private var alive = true

    // vòng quay
    private var seen = Live.spinId
    private var cardFor = if (Live.spinning) Live.spinId else 0
    private var lastTick = -1
    private var pool = Live.pool()
    private var rest = 0f   // góc vòng đang đứng

    // tường lời chúc
    private var msg: Live.Msg? = null
    private var pic: Bitmap? = null
    private var turn = -1
    private var qr: Bitmap? = null
    private var qrFor = ""
    private var wifi: Bitmap? = null
    private var switched = 0L

    /** Đội đang chọn bằng remote ở bảng tỉ số; -1 khi chưa ai bấm remote thì không viền ô nào. */
    private var team = -1
    private val tip = ui.text(28, ui.bold).apply {
        background = ui.box(0xE60F172A.toInt(), 30)
        setPadding(ui.px(32), ui.px(14), ui.px(32), ui.px(14))
        visibility = INVISIBLE
    }

    init {
        setBackgroundColor(Color.BLACK)
        addView(stage, LayoutParams(-1, -1))
        addView(party, LayoutParams(-1, -1))
        if (mode == "wall") {
            c.wifiContent()?.let { wifi = Ui.qrBitmap(it, 220) }
            nextMsg()
        }
        addView(tip, LayoutParams(-2, -2, android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL).apply { bottomMargin = ui.px(18) })
        if (c.music) Music.play(ctx, Store.songs(), c.musicVol)
        second()
    }

    fun stop() {
        alive = false
        ask?.dismiss()
        stage.animate().cancel()
        main.removeCallbacksAndMessages(null)
        party.stop()
        Music.release()
    }

    /** Có thay đổi từ PC, điện thoại. */
    fun changed() {
        pool = Live.pool()
        if (mode == "wall" && (Live.fresh != 0 && Live.shown.any { it.id == Live.fresh } && Live.fresh != freshSeen || msg == null || Live.shown.none { it.id == msg?.id })) nextMsg()
        stage.invalidate()
    }

    private val hide = Runnable { tip.animate().alpha(0f).setDuration(500).withEndAction { tip.visibility = INVISIBLE }.start() }

    private fun say(t: String) {
        tip.animate().cancel()
        tip.text = t
        tip.alpha = 1f
        tip.visibility = VISIBLE
        main.removeCallbacks(hide)
        main.postDelayed(hide, 7000)
    }

    /** Nhắc phím dùng được ở màn hình này. */
    fun hint() = say(when (mode) {
        "wheel" -> if (en) "OK: spin · Hold OK: clear winners · Back: close" else "OK: quay · Giữ OK: xóa người trúng, quay lại từ đầu · Back: đóng"
        "queue" -> if (en) "OK or right: next number · Down: call again · Left: previous · Hold OK: restart · Back: close" else "OK hoặc phải: gọi số kế · Xuống: gọi lại · Trái: lùi một số · Giữ OK: về đầu · Back: đóng"
        "timer" -> if (en) "OK: start or pause · Up, down: 1 minute more or less · Left, right (paused): 5, 10, 15, 30 min · Hold OK: reset · Back: close" else "OK: chạy, tạm dừng · Lên, xuống: thêm, bớt 1 phút · Trái, phải (lúc dừng): 5, 10, 15, 30 phút · Giữ OK: đặt lại · Back: đóng"
        "score" -> if (en) "Left, right: choose team · Up, down: add or take 1 point · Hold OK: back to 0 – 0 · Back: close" else "Trái, phải: chọn đội · Lên, xuống: cộng, trừ 1 điểm · Giữ OK: về 0 – 0 · Back: đóng"
        else -> if (en) "Left, right: other wishes · OK: approve waiting wishes · Back: close" else "Trái, phải: xem lời chúc khác · OK: duyệt lời đang chờ · Back: đóng"
    })

    /** Phím remote: "ok", "hold", "left", "right", "up", "down". */
    fun key(k: String) {
        if (k == "hold") return askReset()
        val done = when (mode) {
            "wheel" -> k == "ok" && spin()
            "wall" -> when (k) {
                "left", "right" -> if (Live.shown.size > 1) { step(if (k == "left") -1 else 1); true } else false
                "ok" -> { review(); true }
                else -> false
            }
            "score" -> if (k == "left" || k == "right") { team = if (k == "left") 0 else 1; true } else {
                if (team < 0) team = 0
                Live.remote(k, team)
            }
            else -> Live.remote(k)
        }
        if (!done) { if (tip.visibility != VISIBLE || mode != "wheel") hint() }
        stage.invalidate()
    }

    private var ask: android.app.AlertDialog? = null

    /** Giữ OK: hỏi rồi mới đặt lại, vì xóa rồi không lấy lại được. Ô chọn sẵn là "Không". */
    private fun askReset() {
        if (Live.spinning || ask?.isShowing == true) return
        if (!Live.canReset()) return say(if (en) "Nothing to reset" else "Chưa có gì để đặt lại")
        val d = android.app.AlertDialog.Builder(context)
            .setTitle(if (en) "Start over?" else "Đặt lại từ đầu?")
            .setMessage(when (mode) {
                "wheel" -> if (en) "The list of winners (${Live.winners.size}) will be cleared and everyone goes back into the draw. The names stay." else "Xóa danh sách người trúng (${Live.winners.size}), mọi người có mặt lại trong vòng quay. Danh sách tên vẫn giữ."
                "queue" -> if (en) "The queue goes back to the start: the next number called is 1." else "Gọi số về đầu: lần gọi kế tiếp là số 1."
                "timer" -> if (en) "The clock goes back to its starting time and waits." else "Đồng hồ về số giờ đã đặt lúc đầu và dừng ở đó."
                else -> if (en) "The score goes back to 0 – 0." else "Tỉ số về 0 – 0."
            })
            .setPositiveButton(if (en) "Start over" else "Đặt lại") { _, _ ->
                party.visibility = INVISIBLE
                Live.act(org.json.JSONObject().put("op", "reset").put("mode", mode))
            }
            .setNegativeButton(if (en) "No" else "Không", null).show()
        d.getButton(android.app.AlertDialog.BUTTON_NEGATIVE)?.requestFocus()
        ask = d
    }

    private fun spin(): Boolean {
        if (Live.spinning) return true
        if (party.visibility == VISIBLE) { party.visibility = INVISIBLE; return true }
        if (runCatching { Live.spin() }.isFailure) say(if (en) "No names in the wheel yet. Add them on the PC or phone, or let guests scan to join." else "Vòng quay chưa có tên. Nhập trên PC, điện thoại, hoặc bật cho khách quét mã ghi tên.")
        return true
    }

    /** Duyệt lần lượt lời chúc đang chờ, gửi trước hiện trước. */
    private fun review() {
        val l = Live.waiting
        val m = l.firstOrNull() ?: return say(if (en) "No wishes are waiting" else "Không có lời chúc nào đang chờ duyệt")
        fun act(op: String) { Live.act(org.json.JSONObject().put("op", op).put("id", m.id)); if (Live.waiting.isNotEmpty()) review() }
        val pic = if (m.photo) "\n\n" + (if (en) "(has a photo)" else "(có kèm ảnh)") else ""
        android.app.AlertDialog.Builder(context)
            .setTitle((if (en) "Waiting: " else "Chờ duyệt: ") + l.size + " · " + m.name.ifEmpty { if (en) "No name" else "Không ghi tên" })
            .setMessage(m.text + pic)
            .setPositiveButton(if (en) "Approve" else "Duyệt") { _, _ -> act("guestOk") }
            .setNegativeButton(if (en) "Delete" else "Xóa") { _, _ -> act("guestDel") }
            .setNeutralButton(if (en) "Later" else "Để sau", null).show()
    }

    private fun second() {
        if (!alive) return
        if (mode == "wall" && Live.clock() - switched > (if ((msg?.text?.length ?: 0) > 90) 12_000 else 8_000)) nextMsg()
        if (ticks % 60 == 0) {
            Net.tick(context)
            if (ticks > 0) drift()
        }
        ticks++
        stage.invalidate()
        main.postDelayed(::second, 1000 - System.currentTimeMillis() % 1000)
    }

    private var ticks = 0

    /** Bảng số, tỉ số có thể treo cả ngày: mỗi phút xê dịch vài điểm ảnh để không lưu bóng. Phóng nhẹ để mép không hở. */
    private fun drift() {
        if (Live.spinning) return
        val r = kotlin.random.Random
        stage.animate().scaleX(1.02f).scaleY(1.02f).translationX(ui.px(r.nextInt(-16, 17)).toFloat()).translationY(ui.px(r.nextInt(-9, 10)).toFloat()).setDuration(4000).start()
    }

    private var freshSeen = 0
    private var loading = 0

    private fun nextMsg() {
        switched = Live.clock()
        val l = Live.shown
        if (l.isEmpty()) { msg = null; pic = null; return }
        val f = l.find { it.id == Live.fresh && it.id != freshSeen }
        load(if (f != null) { freshSeen = f.id; f } else { turn = (turn + 1) % l.size; l[turn] })
    }

    /** Trái / phải trên remote: sang lời chúc trước hoặc sau. */
    private fun step(d: Int) {
        val l = Live.shown
        switched = Live.clock()
        turn = Math.floorMod((l.indexOfFirst { it.id == msg?.id }.takeIf { it >= 0 } ?: turn) + d, l.size)
        load(l[turn])
    }

    private fun load(m: Live.Msg) {
        val job = ++loading
        if (!m.photo) { msg = m; pic = null; stage.invalidate(); return }
        Thread {
            val b = Ui.decode(Live.photo(m.id), 900, 800)
            main.post { if (alive && job == loading) { msg = m; pic = b; stage.invalidate() } }
        }.start()
    }

    private inner class Stage(ctx: Context) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
        private val r = RectF()
        private val path = Path()

        /** Chữ một hoặc nhiều dòng, tự thu nhỏ cho vừa khung. gravity: 0 trái, 1 giữa. Trả về chiều cao đã dùng. */
        private fun text(cv: Canvas, s: String, x: Float, y: Float, w: Float, h: Float, size: Float, face: Typeface, color: Int, g: Int = 0, lines: Int = 1, mid: Boolean = false): Float {
            if (s.isEmpty() || w <= 0) return 0f
            tp.typeface = face
            tp.color = color
            var z = size
            lateinit var l: StaticLayout
            while (true) {
                tp.textSize = z
                @Suppress("DEPRECATION")
                l = StaticLayout(s, tp, w.toInt(), if (g == 1) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL, 1.05f, 0f, false)
                // từ dài không được bị cắt đôi khi còn thu nhỏ được
                val whole = s.split(' ', '\n').all { tp.measureText(it) <= w }
                if (l.lineCount <= lines && l.height <= h && whole || z <= size * .4f || z < 16f) break
                z *= .92f
            }
            if (l.lineCount > lines) {
                val cut = l.getLineStart(lines - 1)
                val t = s.substring(0, cut) + TextUtils.ellipsize(s.substring(cut).replace('\n', ' '), tp, w, TextUtils.TruncateAt.END)
                @Suppress("DEPRECATION")
                l = StaticLayout(t, tp, w.toInt(), if (g == 1) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL, 1.05f, 0f, false)
            }
            cv.save()
            cv.translate(x, if (mid) y + (h - l.height) / 2 else y)
            l.draw(cv)
            cv.restore()
            return l.height.toFloat()
        }

        private fun card(cv: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int = 0x8C0B1220.toInt(), rad: Float = 30f) {
            p.shader = null
            p.style = Paint.Style.FILL
            p.color = color
            r.set(x, y, x + w, y + h)
            cv.drawRoundRect(r, rad, rad, p)
        }

        /** Vẽ ảnh vào khung [r], đủ độ đậm dù màu vẽ trước đó trong mờ. */
        private fun image(cv: Canvas, b: Bitmap) { p.color = Color.BLACK; cv.drawBitmap(b, null, r, p) }

        override fun onDraw(cv: Canvas) {
            if (width == 0) return
            cv.scale(width / 1920f, height / 1080f)
            p.style = Paint.Style.FILL
            p.color = Color.BLACK   // độ trong của màu lượt vẽ trước còn dính vào nền chuyển màu
            p.shader = LinearGradient(0f, 0f, 1920f, 1080f, Color.parseColor(c.color1), Color.parseColor(c.color2), Shader.TileMode.CLAMP)
            cv.drawRect(0f, 0f, 1920f, 1080f, p)
            p.shader = null
            p.color = 0x40000000
            cv.drawRect(0f, 0f, 1920f, 1080f, p)
            when (mode) {
                "wheel" -> wheel(cv)
                "wall" -> { brand(cv); wall(cv) }
                "queue" -> { brand(cv); queue(cv) }
                "timer" -> { brand(cv); timer(cv) }
                "score" -> { brand(cv); score(cv) }
            }
        }

        private fun brand(cv: Canvas, w: Float = 1200f) {
            val b = logo
            if (b != null) {
                val k = minOf(420f / b.width, 96f / b.height)
                r.set(80f, 56f, 80f + b.width * k, 56f + b.height * k)
                image(cv, b)
            } else text(cv, c.company, 80f, 64f, w, 80f, 52f, ui.head, ink)
        }

        // ---- vòng quay ----

        private val hues = intArrayOf(0xFFE11D48.toInt(), 0xFFF59E0B.toInt(), 0xFF16A34A.toInt(), 0xFF2563EB.toInt(), 0xFF9333EA.toInt(), 0xFFEA580C.toInt(), 0xFF0D9488.toInt(), 0xFFDB2777.toInt())

        private fun ease(t: Float) = 1f - (1f - t).pow(4)

        private fun wheel(cv: Canvas) {
            brand(cv, 700f)
            val spin = Live.spinning
            if (Live.spinId != seen) { seen = Live.spinId; lastTick = -1; party.visibility = INVISIBLE; cardFor = seen }
            text(cv, Live.title.ifEmpty { if (en) "Lucky draw" else "Vòng quay may mắn" }, 1180f, 72f, 660f, 150f, 64f, ui.head, ink, lines = 2)
            if (Live.prize.isNotEmpty()) text(cv, Live.prize, 1180f, 232f, 660f, 60f, 44f, ui.bold, accent)
            val wins = Live.winners
            card(cv, 1160f, 310f, 690f, 560f)
            text(cv, (if (en) "Winners" else "Người trúng") + if (wins.isEmpty()) "" else " (${wins.size})", 1196f, 334f, 620f, 48f, 34f, ui.bold, accent)
            if (wins.isEmpty()) text(cv, if (en) "Nobody yet" else "Chưa có ai", 1196f, 396f, 620f, 40f, 30f, ui.body, soft)
            wins.take(7).forEachIndexed { i, w ->
                val y = 394f + i * 66f
                text(cv, w.name, 1196f, y, if (w.prize.isEmpty()) 620f else 380f, 52f, 36f, ui.bold, ink)
                if (w.prize.isNotEmpty()) text(cv, w.prize, 1590f, y + 6f, 230f, 40f, 26f, ui.body, soft)
            }
            val url = if (Live.join && !Live.numbers) Live.guestUrl() else ""
            if (url.isNotEmpty()) {
                qrCode(cv, url, 1170f, 890f, 130f)
                text(cv, if (en) "Join the draw: same Wi-Fi, scan, enter your name" else "Muốn tham gia: vào cùng Wi-Fi, quét mã, ghi tên", 1330f, 900f, 510f, 110f, 32f, ui.bold, ink, lines = 3)
            } else text(cv, if (en) "Press OK on the remote to spin" else "Bấm OK trên remote để quay", 1180f, 906f, 660f, 50f, 34f, ui.body, soft)

            val list = if (spin || cardFor == Live.spinId && Live.spinId > 0 && party.visibility == VISIBLE) Live.spinList else pool
            val t = if (spin) Live.spinAge / Live.spinLong.toFloat() else 1f
            if (Live.numbers) digits(cv, spin) else if (list.size in 1..Live.WHEEL_MAX) round(cv, list, t, spin) else reel(cv, list, t, spin)

            // vòng vừa dừng: hiện thẻ người trúng
            if (!spin && cardFor == Live.spinId && cardFor > 0 && party.visibility != VISIBLE && lastTick != -2) {
                lastTick = -2
                party.visibility = VISIBLE
                if (Live.sound) Sounds.play("win")
            }
            if (party.visibility == VISIBLE) winner(cv)
            if (spin) postInvalidateOnAnimation()
        }

        private fun tick(n: Int) { if (n != lastTick) { if (lastTick >= 0 && Live.sound) Sounds.play("tick", .7f); lastTick = n } }

        private fun round(cv: Canvas, l: List<String>, t: Float, spin: Boolean) {
            val cx = 580f; val cy = 590f; val rad = 430f
            val seg = 360f / l.size
            // kim ở bên phải (0°). Quay 7 vòng rồi dừng ở giữa phần của người trúng, lệch một chút cho tự nhiên
            if (spin || cardFor == Live.spinId && cardFor > 0 && party.visibility == VISIBLE) {
                rest = Live.wheelStop(Live.spinIndex, l.size, Live.spinId) * ease(t)
                if (spin) tick(floor(rest / seg).toInt())
            } else if (l != Live.spinList) rest = -seg / 2   // chưa quay danh sách này: tên đầu nằm ngang ngay ở kim
            val still = !spin && party.visibility != VISIBLE
            p.style = Paint.Style.FILL
            p.color = 0x55000000
            cv.drawCircle(cx, cy + 10f, rad + 26f, p)
            p.color = Color.WHITE
            cv.drawCircle(cx, cy, rad + 18f, p)
            r.set(cx - rad, cy - rad, cx + rad, cy + rad)
            tp.typeface = ui.bold
            tp.color = Color.WHITE
            val size = (rad * 6.283f / l.size * .52f).coerceIn(17f, 50f)
            for ((i, n) in l.withIndex()) {
                p.color = hues[if (l.size % hues.size == 1 && i == l.size - 1) 3 else i % hues.size]
                cv.drawArc(r, rest + i * seg, seg + .2f, true, p)
            }
            for ((i, n) in l.withIndex()) {
                cv.save()
                cv.rotate(rest + (i + .5f) * seg, cx, cy)
                tp.textSize = size
                val w = tp.measureText(n)
                if (w > rad - 130f) tp.textSize = (size * (rad - 130f) / w).coerceAtLeast(size * .55f)
                val s = TextUtils.ellipsize(n, tp, rad - 126f, TextUtils.TruncateAt.END).toString()
                // vòng đứng yên: tên ở nửa trái xoay lại cho khỏi lộn ngược; đang quay thì giữ một chiều, không để chữ lật giữa chừng
                val flip = still && Live.wheelFlip(rest + (i + .5f) * seg)
                if (flip) cv.rotate(180f, cx, cy)
                cv.drawText(s, if (flip) cx - rad + 26f else cx + rad - 26f - tp.measureText(s), cy - (tp.ascent() + tp.descent()) / 2, tp)
                cv.restore()
            }
            p.color = Color.WHITE
            cv.drawCircle(cx, cy, 74f, p)
            p.color = accent
            cv.drawCircle(cx, cy, 60f, p)
            p.color = Color.WHITE
            path.reset(); path.moveTo(cx + rad - 26f, cy); path.lineTo(cx + rad + 62f, cy - 38f); path.lineTo(cx + rad + 62f, cy + 38f); path.close()
            p.setShadowLayer(12f, 0f, 4f, 0x88000000.toInt())
            cv.drawPath(path, p)
            p.clearShadowLayer()
        }

        /** Đông người: tên cuộn dọc qua khung giữa rồi chậm dần. */
        private fun reel(cv: Canvas, l: List<String>, t: Float, spin: Boolean) {
            val x = 90f; val w = 980f; val top = 260f; val h = 640f; val row = 128f
            card(cv, x, top, w, h)
            if (l.isEmpty()) {
                text(cv, if (en) "The list is empty. Add names on the PC." else "Danh sách đang trống. Thêm tên trên PC.", x + 60f, top, w - 120f, h, 44f, ui.body, soft, 1, 3, true)
                return
            }
            val total = 70
            val pos = if (spin) total * ease(t) else if (party.visibility == VISIBLE) total.toFloat() else 0f
            if (spin) tick(floor(pos + .5f).toInt())
            cv.save()
            cv.clipRect(x, top, x + w, top + h)
            val base = floor(pos).toInt()
            for (k in base - 3..base + 3) {
                // hàng thứ `total` luôn là người trúng; các hàng khác lấy rải đều trong danh sách
                val n = l[Math.floorMod((k - total).toLong() * 7919 + Live.spinIndex, l.size.toLong()).toInt()]
                val y = top + h / 2 + (k - pos) * row - row / 2
                val d = Math.abs(k - pos)
                text(cv, n, x + 50f, y, w - 100f, row, if (d < .5f) 74f else 56f, ui.bold, (ink and 0xFFFFFF) or ((255 * (1f - d * .3f).coerceIn(.08f, 1f)).toInt() shl 24), 1, 1, true)
            }
            cv.restore()
            p.style = Paint.Style.STROKE
            p.strokeWidth = 6f
            p.color = accent
            r.set(x + 24f, top + h / 2 - row / 2, x + w - 24f, top + h / 2 + row / 2)
            cv.drawRoundRect(r, 22f, 22f, p)
            p.style = Paint.Style.FILL
            text(cv, if (en) "${pool.size} people in the draw" else "${pool.size} người trong vòng quay", x, 920f, w, 44f, 32f, ui.body, soft, 1)
        }

        /** Quay số: từng chữ số dừng dần từ trái sang phải. */
        private fun digits(cv: Canvas, spin: Boolean) {
            val on = spin || party.visibility == VISIBLE
            val s = if (on) Live.spinName else "?".repeat(Live.to.toString().length)
            val n = s.length
            val w = minOf(230f, 960f / n)
            val x0 = 580f - w * n / 2
            var done = 0
            for (i in 0 until n) {
                val stop = 2600f + 900f * i
                val age = Live.spinAge.toFloat()
                card(cv, x0 + i * w + 8f, 400f, w - 16f, 380f, 0xD90B1220.toInt(), 26f)
                val roll = spin && age < stop
                if (!roll) done++
                cv.save()
                cv.clipRect(x0 + i * w, 400f, x0 + (i + 1) * w, 780f)
                if (roll) {
                    val f = age / 55f
                    val sh = f - floor(f)
                    for (k in -1..1) text(cv, Math.floorMod(floor(f).toInt() + i * 3 - k, 10).toString(), x0 + i * w, 400f + (k + sh) * 380f, w, 380f, w * 1.25f, ui.head, ink, 1, 1, true)
                } else text(cv, s[i].toString(), x0 + i * w, 400f, w, 380f, w * 1.25f, ui.head, if (on) accent else soft, 1, 1, true)
                cv.restore()
            }
            if (spin) tick((Live.spinAge / 110).toInt() + done * 100000)
            text(cv, if (en) "Numbers ${Live.from} – ${Live.to}" else "Số từ ${Live.from} đến ${Live.to}", 90f, 830f, 980f, 50f, 34f, ui.body, soft, 1)
        }

        private fun winner(cv: Canvas) {
            p.color = 0xB8000000.toInt()
            cv.drawRect(0f, 0f, 1920f, 1080f, p)
            card(cv, 260f, 270f, 1400f, 540f, 0xF20B1220.toInt(), 44f)
            p.style = Paint.Style.STROKE; p.strokeWidth = 8f; p.color = accent
            cv.drawRoundRect(r, 44f, 44f, p)
            p.style = Paint.Style.FILL
            text(cv, if (en) "Congratulations" else "Chúc mừng", 320f, 312f, 1280f, 70f, 54f, ui.bold, accent, 1)
            text(cv, Live.spinName, 320f, 396f, 1280f, 260f, if (Live.numbers) 230f else 150f, ui.head, Color.WHITE, 1, 2, true)
            text(cv, Live.prize, 320f, 680f, 1280f, 84f, 56f, ui.bold, 0xFFE2E8F0.toInt(), 1, 1, true)
        }

        // ---- lời chúc ----

        private fun qrCode(cv: Canvas, s: String, x: Float, y: Float, z: Float) {
            if (qrFor != s) { qrFor = s; qr = Ui.qrBitmap(s, 420) }
            card(cv, x, y, z, z, Color.WHITE, 18f)
            val m = z * .08f
            r.set(x + m, y + m, x + z - m, y + z - m)
            qr?.let { image(cv, it) }
        }

        private fun wall(cv: Canvas) {
            val url = Live.guestUrl()
            text(cv, Live.wallTitle.ifEmpty { if (en) "Wishes from our guests" else "Lời chúc từ mọi người" }, 620f, 60f, 1220f, 90f, 60f, ui.head, ink, 0, 1, true)
            val side = if (url.isEmpty()) 0f else 400f
            val x = 80f; val y = 190f; val w = 1760f - side; val h = 800f
            card(cv, x, y, w, h)
            val m = msg
            val b = pic
            if (m == null) text(cv, if (en) "Be the first to send a wish" else "Hãy là người gửi lời chúc đầu tiên", x + 80f, y, w - 160f, h, 64f, ui.head, soft, 1, 3, true)
            else {
                var tx = x + 70f
                if (b != null) {
                    val only = m.text.isEmpty()
                    val pw = if (only) w - 60f else w * .52f
                    val k = minOf(pw / b.width, (h - (if (only) 130f else 60f)) / b.height)
                    val bw = b.width * k; val bh = b.height * k
                    val bx = x + 30f + (pw - bw) / 2; val by = y + 30f + ((h - (if (only) 130f else 60f)) - bh) / 2
                    r.set(bx, by, bx + bw, by + bh)
                    cv.save()
                    path.reset(); path.addRoundRect(r, 22f, 22f, Path.Direction.CW)
                    cv.clipPath(path)
                    image(cv, b)
                    cv.restore()
                    tx = x + 30f + pw + 50f
                    if (only) { text(cv, m.name, x + 60f, y + h - 90f, w - 120f, 70f, 46f, ui.bold, accent, 1, 1, true); tx = 0f }
                }
                if (tx > 0f) {
                    val tw = x + w - 60f - tx
                    text(cv, m.text, tx, y + 60f, tw, h - 220f, if (b == null) 84f else 60f, ui.head, ink, if (b == null) 1 else 0, 9, true)
                    text(cv, m.name, tx, y + h - 130f, tw, 70f, 46f, ui.bold, accent, if (b == null) 1 else 0, 1, true)
                }
            }
            if (url.isNotEmpty()) {
                val sx = 1920f - 80f - side + 40f
                card(cv, sx, y, 360f, h)
                text(cv, if (en) "Send yours" else "Gửi lời chúc", sx + 20f, y + 24f, 320f, 60f, 42f, ui.head, accent, 1)
                qrCode(cv, url, sx + 40f, y + 96f, 280f)
                val wf = wifi
                if (wf == null) text(cv, if (en) "Join the same Wi-Fi as this TV, then scan the code" else "Vào cùng Wi-Fi với TV này rồi quét mã", sx + 24f, y + 400f, 312f, 200f, 32f, ui.body, ink, 1, 4)
                else {
                    text(cv, if (en) "2. Scan to send" else "2. Quét để gửi", sx + 20f, y + 386f, 320f, 44f, 30f, ui.bold, ink, 1)
                    card(cv, sx + 80f, y + 470f, 200f, 200f, Color.WHITE, 16f)
                    r.set(sx + 94f, y + 484f, sx + 266f, y + 656f)
                    image(cv, wf)
                    text(cv, (if (en) "1. Join Wi-Fi\n" else "1. Vào Wi-Fi\n") + c.ssid, sx + 20f, y + 682f, 320f, 96f, 30f, ui.bold, ink, 1, 2)
                }
            }
        }

        // ---- gọi số ----

        private fun queue(cv: Canvas) {
            val old = Live.calls.toList().drop(1).take(4)
            val w = if (old.isEmpty()) 1760f else 1180f
            card(cv, 80f, 200f, w, 790f)
            if (!Live.queueOn) {
                text(cv, if (en) "Please wait for your number" else "Vui lòng chờ gọi số", 120f, 200f, w - 80f, 790f, 90f, ui.head, ink, 1, 2, true)
                return
            }
            text(cv, if (en) "Now serving" else "Đang mời số", 120f, 240f, w - 80f, 80f, 60f, ui.bold, accent, 1)
            text(cv, Live.label(), 120f, 330f, w - 80f, 430f, 420f, ui.head, ink, 1, 1, true)
            if (Live.counter.isNotEmpty()) text(cv, (if (en) "Counter " else "Quầy ") + Live.counter, 120f, 800f, w - 80f, 130f, 100f, ui.head, accent, 1, 1, true)
            if (old.isNotEmpty()) text(cv, if (en) "Called" else "Vừa gọi", 1310f, 200f, 530f, 60f, 40f, ui.bold, soft)
            old.forEachIndexed { i, (n, k) ->
                val y = 270f + i * 184f
                card(cv, 1300f, y, 540f, 168f)
                text(cv, n, 1330f, y, 280f, 168f, 96f, ui.head, ink, 0, 1, true)
                if (k.isNotEmpty()) text(cv, (if (en) "Counter " else "Quầy ") + k, 1610f, y, 210f, 168f, 40f, ui.bold, soft, 1, 2, true)
            }
        }

        // ---- đếm giờ, tỉ số ----

        private fun timer(cv: Canvas) {
            val up = Live.timerUp
            val s = (Live.timerLeft() ?: 0).let { if (up) -it else it }
            val a = if (s < 0) -s else s
            val two = { v: Int -> if (v < 10) "0$v" else "$v" }
            text(cv, Live.timerName.ifEmpty { if (en) "Timer" else "Đếm giờ" }, 160f, 200f, 1600f, 110f, 84f, ui.head, accent, 1, 1, true)
            text(cv, (if (s < 0) "+" else "") + (if (a >= 3600) "${a / 3600}:" else "") + two(a / 60 % 60) + ":" + two(a % 60),
                100f, 320f, 1720f, 520f, 460f, ui.head, if (up) ink else if (s <= 0) 0xFFFCA5A5.toInt() else if (s <= 60) 0xFFFBBF24.toInt() else ink, 1, 1, true)
            val t = if (s <= 0 && !up) (if (en) "Time is up" else "Đã hết giờ") else if (!Live.timerRun && Live.timerOn) (if (en) "Paused" else "Đang tạm dừng") else ""
            text(cv, t, 160f, 860f, 1600f, 90f, 64f, ui.bold, ink, 1, 1, true)
        }

        private fun score(cv: Canvas) {
            for (i in 0..1) {
                val x = 80f + i * 960f
                if (i == team) card(cv, x - 8f, 222f, 816f, 756f, accent, 38f)
                card(cv, x, 230f, 800f, 740f, if (i == team) 0xF20B1220.toInt() else 0x8C0B1220.toInt())
                text(cv, (if (i == 0) Live.teamA else Live.teamB).ifEmpty { (if (en) "Team " else "Đội ") + "AB"[i] }, x + 40f, 260f, 720f, 120f, 84f, ui.head, accent, 1, 1, true)
                text(cv, (if (i == 0) Live.a else Live.b).toString(), x + 40f, 390f, 720f, 540f, 440f, ui.head, ink, 1, 1, true)
            }
            text(cv, "–", 880f, 390f, 160f, 540f, 200f, ui.head, soft, 1, 1, true)
        }
    }
}

/** Ô gọi số hiện đè lên màn hình đang có khoảng mười giây. */
@SuppressLint("ViewConstructor")
class CallCard(ctx: Context, c: Config) : android.widget.LinearLayout(ctx) {
    init {
        val ui = Ui(ctx, c.font)
        val en = c.lang == "en"
        val acc = Color.parseColor(c.accent)
        orientation = VERTICAL
        gravity = android.view.Gravity.CENTER
        background = ui.box(0xF50B1220.toInt(), 44, acc)
        setPadding(ui.px(90), ui.px(50), ui.px(90), ui.px(56))
        fun line(s: String, size: Int, face: Typeface, color: Int) = addView(ui.text(size, face, color).apply { text = s }, LayoutParams(-2, -2))
        line(if (en) "Now serving" else "Mời số", 56, ui.bold, acc)
        line(Live.label(), 320, ui.head, Color.WHITE)
        if (Live.counter.isNotEmpty()) line((if (en) "Counter " else "Quầy ") + Live.counter, 84, ui.head, acc)
    }
}
