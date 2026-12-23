package net.tinsoftware.tdeskit

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Widget của màn hình tTVKit – tính ra danh sách nét vẽ theo khung 1920 × 1080, không đụng tới Android.
 * tDesKit trên PC có bản Pascal y hệt (`tdk_tvwidget.pas`) để xem trước; tệp `test/resources/tv-widgets.txt` là kết quả mẫu chung –
 * **đổi một bên thì đổi cả hai** rồi chép tệp mẫu sang `tests/` của tDesKit.
 */
class Op(
    /** r = ô bo góc, t = chữ, i = biểu tượng, q = mã QR */
    val kind: Char, val x: Int, val y: Int, val w: Int, val h: Int,
    /** cỡ chữ, hoặc bán kính góc */
    val size: Int,
    /** h = phông đầu đề, b = đậm, r = thường */
    val font: Char,
    /** 0 trái, 1 giữa, 2 phải */
    val align: Int, val lines: Int, val color: Int, val text: String,
) {
    override fun toString() = "$kind $x $y $w $h $size $font $align $lines ${String.format("%08X", color)} $text"
}

object Widgets {
    class Wx(val temp: String, val sky: String, val icon: String)
    data class Date(val y: Int, val m: Int, val d: Int) {
        val jd get() = Lunar.jd(d, m, y)
        /** 0 = Thứ Hai … 6 = Chủ nhật */
        val dow get() = jd % 7
    }
    class Now(val date: Date, val minute: Int, /** phút lệch so với UTC */ val offset: Int)
    class Result(val ops: List<Op>, val dropped: List<String>)
    private class Special(val name: String, val off: Boolean)

    val ALL = listOf("welcome", "month", "week", "almanac", "countdown", "upcoming", "quote", "world", "wifi")
    const val COL = 560
    private const val GAP = 24
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val SOFT = 0xFFE2E8F0.toInt()
    private const val DIM = 0xFF94A3B8.toInt()
    private const val RED = 0xFFFCA5A5.toInt()
    private const val CARD = 0x8C0B1220.toInt()

    private val DOW_VI = arrayOf("Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy", "Chủ nhật")
    private val DOW_EN = arrayOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
    private val SHORT_VI = arrayOf("T2", "T3", "T4", "T5", "T6", "T7", "CN")
    private val SHORT_EN = arrayOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    private val MON_EN = arrayOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
    /** giờ hoàng đạo theo chi của ngày (6 nhóm), từ giờ Tý */
    private val GOOD = arrayOf("110100101100", "001101001011", "110011010010", "101100110100", "001011001101", "010010110011")
    private val TERMS = arrayOf("Xuân phân", "Thanh minh", "Cốc vũ", "Lập hạ", "Tiểu mãn", "Mang chủng", "Hạ chí", "Tiểu thử", "Đại thử",
        "Lập thu", "Xử thử", "Bạch lộ", "Thu phân", "Hàn lộ", "Sương giáng", "Lập đông", "Tiểu tuyết", "Đại tuyết", "Đông chí", "Tiểu hàn",
        "Đại hàn", "Lập xuân", "Vũ thủy", "Kinh trập")

    /** ngày/tháng, có phải ngày nghỉ, tên Việt, tên Anh */
    private class Fest(val d: Int, val m: Int, val off: Boolean, val vi: String, val en: String)
    private val SOLAR = listOf(
        Fest(1, 1, true, "Tết Dương lịch", "New Year's Day"), Fest(8, 3, false, "Quốc tế Phụ nữ", "Women's Day"),
        Fest(30, 4, true, "Ngày Thống nhất", "Reunification Day"), Fest(1, 5, true, "Quốc tế Lao động", "Labour Day"),
        Fest(1, 6, false, "Quốc tế Thiếu nhi", "Children's Day"), Fest(2, 9, true, "Quốc khánh", "National Day"),
        Fest(13, 10, false, "Doanh nhân Việt Nam", "Vietnamese Entrepreneurs' Day"), Fest(20, 10, false, "Phụ nữ Việt Nam", "Vietnamese Women's Day"),
        Fest(20, 11, false, "Nhà giáo Việt Nam", "Vietnamese Teachers' Day"), Fest(25, 12, false, "Giáng sinh", "Christmas"),
    )
    private val LUNAR = listOf(
        Fest(1, 1, true, "Tết Nguyên đán", "Lunar New Year"), Fest(2, 1, true, "Mùng 2 Tết", "Lunar New Year, day 2"),
        Fest(3, 1, true, "Mùng 3 Tết", "Lunar New Year, day 3"), Fest(15, 1, false, "Rằm tháng Giêng", "First Full Moon"),
        Fest(10, 3, true, "Giỗ Tổ Hùng Vương", "Hung Kings' Day"), Fest(15, 4, false, "Phật đản", "Buddha's Birthday"),
        Fest(5, 5, false, "Tết Đoan Ngọ", "Doan Ngo Festival"), Fest(15, 7, false, "Vu Lan", "Vu Lan Festival"),
        Fest(15, 8, false, "Tết Trung thu", "Mid-Autumn Festival"), Fest(23, 12, false, "Ông Công Ông Táo", "Kitchen Gods' Day"),
    )

    /** mã, tên, phút lệch UTC, kiểu giờ mùa hè (E châu Âu, U Mỹ, A Úc) */
    class City(val id: String, val vi: String, val en: String, val off: Int, val dst: Char)
    val CITIES = listOf(
        City("hanoi", "Hà Nội", "Hanoi", 420, '-'), City("tokyo", "Tokyo", "Tokyo", 540, '-'), City("seoul", "Seoul", "Seoul", 540, '-'),
        City("beijing", "Bắc Kinh", "Beijing", 480, '-'), City("singapore", "Singapore", "Singapore", 480, '-'),
        City("bangkok", "Bangkok", "Bangkok", 420, '-'), City("delhi", "New Delhi", "New Delhi", 330, '-'), City("dubai", "Dubai", "Dubai", 240, '-'),
        City("berlin", "Berlin", "Berlin", 60, 'E'), City("paris", "Paris", "Paris", 60, 'E'), City("london", "London", "London", 0, 'E'),
        City("newyork", "New York", "New York", -300, 'U'), City("losangeles", "Los Angeles", "Los Angeles", -480, 'U'),
        City("sydney", "Sydney", "Sydney", 600, 'A'),
    )

    fun fromJd(j: Int): Date {
        val a = j + 32044
        val b = (4 * a + 3) / 146097
        val c = a - 146097 * b / 4
        val d = (4 * c + 3) / 1461
        val e = c - 1461 * d / 4
        val m = (5 * e + 2) / 153
        return Date(100 * b + d - 4800 + m / 10, m + 3 - 12 * (m / 10), e - (153 * m + 2) / 5 + 1)
    }

    /** Chủ nhật thứ [n] của tháng; n = 0: Chủ nhật cuối tháng. */
    private fun sunday(y: Int, m: Int, n: Int): Int {
        if (n == 0) {
            val last = Date(y, m, 31).jd   // chỉ dùng cho tháng 3 và 10, đều có 31 ngày
            return last - (last + 1) % 7
        }
        val first = Date(y, m, 1).jd
        return first + (6 - first % 7) + 7 * (n - 1)
    }

    /** Phút tính từ JD 0 theo UTC → phút lệch của thành phố lúc đó. */
    fun cityOffset(c: City, utc: Long): Int {
        val y = fromJd(((utc + c.off) / 1440).toInt()).y
        fun at(jd: Int, minute: Int) = jd * 1440L + minute
        val summer = when (c.dst) {
            'E' -> utc >= at(sunday(y, 3, 0), 60) && utc < at(sunday(y, 10, 0), 60)
            'U' -> utc >= at(sunday(y, 3, 2), 120 - c.off) && utc < at(sunday(y, 11, 1), 60 - c.off)
            'A' -> !(utc >= at(sunday(y, 4, 1), 180 - c.off - 60) && utc < at(sunday(y, 10, 1), 120 - c.off))
            else -> false
        }
        return if (summer) c.off + 60 else c.off
    }

    /** Một dòng ngày riêng: "24/12/2026 Khai trương", "15/8 âm Giỗ ông", "20/11 Họp lớp". */
    data class Own(val d: Int, val m: Int, val y: Int, val lunar: Boolean, val name: String)
    private val LINE = Regex("^(\\d{1,2})/(\\d{1,2})(?:/(\\d{4}))?\\s+(.+)$")

    fun parseDates(s: String): List<Own> = s.split('\n').mapNotNull { l ->
        val g = LINE.find(l.trim())?.groupValues ?: return@mapNotNull null
        var name = g[4].trim()
        var lunar = false
        for (p in arrayOf("âm ", "âl ", "ÂL ", "Âm ")) if (name.startsWith(p)) { lunar = true; name = name.substring(p.length).trim(); break }
        val d = g[1].toInt()
        val m = g[2].toInt()
        if (d !in 1..31 || m !in 1..12 || name.isEmpty()) null else Own(d, m, if (g[3].isEmpty()) 0 else g[3].toInt(), lunar, name)
    }

    private fun lunarOf(t: Date) = Lunar.of(t.d, t.m, t.y)

    private fun ownOn(own: List<Own>, t: Date, l: Lunar.Day) = own.filter {
        if (it.lunar) it.d == l.day && it.m == l.month && !l.leap && (it.y == 0 || it.y == l.year)
        else it.d == t.d && it.m == t.m && (it.y == 0 || it.y == t.y)
    }

    private fun special(own: List<Own>, t: Date, l: Lunar.Day, en: Boolean): List<Special> {
        val r = ArrayList<Special>()
        ownOn(own, t, l).forEach { r += Special(it.name, false) }
        SOLAR.forEach { if (it.d == t.d && it.m == t.m) r += Special(if (en) it.en else it.vi, it.off) }
        if (!l.leap) LUNAR.forEach { if (it.d == l.day && it.m == l.month) r += Special(if (en) it.en else it.vi, it.off) }
        return r
    }

    /** Chữ trên nền màu nhấn: nền sáng thì chữ tối. */
    private fun inkOn(c: Int) = if ((c shr 16 and 255) * 299 + (c shr 8 and 255) * 587 + (c and 255) * 114 > 150000) 0xFF0F172A.toInt() else WHITE

    private fun two(n: Int) = String.format(Locale.US, "%02d", n)

    private fun left(n: Int, en: Boolean) = when {
        n == 0 -> if (en) "today" else "hôm nay"
        n == 1 -> if (en) "tomorrow" else "ngày mai"
        else -> if (en) "in $n days" else "còn $n ngày"
    }

    /** Bố cục này có chỗ cho widget không và đang bật widget nào không. */
    fun active(c: Config) = c.layout == "board" || (c.layout != "float" && c.layout != "video" && c.widgets.isNotEmpty())

    fun build(c: Config, now: Now, wx: Wx): Result {
        val out = ArrayList<Op>()
        val dropped = ArrayList<String>()
        if (!active(c)) return Result(out, dropped)
        val board = c.layout == "board"
        // ba cột thì chừa thanh thông báo ở đáy; một cột thì thanh đó nằm bên trái
        val bottom = if (board && c.notices.any { it.text.isNotEmpty() }) 890 else 1020
        val top = if (board) 250 else 64
        val xs = if (board) intArrayOf(96, 96 + COL + GAP, 96 + 2 * (COL + GAP)) else intArrayOf(1920 - 96 - COL)
        val ys = IntArray(xs.size) { top }
        for (id in (if (c.weather) listOf("weather") else emptyList()) + c.widgets) {
            val card = Card()
            if (!card.fill(id, c, now, wx)) continue
            val i = ys.indices.firstOrNull { ys[it] + card.h <= bottom }
            if (i == null) { dropped += id; continue }
            out += Op('r', xs[i], ys[i], COL, card.h, 18, 'r', 0, 0, CARD, "")
            card.ops.forEach { out += Op(it.kind, it.x + xs[i], it.y + ys[i], it.w, it.h, it.size, it.font, it.align, it.lines, it.color, it.text) }
            ys[i] += card.h + GAP
        }
        // bố cục giữa: cột widget cũng nằm giữa theo chiều cao
        val dy = if (c.layout == "center" && ys[0] > top) (bottom - ys[0] + GAP) / 2 else 0
        return Result(if (dy == 0) out else out.map { Op(it.kind, it.x, it.y + dy, it.w, it.h, it.size, it.font, it.align, it.lines, it.color, it.text) }, dropped)
    }

    private class Card {
        val ops = ArrayList<Op>()
        var h = 0

        fun t(x: Int, y: Int, w: Int, h: Int, size: Int, font: Char, align: Int, color: Int, text: String, lines: Int = 1) {
            ops += Op('t', x, y, w, h, size, font, align, lines, color, text)
        }

        fun head(text: String) = t(28, 20, 504, 44, 30, 'b', 0, WHITE, text)

        fun fill(id: String, c: Config, now: Now, wx: Wx): Boolean {
            val en = c.lang == "en"
            val acc = (0xFF000000L or c.accent.substring(1).toLong(16)).toInt()
            val ink = inkOn(acc)
            val today = now.date
            val lun = lunarOf(today)
            when (id) {
                "weather" -> {
                    ops += Op('i', 28, 20, 84, 84, 0, 'r', 0, 0, WHITE, wx.icon)
                    t(136, 14, 150, 96, 60, 'h', 0, WHITE, wx.temp)
                    t(290, 14, 242, 96, 28, 'r', 0, SOFT, wx.sky, 2)
                    h = 124
                }
                "welcome" -> {
                    if (c.welcome.isEmpty()) return false
                    t(28, 24, 504, 36, 26, 'b', 0, acc, if (en) "WELCOME" else "CHÀO MỪNG")
                    t(28, 66, 504, 112, 44, 'h', 0, WHITE, c.welcome, 2)
                    h = 200
                }
                "month" -> month(c, today, acc, ink, en)
                "week" -> {
                    val own = parseDates(c.dates)
                    val mon = today.jd - today.dow
                    for (i in 0..6) {
                        val d = fromJd(mon + i)
                        val l = lunarOf(d)
                        val x = 28 + i * 72
                        val on = d == today
                        if (on) ops += Op('r', x + 2, 16, 68, 128, 14, 'r', 0, 0, acc, "")
                        val col = if (on) ink else if (i == 6 || special(own, d, l, en).any { it.off }) RED else SOFT
                        t(x, 22, 72, 32, 22, 'b', 1, col, if (en) SHORT_EN[i] else SHORT_VI[i])
                        t(x, 56, 72, 46, 36, 'h', 1, col, d.d.toString())
                        if (c.lunar) t(x, 104, 72, 30, 20, 'r', 1, if (on) ink else DIM, lunarShort(l))
                    }
                    h = 160
                }
                "almanac" -> {
                    val j = today.jd
                    t(28, 18, 504, 40, 30, 'b', 1, if (today.dow == 6) RED else WHITE, if (en) DOW_EN[today.dow] else DOW_VI[today.dow])
                    t(28, 56, 252, 118, 104, 'h', 1, WHITE, today.d.toString())
                    t(280, 56, 252, 118, 104, 'h', 1, acc, lun.day.toString())
                    t(28, 176, 252, 34, 24, 'r', 1, SOFT, if (en) "${MON_EN[today.m - 1]} ${today.y}" else "Tháng ${today.m} năm ${today.y}")
                    t(280, 176, 252, 34, 24, 'r', 1, SOFT, (if (en) "Lunar month ${lun.month}" else "Âm lịch tháng ${lun.month}") + if (lun.leap) (if (en) " (leap)" else " nhuận") else "")
                    t(28, 222, 504, 32, 20, 'b', 1, WHITE, (if (en) "Day %s · Month %s · Year %s" else "Ngày %s · Tháng %s · Năm %s")
                        .format(Lunar.canChiDay(j), Lunar.canChiMonth(lun), lun.yearName))
                    t(28, 256, 504, 32, 22, 'r', 1, SOFT, (if (en) "Solar term: " else "Tiết ") + "${TERMS[Lunar.term(j)]}")
                    val g = GOOD[(j + 1) % 12 % 6]
                    t(28, 290, 504, 32, 22, 'r', 1, SOFT, (if (en) "Good hours: " else "Giờ tốt: ") + g.indices.filter { g[it] == '1' }.joinToString(", ") { Lunar.CHI[it] })
                    h = 340
                }
                "countdown" -> {
                    val own = parseDates(c.dates)
                    if (own.isEmpty()) return false
                    // sự kiện có năm được ưu tiên; không có thì lấy ngày riêng gần nhất
                    val dated = own.filter { it.y != 0 }
                    val hit = next(dated, today) ?: next(own, today) ?: return false
                    t(28, 22, 504, 76, 30, 'b', 0, WHITE, hit.second, 2)
                    if (hit.first == 0) t(28, 100, 504, 84, 60, 'h', 0, acc, if (en) "Today" else "Hôm nay")
                    else {
                        t(28, 100, 200, 84, 80, 'h', 0, acc, hit.first.toString())
                        val d = fromJd(today.jd + hit.first)
                        t(232, 104, 300, 40, 28, 'b', 0, WHITE, if (en) (if (hit.first == 1) "day to go" else "days to go") else "ngày nữa")
                        t(232, 144, 300, 36, 24, 'r', 0, SOFT, "${two(d.d)}/${two(d.m)}/${d.y}")
                    }
                    h = 206
                }
                "upcoming" -> {
                    val own = parseDates(c.dates)
                    head(if (en) "Coming up" else "Sắp tới")
                    var n = 0
                    for (i in 0..370) {
                        if (n >= 4) break
                        val d = fromJd(today.jd + i)
                        for (s in special(own, d, lunarOf(d), en)) {
                            if (n >= 4) break
                            val y = 72 + n * 50
                            t(28, y, 88, 44, 28, 'h', 0, acc, "${two(d.d)}/${two(d.m)}")
                            t(120, y, 262, 44, 25, 'b', 0, WHITE, s.name)
                            t(386, y, 146, 44, 21, 'r', 2, SOFT, left(i, en))
                            n++
                        }
                    }
                    h = 72 + n * 50 + 18
                }
                "quote" -> {
                    val q = c.quotes.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
                    if (q.isEmpty()) return false
                    // mỗi giờ một câu, mọi TV hiện cùng một câu
                    val one = q[(today.jd * 24 + now.minute / 60) % q.size]
                    val cut = one.lastIndexOf(" — ").let { if (it < 0) one.lastIndexOf(" - ") else it }
                    val by = if (cut > 0) one.substring(cut + 3).trim() else ""
                    ops += Op('r', 28, 28, 6, 150, 3, 'r', 0, 0, acc, "")
                    t(56, 24, 476, if (by.isEmpty()) 158 else 118, 29, 'r', 0, WHITE, if (cut > 0) one.substring(0, cut).trim() else one, if (by.isEmpty()) 4 else 3)
                    if (by.isNotEmpty()) t(56, 146, 476, 34, 24, 'b', 0, SOFT, by)
                    h = 206
                }
                "world" -> {
                    val l = listOf(c.world1, c.world2, c.world3, c.world4).mapNotNull { id2 -> CITIES.firstOrNull { it.id == id2 } }
                    if (l.isEmpty()) return false
                    val utc = today.jd * 1440L + now.minute - now.offset
                    l.forEachIndexed { i, city ->
                        val at = utc + cityOffset(city, utc)
                        val m = (at % 1440).toInt()
                        val diff = (at / 1440).toInt() - today.jd
                        val y = 18 + i * 54
                        t(28, y, 260, 50, 28, 'b', 0, WHITE, if (en) city.en else city.vi)
                        t(290, y, 86, 50, 21, 'r', 2, DIM, if (diff == 0) "" else if (en) (if (diff > 0) "+1 day" else "-1 day") else if (diff > 0) "+1 ngày" else "-1 ngày")
                        t(380, y, 152, 50, 34, 'h', 2, WHITE, Dates.clock(m / 60, m % 60, c.clock24))
                    }
                    h = 18 + l.size * 54 + 14
                }
                "wifi" -> {
                    val code = c.wifiContent() ?: return false
                    ops += Op('r', 28, 24, 162, 162, 14, 'r', 0, 0, WHITE, "")
                    ops += Op('q', 40, 36, 138, 138, 0, 'r', 0, 0, 0xFF000000.toInt(), code)
                    t(214, 24, 318, 34, 24, 'b', 0, acc, if (en) "GUEST WI-FI" else "WI-FI CHO KHÁCH")
                    t(214, 60, 318, 50, 36, 'h', 0, WHITE, c.ssid)
                    t(214, 112, 318, 36, 25, 'b', 0, WHITE, if (c.wifiPass.isEmpty()) (if (en) "No password" else "Không cần mật khẩu") else (if (en) "Password: " else "Mật khẩu: ") + c.wifiPass)
                    t(214, 150, 318, 34, 22, 'r', 0, SOFT, if (en) "Scan the code to connect" else "Quét mã để kết nối")
                    h = 210
                }
                else -> return false
            }
            return true
        }

        private fun lunarShort(l: Lunar.Day) = if (l.day == 1) "1/${l.month}" else l.day.toString()

        private fun next(own: List<Own>, today: Date): Pair<Int, String>? {
            if (own.isEmpty()) return null
            for (i in 0..400) {
                val d = fromJd(today.jd + i)
                ownOn(own, d, lunarOf(d)).firstOrNull()?.let { return i to it.name }
            }
            // sự kiện có năm còn xa hơn 400 ngày
            return own.filter { !it.lunar && it.y != 0 && Date(it.y, it.m, it.d).jd > today.jd }
                .minByOrNull { Date(it.y, it.m, it.d).jd }?.let { Date(it.y, it.m, it.d).jd - today.jd to it.name }
        }

        private fun month(c: Config, today: Date, acc: Int, ink: Int, en: Boolean) {
            val own = parseDates(c.dates)
            head(if (en) "${MON_EN[today.m - 1]} ${today.y}" else "Tháng ${today.m} · ${today.y}")
            for (i in 0..6) t(28 + i * 72, 70, 72, 34, 21, 'b', 1, if (i == 6) RED else DIM, if (en) SHORT_EN[i] else SHORT_VI[i])
            val first = Date(today.y, today.m, 1)
            val count = (if (today.m == 12) Date(today.y + 1, 1, 1) else Date(today.y, today.m + 1, 1)).jd - first.jd
            var row = 0
            for (n in 0 until count) {
                val d = fromJd(first.jd + n)
                val l = lunarOf(d)
                val col = d.dow
                if (n > 0 && col == 0) row++
                val x = 28 + col * 72
                val y = 108 + row * 60
                val on = d == today
                if (on) ops += Op('r', x + 4, y, 64, 58, 12, 'r', 0, 0, acc, "")
                val sp = special(own, d, l, en)
                val fg = if (on) ink else if (col == 6 || sp.any { it.off }) RED else WHITE
                t(x, y + 3, 72, if (c.lunar) 34 else 54, 28, 'b', 1, fg, d.d.toString())
                if (c.lunar) t(x, y + 36, 72, 22, 17, 'r', 1, if (on) ink else DIM, lunarShort(l))
                if (sp.isNotEmpty()) ops += Op('r', x + 56, y + 6, 8, 8, 4, 'r', 0, 0, if (on) ink else acc, "")
            }
            h = 108 + (row + 1) * 60 + 14
        }
    }
}

/** Bố cục mẫu: chỉ đổi cách bày và widget; nội dung, logo, màu, ảnh giữ nguyên. */
class Preset(
    val id: String, val vi: String, val en: String, private val layout: String, private val widgets: List<String>,
    private val clock: Boolean, private val date: Boolean, private val lunar: Boolean, private val ticker: Boolean,
) {
    fun apply(c: Config) = c.copy(layout = layout, widgets = widgets, clock = clock, date = date, lunar = lunar, ticker = ticker)
    fun toJson(): JSONObject = JSONObject().put("layout", layout).put("widgets", JSONArray(widgets))
        .put("clock", clock).put("date", date).put("lunar", lunar).put("ticker", ticker)
    fun matches(c: Config) = apply(c) == c

    companion object {
        private const val OWN = "own"

        fun own(c: Config) = Preset(OWN, "Bản của bạn", "Your layout", c.layout, c.widgets, c.clock, c.date, c.lunar, c.ticker)

        /**
         * Bấm trái / phải trên remote: đi vòng qua các bố cục mẫu và bản người dùng tự chỉnh. [own] là bản tự chỉnh đã nhớ.
         * Trả về (bố cục kế tiếp, bản tự chỉnh cần nhớ).
         */
        fun step(c: Config, own: Preset?, right: Boolean): Pair<Preset, Preset?> {
            val keep = if (ALL.none { it.matches(c) }) own(c) else own
            val ring = listOfNotNull(keep) + ALL
            val i = ring.indexOfFirst { it.matches(c) }
            return ring[(i + (if (right) 1 else ring.size - 1)) % ring.size] to keep
        }

        val ALL = listOf(
            Preset("simple", "Tối giản", "Minimal", "corner", emptyList(), true, true, false, false),
            Preset("reception", "Lễ tân", "Reception", "center", listOf("welcome", "week", "wifi"), true, true, true, false),
            Preset("meeting", "Phòng họp", "Meeting room", "corner", listOf("welcome", "week", "countdown", "wifi"), true, true, false, false),
            Preset("office", "Văn phòng", "Office", "board", listOf("month", "almanac", "countdown", "upcoming", "welcome"), true, true, true, false),
            Preset("shop", "Cửa hàng", "Shop", "center", listOf("welcome", "countdown", "wifi"), true, true, false, true),
            Preset("family", "Gia đình", "Family", "corner", listOf("month", "upcoming", "quote"), true, true, true, false),
            Preset("hotel", "Khách sạn", "Hotel", "corner", listOf("welcome", "world", "wifi"), true, true, false, false),
            Preset("cafe", "Quán cà phê", "Café", "center", listOf("quote", "wifi"), true, true, false, true),
            Preset("class", "Lớp học", "Classroom", "board", listOf("week", "countdown", "upcoming", "quote"), true, true, false, false),
            Preset("world", "Giờ thế giới", "World clock", "board", listOf("world", "month", "week", "quote"), true, true, false, false),
            Preset("almanac", "Lịch vạn niên", "Lunar almanac", "corner", listOf("almanac", "month"), true, true, true, false),
            Preset("oled", "Di chuyển (TV OLED)", "Moving (OLED TVs)", "float", emptyList(), true, true, true, false),
        )
    }
}
