package net.tinsoftware.tdeskit

import android.annotation.SuppressLint
import android.content.Context
import android.animation.ObjectAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.animation.LinearInterpolator
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Calendar
import java.util.Locale
import kotlin.random.Random

/** Màn hình chờ hoàn chỉnh: nền + logo, đồng hồ, lịch, thời tiết, thông báo, mã QR. */
@SuppressLint("ViewConstructor")
class SaverView(ctx: Context, private val c: Config, private val now: () -> Calendar = { Calendar.getInstance() }) : FrameLayout(ctx) {
    private val ui = Ui(ctx, c.font)
    private val ink = Color.parseColor(c.textColor)
    private val soft = c.softColor()
    private val main = Handler(Looper.getMainLooper())
    private val accent = Color.parseColor(c.accent)
    private val video = c.layout == "video"
    private val yt = c.youtubeId()?.let { YoutubeView(ctx, ui, it, c.videoSound, c.lang == "en") }
    private val bg = BackgroundView(ctx, c, Store.mediaFiles().let { l -> if (yt != null) emptyList() else if (video) l.filter { Store.kind(it.name) == "video" }.ifEmpty { l } else c.backFiles(l) }, video)
    private val effect = if (c.effect == "none") null else EffectView(ctx, c.effect)
    @SuppressLint("WrongConstant")   // hằng của Layout và LineBreaker (Android 10+) cùng giá trị
    private val greeting = ui.shadow(ui.text(170, ui.head, ink)).apply { breakStrategy = android.text.Layout.BREAK_STRATEGY_BALANCED; gravity = Gravity.CENTER; setPadding(ui.px(48), 0, ui.px(48), 0) }   // nét chữ viết tay vươn ra ngoài bề rộng của chữ
    private val greetSub = ui.shadow(ui.text(52, ui.body, soft)).apply { gravity = Gravity.CENTER; maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
    private val count = ui.shadow(ui.text(72, ui.head, accent)).apply { gravity = Gravity.CENTER; maxLines = 1; setPadding(ui.px(24), 0, ui.px(24), 0) }
    /** Bố cục video: tên hiện khi không có thông báo. */
    private var title: View? = null
    private val front = FrameLayout(ctx)

    private val digital = c.clockStyle == "digital"
    private val clock = ui.shadow(ui.text(digitalSize(c), ui.head, Color.parseColor(c.clockColor))).apply { maxLines = 1 }
    private val drawn = if (digital) null else ClockView(ctx, ui, c, drawnSize(c) * minOf(c.clockText.size, clockCap(c)) / 100, room(c, c.clockText.size > 100))
    /** Chữ số rộng nhất – phải khai báo trước init vì tick() đầu tiên đã dùng. */
    private val wide by lazy { (0..9).maxByOrNull { clock.paint.measureText("$it") }.toString() }
    private val date = ui.shadow(ui.text(40, ui.bold, ink))
    private val lunar = ui.shadow(ui.text(32, ui.body, soft))
    private val weather = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
    private val weatherIcon = ImageView(ctx)
    private val temp = ui.shadow(ui.text(60, ui.head, ink))
    private val sky = ui.shadow(ui.text(30, ui.body, soft))
    private val notice = ui.text(38, ui.bold).apply {
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        setLineSpacing(0f, 1.15f)
    }
    private val noticeBar = LinearLayout(ctx)
    /** Khối co lại cho vừa khi hết chiều cao, để không đè lên giờ và thông báo. */
    private var fitTop: View? = null
    private var fitMid: View? = null
    private var foot: View? = null
    private var floating: View? = null
    private var ticks = 0
    private val plan = Schedule.now(Store.config, now())
    private var noticeText: String? = null
    private var run: ObjectAnimator? = null
    /** Có cột widget bên phải thì phần còn lại thu về bên trái. */
    private val panel = Widgets.active(c) && !wideLayout(c)
    /** Cột widget bên trái, logo và giờ canh mép phải. */
    private val mirror = c.layout == "right"
    /** Mã QR người dùng tự đặt chỗ. */
    private var freeQr: View? = null
    private val widgets = if (Widgets.active(c)) WidgetsView(ctx, ui, c) else null
    /** Ô video của widget: chỗ và cỡ theo nét 'v'. */
    private var clip: View? = null

    init {
        setBackgroundColor(Color.BLACK)
        addView(bg, LayoutParams(-1, -1))
        effect?.let { addView(it, LayoutParams(-1, -1)) }
        yt?.let { addView(it, LayoutParams(ui.px(YT_W), ui.px(YT_W * 9 / 16), Gravity.TOP or Gravity.CENTER_HORIZONTAL)) }
        // chừa mép 5% – nhiều TV cắt viền hình
        val side = ui.px(if (panel) 96 + Widgets.COL + 64 else 96)
        front.setPadding(if (mirror) side else ui.px(96), ui.px(64), if (mirror) ui.px(96) else side, ui.px(60))
        front.clipToPadding = false
        front.clipChildren = false
        addView(front, LayoutParams(-1, -1))
        weather.addView(weatherIcon, LinearLayout.LayoutParams(ui.px(84), ui.px(84)).apply { marginEnd = ui.px(22) })
        weather.addView(column(Gravity.START).apply { addView(temp); addView(sky, top(6)) })
        val en = c.lang == "en"
        ui.style(clock, c.clockText, true, digitalSize(c), clockCap(c), "00:00" + (if (c.clockSec) ":00" else "") + (if (c.clock24) "" else " AM"), room(c, true))
        ui.style(date, c.dateText, false, dateSize(c), dateCap(c), if (en) Dates.LONG_EN else Dates.LONG_VI, room(c, true))
        ui.style(lunar, c.lunarText, false, lunarSize(c), 200, if (en) "Lunar 28/12 (leap)" else "Âm lịch 28/12 nhuận · Giáp Thìn", room(c, true))
        when (c.layout) {
            "center" -> center()
            "clock" -> center(true)
            "float" -> float()
            "board", "menu" -> board()
            "greet" -> greet()
            "video" -> video()
            else -> corner()
        }
        widgets?.let { addView(it, LayoutParams(-1, -1)) }
        if (c.widgetVideo()) {
            val id = if (c.wvSrc == "youtube") Occasion.youtubeId(c.wvLink) else null
            val file = if (c.wvSrc == "file") c.widgetFile(Store.mediaFiles()) else null
            clip = if (id != null) YoutubeView(ctx, ui, id, c.wvSound, c.lang == "en", true)
                else if (file != null) BackgroundView(ctx, c, listOf(file), big = true, clip = true, sound = c.wvSound) else null
            clip?.let { v -> v.visibility = View.INVISIBLE; addView(v, LayoutParams(1, 1)) }
        }
        freeQr?.let { addView(it, LayoutParams(-1, -1)) }
        if (panel) weather.visibility = View.GONE
        tick()
        Music.play(ctx, if (c.music && !(video && c.videoSound) && !(clip != null && c.wvSound)) Store.songs() else emptyList(), c.musicVol)
    }

    /** Cột luôn cao đúng bằng nội dung, kể cả khi cao hơn màn hình – [onLayout] sẽ co lại. */
    @SuppressLint("ViewConstructor")
    private class Tall(ctx: Context) : LinearLayout(ctx) {
        override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val all = front.height - front.paddingTop - front.paddingBottom
        fitMid?.let { v ->
            val bar = if (c.layout == "greet") foot?.height?.let { if (it > 0) it + ui.px(24) else 0 } ?: 0
                else if (noticeBar.visibility == View.VISIBLE) noticeBar.height + ui.px(36) else 0
            if (v.height > 0) scaleTo(v, (all - bar) / v.height.toFloat())
            v.translationY = -bar / 2f
        }
        fitTop?.let { v ->
            v.pivotX = if (mirror) v.width.toFloat() else 0f
            v.pivotY = 0f
            if (v.height > 0) scaleTo(v, (all - (foot?.height ?: 0) - ui.px(30)) / v.height.toFloat())
        }
    }

    private fun scaleTo(v: View, k: Float) {
        val s = k.coerceIn(.3f, 1f)
        v.scaleX = s
        v.scaleY = s
    }

    private fun column(g: Int, tall: Boolean = false) = (if (tall) Tall(context) else LinearLayout(context)).apply { orientation = LinearLayout.VERTICAL; gravity = g }
    private fun top(m: Int) = LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.px(m) }

    /** Khung logo theo cỡ đã chọn, không vượt chỗ của bố cục (khớp `LogoFit` của tDesKit PC). */
    private fun lw(w: Int, cap: Int = 1104) = minOf(w * c.logoSize / 100, cap)
    private fun lh(h: Int, cap: Int = 480) = minOf(h * c.logoSize / 100, cap)

    private fun brand(g: Int, h0: Int, w0: Int, name: Int = if (g == Gravity.CENTER_HORIZONTAL) 76 else 52, slogan: Int = if (g == Gravity.CENTER_HORIZONTAL) 38 else 32): LinearLayout = column(g, true).apply {
        val logoH = lh(h0)
        val logoW = lw(w0)
        if (Store.logo.exists()) {
            Ui.logo(Store.logo, c, ui.px(logoW), ui.px(logoH))?.let { b ->
                addView(ImageView(context).apply {
                    setImageBitmap(b)
                    adjustViewBounds = true
                    maxHeight = ui.px(logoH)
                    maxWidth = ui.px(logoW)
                }, LinearLayout.LayoutParams(
                    // giữ tỉ lệ logo, phóng tới khi chạm chiều cao hoặc chiều rộng cho phép
                    Math.round(b.width * scale(b.width, b.height, logoW, logoH)),
                    Math.round(b.height * scale(b.width, b.height, logoW, logoH)),
                ))
            }
        }
        if (c.company.isNotEmpty()) {
            addView(ui.name(c, name, ui.head, ink).apply {
                gravity = g; maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            }, top(22))
        }
        if (c.slogan.isNotEmpty()) {
            addView(ui.slogan(c, slogan, ui.body, soft).apply {
                gravity = g; maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            }, top(12))
        }
    }

    private fun scale(w: Int, h: Int, mw: Int, mh: Int) = minOf(ui.px(mw) / w.toFloat(), ui.px(mh) / h.toFloat())

    private fun clockBlock(g: Int) = column(g).apply {
        clock.gravity = g
        if (c.clock) addView(drawn ?: clock, top(0))
        if (c.date) addView(date, top(if (digital) 14 else 24))
        if (c.lunar) addView(lunar, top(10))
    }

    /** Dải thấp: giờ và ngày cao quá [h] thì co đều cả hai (khớp `ClockFit` của tDesKit PC). */
    private fun fitClock(h: Int) {
        fun high(t: android.widget.TextView) = t.paint.fontMetricsInt.let { it.descent - it.ascent }
        val sum = (if (c.clock) drawn?.fit()?.second ?: high(clock) else 0) + (if (c.date) high(date) else 0)
        val room = ui.px(h) - (if (c.date) ui.px(4) else 0)
        if (sum <= room) return
        val k = room / sum.toFloat()
        for (t in listOf(clock, date)) t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t.textSize * k)
        drawn?.let { it.high = (it.high * k).toInt() }
    }

    private fun corner() {
        val g = if (mirror) Gravity.END else Gravity.START
        val top = brand(g, 170, 620)
        fitTop = top
        front.addView(top, LayoutParams(ui.px(if (panel) 1104 else 1150), -2, Gravity.TOP or g))
        if (!panel) front.addView(weather, LayoutParams(-2, -2, Gravity.TOP or (if (mirror) Gravity.START else Gravity.END)))
        val row = LinearLayout(context).apply { gravity = Gravity.BOTTOM; clipChildren = false }
        val qr = qrBlock()
        if (mirror) qr?.let { row.addView(it) }
        row.addView(clockBlock(g), LinearLayout.LayoutParams(0, -2, 1f))
        if (!mirror) qr?.let { row.addView(it) }
        bottom(row)
    }

    /** [big]: đồng hồ lớn ở trên, logo và tên nhỏ lại bên dưới. */
    private fun center(big: Boolean = false) {
        // chừa chỗ hai bên: logo ngang dài không chạm khối thời tiết ở góc
        sky.maxWidth = ui.px(370)
        // giờ lớn có thể rộng gần hết màn hình: thời tiết xuống góc dưới, đối diện mã QR
        if (!panel && !big) front.addView(weather, LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
        val mid = column(Gravity.CENTER_HORIZONTAL, true)
        fitMid = mid
        if (big) {
            mid.addView(clockBlock(Gravity.CENTER_HORIZONTAL), LinearLayout.LayoutParams(-2, -2))
            mid.addView(brand(Gravity.CENTER_HORIZONTAL, 130, 480, 48, 30), top(56))
        } else {
            mid.addView(brand(Gravity.CENTER_HORIZONTAL, 240, 680), LinearLayout.LayoutParams(-2, -2))
            mid.addView(clockBlock(Gravity.CENTER_HORIZONTAL), top(48))
        }
        front.addView(mid, LayoutParams(ui.px(if (panel) 1104 else if (big) 1640 else 1240), -2, Gravity.CENTER))
        val row = LinearLayout(context).apply { gravity = Gravity.END or Gravity.BOTTOM }
        if (big && !panel) row.addView(weather, LinearLayout.LayoutParams(0, -2, 1f))
        qrBlock()?.let { row.addView(it) }
        bottom(row)
    }

    /** Bảng tin: một dải thương hiệu + giờ ở trên, ba cột widget bên dưới. */
    private fun board() {
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; clipChildren = false }
        if (Store.logo.exists()) Ui.logo(Store.logo, c, ui.px(lw(420)), ui.px(lh(130, 160)))?.let { b ->
            val s = scale(b.width, b.height, lw(420), lh(130, 160))
            row.addView(ImageView(context).apply { setImageBitmap(b) },
                LinearLayout.LayoutParams(Math.round(b.width * s), Math.round(b.height * s)).apply { marginEnd = ui.px(36) })
        }
        row.addView(column(Gravity.START).apply {
            if (c.company.isNotEmpty()) addView(ui.name(c, 50, ui.head, ink, 145).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            if (c.slogan.isNotEmpty()) addView(ui.slogan(c, 30, ui.body, soft, 145).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, top(6))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(column(Gravity.END).apply {
            clock.gravity = Gravity.END
            fitClock(160)
            if (c.clock) addView(drawn ?: clock, top(0))
            if (c.date) addView(date, top(4))
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = ui.px(36) })
        front.addView(row, LayoutParams(-1, ui.px(160), Gravity.TOP))
        bottom(LinearLayout(context))
    }

    /** Lời chúc cỡ lớn ở giữa; giờ nhỏ ở góc dưới. */
    private fun greet() {
        sky.maxWidth = ui.px(370)
        if (!panel) front.addView(weather, LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
        val w = if (panel) 1104 else 1640
        greeting.maxWidth = ui.px(w)
        greetSub.maxWidth = ui.px(w)
        val mid = column(Gravity.CENTER_HORIZONTAL, true)
        fitMid = mid
        if (Store.logo.exists()) Ui.logo(Store.logo, c, ui.px(lw(620)), ui.px(lh(170)))?.let { b ->
            val s = scale(b.width, b.height, lw(620), lh(170))
            mid.addView(ImageView(context).apply { setImageBitmap(b) }, LinearLayout.LayoutParams(Math.round(b.width * s), Math.round(b.height * s)))
        } else if (c.company.isNotEmpty()) mid.addView(ui.name(c, 44, ui.bold, soft).apply { gravity = Gravity.CENTER; maxLines = 2 })
        mid.addView(greeting, top(if (mid.childCount > 0) 36 else 0))
        mid.addView(greetSub, top(26))
        mid.addView(count, top(34))
        front.addView(mid, LayoutParams(ui.px(w), -2, Gravity.CENTER))
        val row = LinearLayout(context).apply { gravity = Gravity.BOTTOM; clipChildren = false }
        row.addView(smallClock(Gravity.START), LinearLayout.LayoutParams(0, -2, 1f))
        qrBlock()?.let { row.addView(it) }
        bottom(row)
    }

    /** Video chiếm cả màn hình, một dải nhỏ ở đáy. YouTube thì dải này nằm ngoài khung phát. */
    private fun video() {
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; clipChildren = false }
        if (Store.logo.exists()) Ui.logo(Store.logo, c, ui.px(lw(380)), ui.px(lh(92, 116)))?.let { b ->
            val s = scale(b.width, b.height, lw(380), lh(92, 116))
            row.addView(ImageView(context).apply { setImageBitmap(b) }, LinearLayout.LayoutParams(Math.round(b.width * s), Math.round(b.height * s)).apply { marginEnd = ui.px(36) })
        }
        val mid = FrameLayout(context)
        noticeBox()
        mid.addView(noticeBar, LayoutParams(-1, -2, Gravity.CENTER_VERTICAL))
        title = column(Gravity.START).apply {
            if (c.company.isNotEmpty()) addView(ui.name(c, 44, ui.head, ink, 120).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            if (c.slogan.isNotEmpty()) addView(ui.slogan(c, 28, ui.body, soft, 120).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, top(4))
        }.also { mid.addView(it, LayoutParams(-1, -2, Gravity.CENTER_VERTICAL)) }
        row.addView(mid, LinearLayout.LayoutParams(0, -1, 1f))
        row.addView(smallClock(Gravity.END), LinearLayout.LayoutParams(-2, -2).apply { marginStart = ui.px(36) })
        front.addView(row, LayoutParams(-1, ui.px(116), Gravity.BOTTOM))
    }

    private fun smallClock(g: Int) = column(g).apply {
        clock.gravity = g
        if (video) fitClock(116)
        if (c.clock) addView(drawn ?: clock, top(0))
        if (c.date) addView(date, top(4))
        if (c.lunar && !video) addView(lunar, top(4))
    }

    /** Cỡ chữ lớn nhất mà lời chúc vẫn gọn trong hai dòng và không từ nào bị cắt giữa chừng. */
    private fun setGreeting(t: String) {
        if (greeting.text.toString() == t && t.isNotEmpty()) return
        val w = greeting.maxWidth - greeting.paddingLeft - greeting.paddingRight
        val paint = android.text.TextPaint(greeting.paint)
        var size = 190
        while (size > 60) {
            paint.textSize = ui.px(size).toFloat()
            @Suppress("DEPRECATION")
            val lines = android.text.StaticLayout(t, paint, w, android.text.Layout.Alignment.ALIGN_CENTER, 1f, 0f, true).lineCount
            // một dòng nếu chữ còn đủ lớn, để không rớt lẻ một từ xuống dòng hai
            if (lines <= (if (size > 136) 1 else 2) && t.split(' ', '\n').all { paint.measureText(it) <= w }) break
            size -= 6
        }
        greeting.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(size).toFloat())
        greeting.text = t
        greeting.visibility = if (t.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun setIf(v: android.widget.TextView, t: String) {
        if (v.text.toString() != t) v.text = t
        v.visibility = if (t.isEmpty()) View.GONE else View.VISIBLE
    }

    /** Kiểu bảo vệ tấm nền OLED: một khối nhỏ, đổi chỗ liên tục. */
    private fun float() {
        val box = column(Gravity.CENTER_HORIZONTAL, true)
        box.addView(brand(Gravity.CENTER_HORIZONTAL, 170, 620), LinearLayout.LayoutParams(-2, -2))
        box.addView(clockBlock(Gravity.CENTER_HORIZONTAL), top(30))
        front.addView(box, LayoutParams(-2, -2, Gravity.CENTER))
        floating = box
    }

    private fun bottom(row: View) {
        val col = column(Gravity.START, true).apply { clipChildren = false }
        foot = col
        col.addView(row, LinearLayout.LayoutParams(-1, -2))
        noticeBox()
        col.addView(noticeBar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.px(40) })
        front.addView(col, LayoutParams(-1, -2, Gravity.BOTTOM))
    }

    private fun noticeBox() {
        noticeBar.gravity = Gravity.CENTER_VERTICAL
        noticeBar.background = ui.box(0x8C0B1220.toInt(), 18)
        noticeBar.setPadding(ui.px(28), ui.px(22), ui.px(32), ui.px(22))
        noticeBar.addView(View(context).apply { background = ui.box(accent, 4) },
            LinearLayout.LayoutParams(ui.px(8), ui.px(48)).apply { marginEnd = ui.px(26) })
        if (c.ticker) {
            // khung cắt chữ chạy, cao đúng một dòng
            notice.setSingleLine()
            notice.ellipsize = null
            noticeBar.addView(FrameLayout(context).apply { addView(notice, LayoutParams(-2, -2, Gravity.CENTER_VERTICAL)) }, LinearLayout.LayoutParams(0, ui.px(48), 1f))
        } else noticeBar.addView(notice, LinearLayout.LayoutParams(0, -2, 1f))
        noticeBar.visibility = View.GONE
    }

    private fun qrBlock(): View? {
        val content = c.qrContent() ?: return null
        val label = c.qrLabel.ifEmpty { if (c.qr == "wifi") "Wi-Fi: ${c.ssid}" else "" }
        c.boxes.find { it.id == "qr" }?.let { freeQr = placedQr(content, label, it); return null }
        return column(Gravity.CENTER_HORIZONTAL).apply {
            val img = runCatching { ui.qr(content, 210) }.getOrNull() ?: return null
            // không theo bề rộng của chữ bên dưới – nhãn dài làm khung trắng bị kéo rộng
            addView(img, LinearLayout.LayoutParams(-2, -2))
            if (label.isNotEmpty()) addView(ui.shadow(ui.text(28, ui.bold, ink)).apply {
                text = label; gravity = Gravity.CENTER; maxWidth = ui.px(if (panel) 300 else 420); maxLines = 3
            }, top(16))
        }
    }

    /** Mã QR tự đặt chỗ: ô trắng ở đúng góc, cỡ đã kéo; chữ canh giữa bên dưới (khớp `QrBlock` của tDesKit PC). */
    private fun placedQr(content: String, label: String, b: Box): View? {
        val w = QR_W * b.s / 100
        val size = 28 * b.s / 100
        val x = b.x.coerceAtMost(1920 - w)
        val y = b.y.coerceAtMost(1080 - w - (if (label.isEmpty()) 0 else size * 2))
        val pad = ui.px(14 * b.s / 100)
        val bmp = runCatching { Ui.qrBitmap(content, ui.px(w) - 2 * pad) }.getOrNull() ?: return null
        return FrameLayout(context).apply {
            addView(ImageView(context).apply {
                setImageBitmap(bmp)
                background = ui.box(Color.WHITE, 16 * b.s / 100)
                setPadding(pad, pad, pad, pad)
            }, LayoutParams(ui.px(w), ui.px(w)).apply { leftMargin = ui.px(x); topMargin = ui.px(y) })
            val mid = x + w / 2
            val lw = minOf(420 * b.s / 100, 2 * minOf(mid, 1920 - mid))
            if (label.isNotEmpty()) addView(ui.shadow(ui.text(size, ui.bold, ink)).apply {
                text = label; gravity = Gravity.CENTER_HORIZONTAL; maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            }, LayoutParams(ui.px(lw), -2).apply { leftMargin = ui.px(mid - lw / 2); topMargin = ui.px(y + w + 16 * b.s / 100) })
        }
    }

    private fun tick() {
        val t = now()
        // tới giờ đổi màn hình theo lịch phát: dựng lại
        if (ticks > 0 && ticks % 5 == 0 && Schedule.now(Store.config, t) != plan) return Store.changed()
        val h = t.get(Calendar.HOUR_OF_DAY)
        val m = t.get(Calendar.MINUTE)
        if (drawn != null) drawn.update(t) else {
            clock.text = Dates.clock(h, m, c.clock24, if (c.clockSec) t.get(Calendar.SECOND) else -1)
            // giữ bề rộng cố định – không thì cả khối giờ giật qua lại mỗi giây
            if (c.clockSec) clock.minWidth = Math.ceil(clock.paint.measureText(clock.text.toString().replace(Regex("\\d"), wide)).toDouble()).toInt()
        }
        date.text = Dates.date(t, c.lang)
        lunar.text = Dates.lunar(t, c.lang)
        if (c.layout == "greet") {
            setGreeting(Occasion.fill(c.greeting, t))
            setIf(greetSub, Occasion.fill(c.greetSub, t))
            setIf(count, if (c.greetCount) Occasion.countdown(c.occasion, t, c.lang == "en") else "")
        }

        val w = if (c.weather) Net.weatherFor(c) else null
        widgets?.let { v ->
            val s = w?.let { Sky.of(it.symbol, c.lang) }
            v.update(t, Widgets.Wx(w?.let { "${it.temp}°" } ?: "–°",
                listOf(c.place, s?.second ?: "").filter { it.isNotEmpty() }.joinToString(" · "), ""), s?.first ?: R.drawable.ic_cloud, Live.extra(t))
            placeClip()
        }
        weather.visibility = if (w == null || widgets != null || video) View.GONE else View.VISIBLE
        if (w != null) {
            temp.text = "${w.temp}°"
            val s = Sky.of(w.symbol, c.lang)
            sky.text = listOf(c.place, s.second).filter { it.isNotEmpty() }.joinToString(" · ")
            weatherIcon.setImageResource(s.first)
        }

        val minute = h * 60 + m
        val weekday = (t.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1
        val on = c.notices.filter { it.text.isNotEmpty() && it.activeAt(minute, weekday) }
        if (c.ticker) setTicker(on.joinToString("     •     ") { it.text.replace('\n', ' ') })
        else setNotice(if (on.isEmpty()) null else on[(ticks / c.noticeSec) % on.size].text)

        title?.visibility = if (noticeBar.visibility == View.VISIBLE) View.GONE else View.VISIBLE

        if (ticks % 60 == 0) {
            Net.tick(context)
            if (ticks > 0 && floating == null) drift()
        }
        if (ticks > 0 && ticks % 20 == 0) floating?.let(::jump)
        ticks++
        main.postDelayed(::tick, 1000 - System.currentTimeMillis() % 1000)
    }

    /** Chữ chạy: mọi thông báo đang tới giờ nối thành một dòng, trôi đều từ phải sang trái. */
    private fun setTicker(t: String) {
        if (t == noticeText.orEmpty()) return
        noticeText = t
        run?.cancel()
        noticeBar.visibility = if (t.isEmpty()) View.GONE else View.VISIBLE
        if (t.isEmpty()) return
        notice.text = t
        val w = notice.paint.measureText(t)
        // FrameLayout ép chữ vừa khung – đặt bề rộng thật để không bị cắt
        notice.layoutParams = notice.layoutParams.apply { width = Math.ceil(w.toDouble()).toInt() + 2 }
        noticeBar.post {
            val from = (notice.parent as View).width.toFloat()
            run = ObjectAnimator.ofFloat(notice, View.TRANSLATION_X, from, -w).apply {
                duration = ((from + w) / ui.px(150) * 1000).toLong().coerceAtLeast(1000)
                interpolator = LinearInterpolator()
                repeatCount = ObjectAnimator.INFINITE
                start()
            }
        }
    }

    private fun setNotice(t: String?) {
        if (t == noticeText) return
        val first = noticeText == null
        noticeText = t
        if (t == null) {
            noticeBar.visibility = View.GONE
        } else if (first) {
            notice.text = t
            noticeBar.visibility = View.VISIBLE
        } else {
            notice.animate().alpha(0f).setDuration(350).withEndAction {
                notice.text = t
                notice.animate().alpha(1f).setDuration(350).start()
            }.start()
        }
    }

    /** Mỗi phút xê dịch vài điểm ảnh để không lưu bóng logo trên màn hình. */
    private fun drift() {
        val x = ui.px(Random.nextInt(-14, 15)).toFloat()
        val y = ui.px(Random.nextInt(-10, 11)).toFloat()
        listOfNotNull(front, widgets, clip, freeQr).forEach { it.animate().translationX(x).translationY(y).setDuration(4000).start() }
    }

    private fun jump(v: View) {
        v.animate().alpha(0f).setDuration(900).withEndAction {
            val mx = ((width - v.width) / 2 - ui.px(96)).coerceAtLeast(1)
            val my = ((height - v.height) / 2 - ui.px(60)).coerceAtLeast(1)
            v.translationX = Random.nextInt(-mx, mx + 1).toFloat()
            v.translationY = Random.nextInt(-my, my + 1).toFloat()
            v.animate().alpha(1f).setDuration(900).start()
        }.start()
    }

    private fun placeClip() {
        val v = clip ?: return
        val o = widgets?.ops?.find { it.kind == 'v' }
        v.visibility = if (o == null) View.INVISIBLE else View.VISIBLE
        if (o == null) return
        val p = v.layoutParams as LayoutParams
        val l = ui.px(o.x)
        val t = ui.px(o.y)
        val w = ui.px(o.x + o.w) - l
        val h = ui.px(o.y + o.h) - t
        if (p.leftMargin == l && p.topMargin == t && p.width == w && p.height == h) return
        v.layoutParams = LayoutParams(w, h).apply { leftMargin = l; topMargin = t }
    }

    fun stop() {
        main.removeCallbacksAndMessages(null)
        run?.cancel()
        listOf(notice, front, floating, widgets, clip, freeQr).forEach { it?.animate()?.cancel() }
        effect?.stop()
        yt?.stop()
        (clip as? YoutubeView)?.stop()
        (clip as? BackgroundView)?.stop()
        bg.stop()
        Music.release()
    }

    private companion object {
        /** Khung YouTube 16:9; phần còn lại của màn hình (gần 200) cho dải chữ bên dưới. */
        const val YT_W = 1568
        /** Ô trắng của mã QR ở cỡ 100 %. */
        const val QR_W = 238

        /** Tên và giờ thu vào một dải trên cùng, bên dưới là widget hoặc thực đơn. */
        fun wideLayout(c: Config) = c.layout == "board" || c.layout == "menu"
        fun small(c: Config) = c.layout == "greet" || c.layout == "video"

        /** Bề rộng dành cho giờ và ngày. [grow]: chữ đã phóng to, phải chừa chỗ cho mã QR cùng hàng (khớp `ClockRoom` của tDesKit PC). */
        fun room(c: Config, grow: Boolean) = when {
            wideLayout(c) || small(c) -> 620
            c.layout == "clock" && !Widgets.active(c) -> 1640
            grow && (c.layout == "corner" || c.layout == "right") && Widgets.active(c) && c.qrContent() != null && c.boxes.none { it.id == "qr" } -> 760
            else -> 1080
        }

        /** Dải trên cùng và dải đáy thấp, xem thêm [fitClock]. */
        fun clockCap(c: Config) = if (wideLayout(c) || c.layout == "video") 150 else 200
        fun dateCap(c: Config) = if ((wideLayout(c) || c.layout == "video") && c.clock) 150 else 200
        fun dateSize(c: Config) = when (c.layout) { "clock" -> 52; "board", "menu" -> 30; "greet", "video" -> 28; else -> 40 }
        fun lunarSize(c: Config) = when (c.layout) { "clock" -> 38; "greet", "video" -> 24; else -> 32 }

        fun digitalSize(c: Config): Int {
            val n = when (c.layout) { "board", "menu" -> 96; "greet" -> 76; "video" -> 56; "float" -> 150; "clock" -> if (!Widgets.active(c)) 320 else if (c.clock24) 240 else 200; else -> 170 }
            return if (!c.clockSec) n else if (c.clock24) n * 85 / 100 else n * 66 / 100
        }

        fun drawnSize(c: Config) = when (c.layout) {
            "board", "menu" -> if (c.clockStyle == "analog") 118 else 108
            "greet" -> if (c.clockStyle == "analog") 150 else 100
            "video" -> 74
            "float" -> if (c.clockStyle == "analog") 300 else 200
            "clock" -> if (c.clockStyle == "analog") 470 else 340
            else -> if (c.clockStyle == "analog") 330 else 220
        }
    }
}

/** Vẽ các nét do [Widgets] tính, co theo màn hình thật. */
@SuppressLint("ViewConstructor")
class WidgetsView(ctx: Context, private val ui: Ui, private val c: Config) : View(ctx) {
    var ops = emptyList<Op>()
        private set
    private val ink = Color.parseColor(c.textColor)
    private var key = ""
    private var icon = 0
    private val qrs = HashMap<String, android.graphics.Bitmap?>()
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)

    fun update(t: Calendar, wx: Widgets.Wx, iconRes: Int, x: Widgets.Extra) {
        val now = Widgets.Now(Widgets.Date(t.get(Calendar.YEAR), t.get(Calendar.MONTH) + 1, t.get(Calendar.DAY_OF_MONTH)),
            t.get(Calendar.HOUR_OF_DAY) * 60 + t.get(Calendar.MINUTE), t.timeZone.getOffset(t.timeInMillis) / 60000)
        val k = "${now.date} ${now.minute} ${now.offset} ${wx.temp} ${wx.sky} $iconRes ${x.fxDate} ${x.fx.size} ${x.timer} ${x.timerName} ${x.score?.joinToString()} ${x.teamA}|${x.teamB} ${x.guest} ${x.queue} ${x.counter} " + (if (c.layout == "menu") x.tick else 0)
        if (k == key) return
        key = k
        icon = iconRes
        ops = Widgets.build(c, now, wx, x).ops
        invalidate()
    }

    override fun onDraw(cv: Canvas) {
        for (o in ops) when (o.kind) {
            'r' -> {
                fill.color = o.color
                val r = ui.px(o.size).toFloat()
                cv.drawRoundRect(ui.px(o.x).toFloat(), ui.px(o.y).toFloat(), ui.px(o.x + o.w).toFloat(), ui.px(o.y + o.h).toFloat(), r, r, fill)
            }
            'v' -> {
                fill.color = o.color
                cv.drawRect(ui.px(o.x).toFloat(), ui.px(o.y).toFloat(), ui.px(o.x + o.w).toFloat(), ui.px(o.y + o.h).toFloat(), fill)
            }
            'i' -> context.getDrawable(icon)?.apply { setBounds(ui.px(o.x), ui.px(o.y), ui.px(o.x + o.w), ui.px(o.y + o.h)); draw(cv) }
            'q' -> {
                if (qrs.size > 8) qrs.clear()
                qrs.getOrPut(o.text) { runCatching { Ui.qrBitmap(o.text, ui.px(o.w)) }.getOrNull() }
                    ?.let { cv.drawBitmap(it, null, android.graphics.Rect(ui.px(o.x), ui.px(o.y), ui.px(o.x + o.w), ui.px(o.y + o.h)), smooth) }
            }
            else -> if (o.text.isNotEmpty()) {
                tp.typeface = when (o.font) { 'h' -> ui.head; 'b' -> ui.bold; else -> ui.body }
                tp.textSize = ui.px(o.size * 10) / 10f
                tp.color = if (o.color == Color.WHITE) ink else o.color
                val w = ui.px(o.w)
                val l = StaticLayout.Builder.obtain(o.text, 0, o.text.length, tp, w).setIncludePad(false).setMaxLines(o.lines)
                    .setEllipsize(TextUtils.TruncateAt.END).setEllipsizedWidth(w)
                    .setAlignment(when (o.align) { 1 -> Layout.Alignment.ALIGN_CENTER; 2 -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_NORMAL }).build()
                cv.save()
                cv.translate(ui.px(o.x).toFloat(), ui.px(o.y) + (ui.px(o.h) - l.height) / 2f)
                l.draw(cv)
                cv.restore()
            }
        }
    }
}

object Dates {
    /** Ngày dài nhất, để tính cỡ chữ vừa chỗ. */
    const val LONG_VI = "Chủ nhật, 28/08/2028"
    const val LONG_EN = "Wednesday, September 28, 2028"
    private val VI = arrayOf("Chủ nhật", "Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy")

    fun clock(h: Int, m: Int, h24: Boolean, s: Int = -1): String {
        val sec = if (s < 0) "" else String.format(Locale.US, ":%02d", s)
        return if (h24) String.format(Locale.US, "%02d:%02d", h, m) + sec
        else String.format(Locale.US, "%d:%02d%s %s", if (h % 12 == 0) 12 else h % 12, m, sec, if (h < 12) "AM" else "PM")
    }

    fun date(t: Calendar, lang: String): String =
        if (lang == "en") java.text.SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.US).apply { timeZone = t.timeZone }.format(t.time)
        else String.format(Locale.US, "%s, %02d/%02d/%d", VI[t.get(Calendar.DAY_OF_WEEK) - 1],
            t.get(Calendar.DAY_OF_MONTH), t.get(Calendar.MONTH) + 1, t.get(Calendar.YEAR))

    fun lunar(t: Calendar, lang: String): String {
        val l = Lunar.of(t.get(Calendar.DAY_OF_MONTH), t.get(Calendar.MONTH) + 1, t.get(Calendar.YEAR))
        return if (lang == "en") "Lunar ${l.day}/${l.month}" + (if (l.leap) " (leap)" else "")
        else "Âm lịch ${l.day}/${l.month}" + (if (l.leap) " nhuận" else "") + " · ${l.yearName}"
    }
}

/** Mã thời tiết của MET Norway → biểu tượng Lucide + chữ. */
object Sky {
    fun of(symbol: String, lang: String): Pair<Int, String> {
        val night = symbol.endsWith("_night")
        val s = symbol.substringBefore('_')
        val vi = lang != "en"
        fun p(icon: Int, v: String, e: String) = icon to (if (vi) v else e)
        return when {
            s.contains("thunder") -> p(R.drawable.ic_cloud_lightning, "Mưa dông", "Thunderstorm")
            s.startsWith("heavy") && s.contains("rain") -> p(R.drawable.ic_cloud_rain, "Mưa to", "Heavy rain")
            s.startsWith("light") && s.contains("rain") -> p(R.drawable.ic_cloud_rain, "Mưa nhỏ", "Light rain")
            s.contains("rain") -> p(R.drawable.ic_cloud_rain, "Có mưa", "Rain")
            s.contains("snow") || s.contains("sleet") -> p(R.drawable.ic_cloud_snow, "Tuyết", "Snow")
            s == "fog" -> p(R.drawable.ic_cloud_fog, "Sương mù", "Fog")
            s == "clearsky" -> if (night) p(R.drawable.ic_moon, "Quang mây", "Clear") else p(R.drawable.ic_sun, "Nắng", "Sunny")
            s == "fair" || s == "partlycloudy" ->
                p(if (night) R.drawable.ic_cloud_moon else R.drawable.ic_cloud_sun, "Ít mây", "Partly cloudy")
            s == "cloudy" -> p(R.drawable.ic_cloud, "Nhiều mây", "Cloudy")
            else -> p(R.drawable.ic_cloud, "", "")
        }
    }
}
