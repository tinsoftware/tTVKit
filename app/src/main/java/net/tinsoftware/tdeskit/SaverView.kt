package net.tinsoftware.tdeskit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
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
    private val ui = Ui(ctx)
    private val main = Handler(Looper.getMainLooper())
    private val accent = Color.parseColor(c.accent)
    private val bg = BackgroundView(ctx, c, Store.mediaFiles())
    private val front = FrameLayout(ctx)

    private val clock = ui.shadow(ui.text(if (c.layout == "float") 150 else 170, ui.head))
    private val date = ui.shadow(ui.text(40, ui.bold))
    private val lunar = ui.shadow(ui.text(32, ui.body, SOFT))
    private val weather = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
    private val weatherIcon = ImageView(ctx)
    private val temp = ui.shadow(ui.text(60, ui.head))
    private val sky = ui.shadow(ui.text(30, ui.body, SOFT))
    private val notice = ui.text(38, ui.bold).apply {
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        setLineSpacing(0f, 1.15f)
    }
    private val noticeBar = LinearLayout(ctx)
    private var floating: View? = null
    private var ticks = 0
    private var noticeText: String? = null

    init {
        setBackgroundColor(Color.BLACK)
        addView(bg, LayoutParams(-1, -1))
        // chừa mép 5% – nhiều TV cắt viền hình
        front.setPadding(ui.px(96), ui.px(64), ui.px(96), ui.px(60))
        front.clipToPadding = false
        front.clipChildren = false
        addView(front, LayoutParams(-1, -1))
        weather.addView(weatherIcon, LinearLayout.LayoutParams(ui.px(84), ui.px(84)).apply { marginEnd = ui.px(22) })
        weather.addView(column(Gravity.START).apply { addView(temp); addView(sky, top(6)) })
        when (c.layout) {
            "center" -> center()
            "float" -> float()
            else -> corner()
        }
        tick()
    }

    private fun column(g: Int) = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = g }
    private fun top(m: Int) = LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.px(m) }

    private fun brand(g: Int, logoH: Int, logoW: Int): LinearLayout = column(g).apply {
        if (Store.logo.exists()) {
            Ui.decode(Store.logo, ui.px(logoW), ui.px(logoH))?.let { b ->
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
            addView(ui.shadow(ui.text(if (g == Gravity.START) 52 else 76, ui.head)).apply {
                text = c.company; gravity = g; maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            }, top(22))
        }
        if (c.slogan.isNotEmpty()) {
            addView(ui.shadow(ui.text(if (g == Gravity.START) 32 else 38, ui.body, SOFT)).apply {
                text = c.slogan; gravity = g; maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            }, top(12))
        }
    }

    private fun scale(w: Int, h: Int, mw: Int, mh: Int) = minOf(ui.px(mw) / w.toFloat(), ui.px(mh) / h.toFloat())

    private fun clockBlock(g: Int) = column(g).apply {
        if (c.clock) addView(clock, top(0))
        if (c.date) addView(date, top(14))
        if (c.lunar) addView(lunar, top(10))
    }

    private fun corner() {
        front.addView(brand(Gravity.START, 170, 620), LayoutParams(ui.px(1150), -2, Gravity.TOP or Gravity.START))
        front.addView(weather, LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
        val row = LinearLayout(context).apply { gravity = Gravity.BOTTOM; clipChildren = false }
        row.addView(clockBlock(Gravity.START), LinearLayout.LayoutParams(0, -2, 1f))
        qrBlock()?.let { row.addView(it) }
        bottom(row)
    }

    private fun center() {
        // chừa chỗ hai bên: logo ngang dài không chạm khối thời tiết ở góc
        sky.maxWidth = ui.px(370)
        front.addView(weather, LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
        val mid = column(Gravity.CENTER_HORIZONTAL)
        mid.addView(brand(Gravity.CENTER_HORIZONTAL, 240, 680), LinearLayout.LayoutParams(-2, -2))
        mid.addView(clockBlock(Gravity.CENTER_HORIZONTAL), top(48))
        front.addView(mid, LayoutParams(ui.px(1240), -2, Gravity.CENTER).apply {
            bottomMargin = if (c.notices.isEmpty()) 0 else ui.px(90)
        })
        val row = LinearLayout(context).apply { gravity = Gravity.END or Gravity.BOTTOM }
        qrBlock()?.let { row.addView(it) }
        bottom(row)
    }

    /** Kiểu bảo vệ tấm nền OLED: một khối nhỏ, đổi chỗ liên tục. */
    private fun float() {
        val box = column(Gravity.CENTER_HORIZONTAL)
        box.addView(brand(Gravity.CENTER_HORIZONTAL, 170, 620), LinearLayout.LayoutParams(-2, -2))
        box.addView(clockBlock(Gravity.CENTER_HORIZONTAL), top(30))
        front.addView(box, LayoutParams(-2, -2, Gravity.CENTER))
        floating = box
    }

    private fun bottom(row: View) {
        val col = column(Gravity.START).apply { clipChildren = false }
        col.addView(row, LinearLayout.LayoutParams(-1, -2))
        noticeBar.gravity = Gravity.CENTER_VERTICAL
        noticeBar.background = ui.box(0x8C0B1220.toInt(), 18)
        noticeBar.setPadding(ui.px(28), ui.px(22), ui.px(32), ui.px(22))
        noticeBar.addView(View(context).apply { background = ui.box(accent, 4) },
            LinearLayout.LayoutParams(ui.px(8), ui.px(48)).apply { marginEnd = ui.px(26) })
        noticeBar.addView(notice, LinearLayout.LayoutParams(0, -2, 1f))
        noticeBar.visibility = View.GONE
        col.addView(noticeBar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.px(40) })
        front.addView(col, LayoutParams(-1, -2, Gravity.BOTTOM))
    }

    private fun qrBlock(): View? {
        val content = c.qrContent() ?: return null
        return column(Gravity.CENTER_HORIZONTAL).apply {
            val img = runCatching { ui.qr(content, 210) }.getOrNull() ?: return null
            // không theo bề rộng của chữ bên dưới – nhãn dài làm khung trắng bị kéo rộng
            addView(img, LinearLayout.LayoutParams(-2, -2))
            val label = c.qrLabel.ifEmpty { if (c.qr == "wifi") "Wi-Fi: ${c.ssid}" else "" }
            if (label.isNotEmpty()) addView(ui.shadow(ui.text(28, ui.bold)).apply {
                text = label; gravity = Gravity.CENTER; maxWidth = ui.px(420); maxLines = 2
            }, top(16))
        }
    }

    private fun tick() {
        val t = now()
        val h = t.get(Calendar.HOUR_OF_DAY)
        val m = t.get(Calendar.MINUTE)
        clock.text = Dates.clock(h, m, c.clock24)
        date.text = Dates.date(t, c.lang)
        lunar.text = Dates.lunar(t, c.lang)

        val w = if (c.weather) Net.weatherFor(c) else null
        weather.visibility = if (w == null) View.GONE else View.VISIBLE
        if (w != null) {
            temp.text = "${w.temp}°"
            val s = Sky.of(w.symbol, c.lang)
            sky.text = listOf(c.place, s.second).filter { it.isNotEmpty() }.joinToString(" · ")
            weatherIcon.setImageResource(s.first)
        }

        val minute = h * 60 + m
        val weekday = (t.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1
        val on = c.notices.filter { it.text.isNotEmpty() && it.activeAt(minute, weekday) }
        setNotice(if (on.isEmpty()) null else on[(ticks / c.noticeSec) % on.size].text)

        if (ticks % 60 == 0) {
            Net.tick(context)
            if (ticks > 0 && floating == null) drift()
        }
        if (ticks > 0 && ticks % 20 == 0) floating?.let(::jump)
        ticks++
        main.postDelayed(::tick, 1000 - System.currentTimeMillis() % 1000)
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
        front.animate().translationX(ui.px(Random.nextInt(-14, 15)).toFloat())
            .translationY(ui.px(Random.nextInt(-10, 11)).toFloat()).setDuration(4000).start()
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

    fun stop() {
        main.removeCallbacksAndMessages(null)
        listOf(notice, front, floating).forEach { it?.animate()?.cancel() }
        bg.stop()
    }

    private companion object { const val SOFT = 0xFFE2E8F0.toInt() }
}

object Dates {
    private val VI = arrayOf("Chủ nhật", "Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy")

    fun clock(h: Int, m: Int, h24: Boolean) =
        if (h24) String.format(Locale.US, "%02d:%02d", h, m)
        else String.format(Locale.US, "%d:%02d %s", if (h % 12 == 0) 12 else h % 12, m, if (h < 12) "AM" else "PM")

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
