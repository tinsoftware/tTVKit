package net.tinsoftware.tdeskit

import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/**
 * Đồng hồ kim / LED / thẻ lật, hình nền dựng sẵn, bộ phông và bảng màu. Thuật toán thuần, tọa độ nguyên.
 * Bản Pascal: tdk_tvdecor.pas của tDesKit – đổi một bên thì đổi cả hai, rồi chép tv-decor.txt sang tests/ bên đó.
 */
class Shape(val color: Int, val pts: List<IntArray>, val text: String = "", val size: Int = 0)

class Drawing(val w: Int, val h: Int, val shapes: List<Shape>) {
    /** Mã băm FNV-1a – so với bản PC mà không phải lưu hàng nghìn tọa độ. */
    fun hash(): String {
        var v = 0x811C9DC5.toInt()
        fun add(n: Int) { for (i in 0..3) { v = v xor (n ushr (i * 8) and 255); v *= 16777619 } }
        add(w); add(h)
        for (s in shapes) {
            add(s.color); add(s.size)
            s.text.toByteArray().forEach { add(it.toInt() and 255) }
            for (p in s.pts) { add(p.size); p.forEach(::add) }
        }
        return String.format(Locale.US, "%08X", v) + " " + shapes.size
    }
}

class Theme(val id: String, val vi: String, val en: String, val accent: String, val color1: String, val color2: String, val text: String, val clock: String)

object Decor {
    val CLOCKS = listOf("digital", "analog", "led", "flip")
    val BACKS = listOf("plain", "waves", "hills", "hex", "dots", "rays", "bokeh", "stars", "geo", "blossom")
    val FONTS = listOf("tech", "modern", "serif", "round", "hand", "poster")
    val THEMES = listOf(
        Theme("blue", "Xanh dương", "Blue", "#3D9BFF", "#0F172A", "#1D4ED8", "#FFFFFF", "#FFFFFF"),
        Theme("night", "Đêm", "Night", "#FBBF24", "#020617", "#1E293B", "#F8FAFC", "#FDE68A"),
        Theme("forest", "Rừng", "Forest", "#A3E635", "#052E16", "#15803D", "#F7FEE7", "#D9F99D"),
        Theme("ocean", "Biển", "Ocean", "#22D3EE", "#082F49", "#0E7490", "#ECFEFF", "#A5F3FC"),
        Theme("sunset", "Hoàng hôn", "Sunset", "#FDBA74", "#4C1D95", "#C2410C", "#FFF7ED", "#FED7AA"),
        Theme("tet", "Tết", "Lunar New Year", "#FACC15", "#7F1D1D", "#B91C1C", "#FEF9C3", "#FDE047"),
        Theme("rose", "Hồng", "Rose", "#F9A8D4", "#500724", "#BE185D", "#FDF2F8", "#FBCFE8"),
        Theme("violet", "Tím", "Violet", "#C4B5FD", "#1E1B4B", "#6D28D9", "#F5F3FF", "#DDD6FE"),
        Theme("coffee", "Cà phê", "Coffee", "#FCD34D", "#1C1917", "#78350F", "#FEF3C7", "#FDE68A"),
        Theme("noel", "Giáng sinh", "Christmas", "#F87171", "#022C22", "#166534", "#F0FDF4", "#FECACA"),
    )

    /** Nhích thêm một chút để số đúng nửa (x.5) làm tròn như nhau trên mọi máy. */
    private fun r(v: Double) = floor(v + 0.500001).toInt()
    private fun two(n: Int) = String.format(Locale.US, "%02d", n)
    private fun alpha(c: Int, a: Int) = (c and 0xFFFFFF) or (a shl 24)

    private fun circle(x: Int, y: Int, rad: Int, n: Int) = IntArray(n * 2) {
        val a = 2 * PI * (it / 2) / n
        if (it % 2 == 0) r(x + rad * sin(a)) else r(y - rad * cos(a))
    }

    private fun rect(x: Int, y: Int, w: Int, h: Int) = intArrayOf(x, y, x + w, y, x + w, y + h, x, y + h)

    private fun round(x: Int, y: Int, w: Int, h: Int, rad: Int): IntArray {
        val o = ArrayList<Int>()
        val cx = intArrayOf(x + w - rad, x + w - rad, x + rad, x + rad)
        val cy = intArrayOf(y + rad, y + h - rad, y + h - rad, y + rad)
        for (q in 0..3) for (i in 0..8) {
            val a = PI / 2 * (q + i / 8.0)
            o += r(cx[q] + rad * sin(a)); o += r(cy[q] - rad * cos(a))
        }
        return o.toIntArray()
    }

    /** Hình (dài dọc theo hướng [ang] tính theo phần 1/43200 vòng) từ bán kính [a] tới [b], rộng [wa] ở gốc, [wb] ở ngọn. */
    private fun hand(c: Int, ang: Int, a: Int, b: Int, wa: Int, wb: Int): IntArray {
        val t = 2 * PI * ang / 43200
        val s = sin(t)
        val k = cos(t)
        fun p(d: Int, side: Double) = listOf(r(c + d * s + side * k), r(c - d * k + side * s))
        return (p(a, -wa / 2.0) + p(b, -wb / 2.0) + p(b, wb / 2.0) + p(a, wa / 2.0)).toIntArray()
    }

    fun clock(style: String, h: Int, m: Int, s: Int, sec: Boolean, h24: Boolean, main: Int, accent: Int): Drawing {
        val o = ArrayList<Shape>()
        fun add(c: Int, vararg p: IntArray) { o += Shape(c, p.toList()) }
        fun text(c: Int, x: Int, y: Int, w: Int, hh: Int, size: Int, t: String) { o += Shape(c, listOf(rect(x, y, w, hh)), t, size) }
        val hh = if (h24) h else if (h % 12 == 0) 12 else h % 12
        val ap = if (h24) "" else if (h < 12) "AM" else "PM"
        when (style) {
            "analog" -> {
                val c = 2000
                add(0x40000000, circle(c, c, 1980, 96))
                add(main, circle(c, c, 1990, 96), circle(c, c, 1925, 96))
                for (i in 0 until 60) {
                    val big = i % 5 == 0
                    add(if (big) main else alpha(main, 0x80), hand(c, i * 720, if (big) 1620 else 1740, 1830, if (big) 56 else 22, if (big) 56 else 22))
                }
                listOf("12" to (0 to -1), "3" to (1 to 0), "6" to (0 to 1), "9" to (-1 to 0)).forEach { (t, d) ->
                    text(main, c + d.first * 1320 - 400, c + d.second * 1320 - 260, 800, 520, 440, t)
                }
                add(main, hand(c, (h % 12) * 3600 + m * 60, -220, 1000, 130, 70))
                add(main, hand(c, m * 720 + (if (sec) s * 12 else 0), -260, 1520, 90, 44))
                if (sec) add(accent, hand(c, s * 720, -380, 1680, 34, 20))
                add(accent, circle(c, c, 105, 32))
                return Drawing(4000, 4000, o)
            }
            "led" -> {
                var x = 320
                val body = o.size
                fun digit(d: Int, col: Int, y: Int, w: Int, hg: Int, t: Int) {
                    val on = if (d < 0) 0 else intArrayOf(0x3F, 0x06, 0x5B, 0x4F, 0x66, 0x6D, 0x7D, 0x07, 0x7F, 0x6F)[d]
                    val mid = hg / 2
                    val q = t / 2
                    val g = t / 8
                    // thanh ngang tại cy, thanh đứng tại cx – hai đầu vát nhọn
                    fun hz(cy: Int) = intArrayOf(x + q + g, cy, x + t + g, cy - q, x + w - t - g, cy - q, x + w - q - g, cy, x + w - t - g, cy + q, x + t + g, cy + q)
                    fun vt(cx: Int, y1: Int, y2: Int) = intArrayOf(cx, y1 + g, cx + q, y1 + q + g, cx + q, y2 - q - g, cx, y2 - g, cx - q, y2 - q - g, cx - q, y1 + q + g)
                    val seg = listOf(hz(y + q), vt(x + w - q, y + q, y + mid), vt(x + w - q, y + mid, y + hg - q), hz(y + hg - q),
                        vt(x + q, y + mid, y + hg - q), vt(x + q, y + q, y + mid), hz(y + mid))
                    for (i in 0..6) add(if (on shr i and 1 == 1) col else alpha(col, 0x1A), seg[i])
                    x += w
                }
                digit(if (hh < 10 && !h24) -1 else hh / 10, main, 260, 1100, 2000, 240); x += 220
                digit(hh % 10, main, 260, 1100, 2000, 240); x += 240
                add(main, rect(x, 820, 230, 230), rect(x, 1470, 230, 230)); x += 230 + 240
                digit(m / 10, main, 260, 1100, 2000, 240); x += 220
                digit(m % 10, main, 260, 1100, 2000, 240)
                if (sec) { x += 320; digit(s / 10, accent, 1260, 550, 1000, 130); x += 110; digit(s % 10, accent, 1260, 550, 1000, 130) }
                if (ap.isNotEmpty()) {
                    val at = if (sec) x - 1210 else x + 260
                    text(accent, at, 260, 1210, 560, 560, ap)
                    if (!sec) x += 260 + 1210
                }
                x += 320
                o.add(body, Shape(0x73000000, listOf(round(0, 0, x, 2520, 300))))
                return Drawing(x, 2520, o)
            }
            else -> {   // flip
                var x = 0
                fun card(t: String, col: Int, small: String) {
                    add(0xF2111827.toInt(), round(x, 0, 2500, 2400, 260))
                    add(0x14FFFFFF, round(x, 0, 2500, 1200, 260))
                    text(col, x, 0, 2500, 2400, 1900, t)
                    if (small.isNotEmpty()) text(accent, x + 100, 60, 700, 380, 300, small)
                    add(0xB3000000.toInt(), rect(x, 1180, 2500, 40))
                    x += 2500
                }
                card(if (h24) two(hh) else "$hh", main, ap); x += 220
                card(two(m), main, "")
                if (sec) { x += 220; card(two(s), accent, "") }
                return Drawing(x, 2400, o)
            }
        }
    }

    /** Họa tiết phủ lên nền chuyển màu, khung 19200 × 10800 (1/10 điểm của màn hình 1920 × 1080). */
    fun back(style: String, accent: Int): Drawing {
        val w = 19200
        val h = 10800
        val o = ArrayList<Shape>()
        fun add(c: Int, vararg p: IntArray) { o += Shape(c, p.toList()) }
        var seed = 20261
        fun rnd(n: Int): Int { seed = (seed * 1103515245 + 12345) and 0x7FFFFFFF; return (seed shr 8) % n }
        fun ridge(c: Int, base: Int, a1: Int, l1: Int, a2: Int, l2: Int, ph: Int) {
            val p = ArrayList<Int>()
            for (x in 0..w step 200) {
                p += x
                p += r(base + a1 * sin(2 * PI * (x + ph) / l1) + a2 * sin(2 * PI * (x + 3 * ph) / l2))
            }
            p += listOf(w, h, 0, h)
            add(c, p.toIntArray())
        }
        when (style) {
            "waves" -> {
                ridge(0x12FFFFFF, 5600, 900, 17000, 260, 7000, 0)
                ridge(alpha(accent, 0x24), 6900, 760, 14000, 300, 5600, 4200)
                ridge(0x14FFFFFF, 8100, 620, 11500, 220, 4700, 9100)
                ridge(alpha(accent, 0x30), 9300, 420, 9800, 160, 3900, 2600)
            }
            "hills" -> {
                add(0x0DFFFFFF, circle(14800, 2600, 1700, 64))
                add(0x33FFFFFF, circle(14800, 2600, 1050, 64))
                ridge(0x33000000, 7000, 900, 15000, 420, 4300, 1000)
                ridge(0x4D000000, 8200, 760, 11000, 300, 3100, 5200)
                ridge(0x66000000, 9400, 480, 13000, 260, 2700, 8300)
            }
            "hex" -> {
                val s = 760
                for (row in 0..9) for (col in 0..15) {
                    val cx = r(col * s * 1.7320508) + (if (row % 2 == 1) 658 else 0)
                    val cy = row * s * 3 / 2
                    val k = rnd(100)
                    add(0x14FFFFFF, circle(cx, cy, s - 10, 6), circle(cx, cy, s - 38, 6))
                    if (k < 12) add(alpha(accent, 0x22), circle(cx, cy, s - 60, 6)) else if (k < 22) add(0x0DFFFFFF, circle(cx, cy, s - 60, 6))
                }
            }
            "dots" -> for (row in 0..17) for (col in 0..31) {
                val d = (col * 18 + row * 32) / 12
                add(if ((row + col) % 7 == 0) alpha(accent, 0x55) else 0x1FFFFFFF, circle(300 + col * 600, 300 + row * 600, 24 + d, 12))
            }
            "rays" -> for (i in 0 until 40 step 2) {
                val a = 2 * PI * i / 40
                val b = 2 * PI * (i + 1) / 40
                add(if (i % 8 == 0) alpha(accent, 0x1C) else 0x10FFFFFF, intArrayOf(9600, 11800,
                    r(9600 + 24000 * sin(a)), r(11800 - 24000 * cos(a)), r(9600 + 24000 * sin(b)), r(11800 - 24000 * cos(b))))
            }
            "bokeh" -> repeat(34) {
                val x = rnd(w)
                val y = rnd(h)
                val q = 300 + rnd(1300)
                val a = 10 + rnd(26)
                val c = if (rnd(3) == 0) accent else 0xFFFFFF
                add(alpha(c, a), circle(x, y, q, 56))
                add(alpha(c, a), circle(x, y, q, 56), circle(x, y, q - 36, 56))
            }
            "stars" -> {
                repeat(190) {
                    val x = rnd(w)
                    val y = rnd(h)
                    val q = 8 + rnd(18)
                    add(alpha(0xFFFFFF, 60 + rnd(160)), circle(x, y, q, 10))
                }
                repeat(14) {
                    val x = rnd(w)
                    val y = rnd(h * 2 / 3)
                    val q = 60 + rnd(70)
                    val t = q / 7
                    add(if (rnd(2) == 0) alpha(accent, 0xCC) else 0xCCFFFFFF.toInt(),
                        intArrayOf(x, y - q, x + t, y - t, x + q, y, x + t, y + t, x, y + q, x - t, y + t, x - q, y, x - t, y - t))
                }
            }
            "geo" -> {
                val nx = 9
                val ny = 6
                val gx = IntArray((nx + 1) * (ny + 1))
                val gy = IntArray((nx + 1) * (ny + 1))
                for (j in 0..ny) for (i in 0..nx) {
                    val k = j * (nx + 1) + i
                    val dx = rnd(1100) - 550
                    val dy = rnd(1000) - 500
                    gx[k] = i * w / nx + (if (i == 0 || i == nx) 0 else dx)
                    gy[k] = j * h / ny + (if (j == 0 || j == ny) 0 else dy)
                }
                for (j in 0 until ny) for (i in 0 until nx) {
                    val k = j * (nx + 1) + i
                    val v = intArrayOf(k, k + 1, k + nx + 1, k + nx + 2)
                    val cut = if (rnd(2) == 0) intArrayOf(0, 1, 2, 1, 3, 2) else intArrayOf(0, 1, 3, 0, 3, 2)
                    for (t in 0..1) {
                        val q = rnd(40)
                        val c = if (q < 14) alpha(0, 8 + q * 3) else if (q < 34) alpha(0xFFFFFF, q - 10) else alpha(accent, q)
                        add(c, IntArray(6) { val n = v[cut[t * 3 + it / 2]]; if (it % 2 == 0) gx[n] else gy[n] })
                    }
                }
            }
            "blossom" -> repeat(46) {
                // hoa mai / hoa đào năm cánh, dồn về hai góc cho chỗ giữa thoáng
                val left = rnd(2) == 0
                val u = rnd(1000) * rnd(1000) / 1000
                val v = rnd(1000) * rnd(1000) / 1000
                val x = if (left) u * 11 else w - u * 11
                val y = if (left) v * 9 else h - v * 9
                val q = 130 + rnd(300)
                val a = 40 + rnd(70)
                val turn = rnd(43200)
                for (i in 0..4) {
                    val t = 2 * PI * (turn + i * 8640) / 43200
                    add(alpha(accent, a), circle(r(x + q * sin(t)), r(y - q * cos(t)), q * 5 / 8, 20))
                }
                add(alpha(0xFFFFFF, a), circle(x, y, q / 3, 16))
            }
        }
        return Drawing(w, h, o)
    }

    /** Thu khối [w] × [h] vừa bề rộng cho phép, giữ tỉ lệ; [height] là chiều cao mong muốn. */
    fun fit(d: Drawing, height: Int, maxW: Int): Pair<Int, Int> {
        val k = min(height.toDouble() / d.h, maxW.toDouble() / d.w)
        return r(d.w * k) to r(d.h * k)
    }
}
