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
    /** Thứ đổi liên tục, không nằm trong hồ sơ: tỷ giá, tỉ số, đếm giờ, số đang gọi, địa chỉ trang cho khách. */
    class Extra(
        val fx: Map<String, Double> = emptyMap(), val fxDate: String = "",
        /** giây còn lại, âm = quá giờ; null = chưa đếm */
        val timer: Int? = null, val timerName: String = "",
        val score: IntArray? = null, val teamA: String = "", val teamB: String = "",
        val guest: String = "", val queue: String = "", val counter: String = "",
        /** tăng dần mỗi 15 giây, để lật trang thực đơn dài */
        val tick: Int = 0,
        /** bấm giờ đếm lên, không có lúc hết giờ */
        val timerUp: Boolean = false,
    )
    class Now(val date: Date, val minute: Int, /** phút lệch so với UTC */ val offset: Int)
    class Result(val ops: List<Op>, val dropped: List<String>)
    private class Special(val name: String, val off: Boolean)

    val ALL = listOf("welcome", "month", "week", "almanac", "countdown", "upcoming", "quote", "world", "wifi",
        "birthday", "rooms", "bank", "rates", "timer", "score", "guest", "queue", "video")
    const val COL = 560
    private const val GAP = 24
    private const val MIN_PCT = 75
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val SOFT = 0xFFE2E8F0.toInt()
    private const val DIM = 0xFF94A3B8.toInt()
    private const val RED = 0xFFFCA5A5.toInt()
    private const val CARD = 0x8C0B1220.toInt()
    private const val AMBER = 0xFFFBBF24.toInt()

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
    fun active(c: Config) = c.layout == "board" || c.layout == "menu" || (c.layout != "float" && c.layout != "video" && c.widgets.isNotEmpty())

    fun build(c: Config, now: Now, wx: Wx, x: Extra = Extra()): Result {
        val out = ArrayList<Op>()
        val free = ArrayList<Op>()   // widget tự đặt chỗ: không theo cột, vẽ sau cùng
        val dropped = ArrayList<String>()
        if (!active(c)) return Result(out, dropped)
        if (c.layout == "menu") return Result(menu(c, x), dropped)
        val board = c.layout == "board"
        // ba cột thì chừa thanh thông báo ở đáy; một cột thì thanh đó nằm bên trái
        val bottom = if (board && c.notices.any { it.text.isNotEmpty() }) 890 else 1020
        val top = if (board) 250 else 64
        val xs = if (board) intArrayOf(96, 96 + COL + GAP, 96 + 2 * (COL + GAP)) else intArrayOf(if (c.layout == "right") 96 else 1920 - 96 - COL)
        val ys = IntArray(xs.size) { top }
        // một cột: hơi thiếu chỗ thì thu nhỏ cả cột, tới [MIN_PCT] mới bỏ bớt widget
        val limit = if (board) bottom else top + (bottom - top) * 100 / MIN_PCT
        for (id in (if (c.weather) listOf("weather") else emptyList()) + c.widgets) {
            val card = Card()
            if (!card.fill(id, c, now, wx, x)) continue
            val box = c.boxes.find { it.id == id }
            if (box != null) {
                val x0 = minOf(box.x, 1920 - COL * box.s / 100).coerceAtLeast(0)
                val y0 = minOf(box.y, 1080 - card.h * box.s / 100).coerceAtLeast(0)
                free += Op('r', x0, y0, COL * box.s / 100, card.h * box.s / 100, 18 * box.s / 100, 'r', 0, 0, CARD, id)
                card.ops.forEach { free += Op(it.kind, x0 + it.x * box.s / 100, y0 + it.y * box.s / 100, it.w * box.s / 100, it.h * box.s / 100, it.size * box.s / 100, it.font, it.align, it.lines, it.color, it.text) }
                continue
            }
            val i = ys.indices.firstOrNull { ys[it] + card.h <= limit }
            if (i == null) { dropped += id; continue }
            out += Op('r', xs[i], ys[i], COL, card.h, 18, 'r', 0, 0, CARD, id)
            card.ops.forEach { out += Op(it.kind, it.x + xs[i], it.y + ys[i], it.w, it.h, it.size, it.font, it.align, it.lines, it.color, it.text) }
            ys[i] += card.h + GAP
        }
        val used = ys[0] - GAP - top
        if (!board && used > bottom - top) {
            val p = (bottom - top) * 100 / used
            // giữ mép sát lề màn hình
            val edge = if (c.layout == "right") xs[0] else xs[0] + COL
            return Result(out.map { Op(it.kind, edge - (edge - it.x) * p / 100, top + (it.y - top) * p / 100, it.w * p / 100, it.h * p / 100, it.size * p / 100, it.font, it.align, it.lines, it.color, it.text) } + free, dropped)
        }
        // bố cục giữa: cột widget cũng nằm giữa theo chiều cao
        val dy = if ((c.layout == "center" || c.layout == "clock") && ys[0] > top) (bottom - ys[0] + GAP) / 2 else 0
        return Result((if (dy == 0) out else out.map { Op(it.kind, it.x, it.y + dy, it.w, it.h, it.size, it.font, it.align, it.lines, it.color, it.text) }) + free, dropped)
    }

    private fun group(digits: String, en: Boolean): String {
        val sb = StringBuilder()
        for ((i, ch) in digits.withIndex()) {
            if (i > 0 && (digits.length - i) % 3 == 0) sb.append(if (en) ',' else '.')
            sb.append(ch)
        }
        return sb.toString()
    }

    /** Tiền đồng: từ triệu trở lên làm tròn nghìn, dưới một nghìn lấy một số lẻ. */
    fun money(v: Double, en: Boolean): String {
        if (v < 1000) return Math.floor(v * 10 + .5).toLong().let { group((it / 10).toString(), en) + (if (en) "." else ",") + it % 10 }
        val n = if (v >= 1e6) Math.floor(v / 1000 + .5).toLong() * 1000 else Math.floor(v + .5).toLong()
        return group(n.toString(), en)
    }

    class Person(val d: Int, val m: Int, val name: String)

    /** Danh sách nhân viên chép từ Excel: "Nguyễn Văn An ⇥ 15/08/1990" hoặc "15/8 Nguyễn Văn An". */
    fun parseStaff(s: String): List<Person> = s.split('\n').mapNotNull { l ->
        val a = l.trim()
        val i = a.indexOfFirst { it in SEP }
        val j = a.indexOfLast { it in SEP }
        if (i < 0) return@mapNotNull null
        val head = birth(a.substring(0, i))
        val day = head ?: birth(a.substring(j + 1)) ?: return@mapNotNull null
        val name = (if (head != null) a.substring(i) else a.substring(0, j)).trim { it in SEP }
        if (name.isEmpty()) null else Person(day.first, day.second, name)
    }

    private const val SEP = " \t,;|"

    private fun birth(s: String): Pair<Int, Int>? {
        val p = s.split('/', '-')
        if (p.size !in 2..3 || p.any { x -> x.isEmpty() || x.length > 4 || x.any { it !in '0'..'9' } }) return null
        val d = p[0].toInt()
        val m = p[1].toInt()
        return if (d in 1..31 && m in 1..12) d to m else null
    }

    /** Sinh 29/2 thì năm thường mừng ngày 28/2. */
    private fun bornOn(p: Person, t: Date) = p.d == t.d && p.m == t.m ||
        p.d == 29 && p.m == 2 && t.d == 28 && t.m == 2 && fromJd(t.jd + 1).m == 3

    class Booking(val from: Int, val to: Int, val room: String, val topic: String)

    /** "[T2 | 24/12 | 24/12/2026] 09:00-10:30 Phòng A | Họp giao ban". Không ghi ngày = ngày nào cũng có. */
    fun parseRooms(s: String, today: Date): List<Booking> = s.split('\n').mapNotNull { l ->
        var a = l.trim().replace('–', '-')
        fun word(): String {
            val i = a.indexOfFirst { it == ' ' || it == '\t' }
            val w = if (i < 0) a else a.substring(0, i)
            a = if (i < 0) "" else a.substring(i).trim()
            return w
        }
        var w = word()
        val dow = SHORT_VI.indexOf(w.uppercase()).let { if (it < 0) SHORT_EN.indexOfFirst { e -> e.uppercase() == w.uppercase() } else it }
        if (dow >= 0) {
            if (dow != today.dow) return@mapNotNull null
            w = word()
        } else if ('/' in w) {
            val d = Rule.day(w) ?: return@mapNotNull null
            if (d.d != today.d || d.m != today.m || d.y != 0 && d.y != today.y) return@mapNotNull null
            w = word()
        }
        val f = Notice.parse(w.substringBefore('-')) ?: return@mapNotNull null
        val t = Notice.parse(w.substringAfter('-', "")) ?: return@mapNotNull null
        val cut = a.indexOfFirst { it == '|' || it == '\t' }
        val room = (if (cut < 0) a else a.substring(0, cut)).trim()
        if (t <= f || room.isEmpty()) null else Booking(f, t, room, if (cut < 0) "" else a.substring(cut + 1).trim())
    }

    /** Một dòng thực đơn; tiêu đề nhóm thì [head]. */
    class Dish(val name: String, val price: String, val head: Boolean, val sold: Boolean)

    /** "Cà phê sữa | 25.000"; "Cà phê:" hoặc "# Cà phê" là tiêu đề nhóm; "x " đứng đầu là hết món. */
    fun parseMenu(s: String): List<Dish> = s.split('\n').mapNotNull { l ->
        var a = l.trim()
        if (a.startsWith("#") || a.endsWith(":")) {
            a = a.trimStart('#').trimEnd(':').trim()
            return@mapNotNull if (a.isEmpty()) null else Dish(a, "", true, false)
        }
        val sold = a.startsWith("x ") || a.startsWith("X ")
        if (sold) a = a.substring(2).trim()
        val cut = a.indexOfFirst { it == '|' || it == '\t' }
        val name = (if (cut < 0) a else a.substring(0, cut)).trim()
        if (name.isEmpty()) null else Dish(name, if (cut < 0) "" else a.substring(cut + 1).trim(), false, sold)
    }

    /** Xếp vào các cột, mỗi cột [per] dòng; tiêu đề nhóm không nằm trơ ở cuối cột. Trả về cột của từng dòng. */
    private fun flow(l: List<Dish>, per: Int): IntArray {
        val r = IntArray(l.size)
        var col = 0
        var n = 0
        for (i in l.indices) {
            if (n >= per || n > 0 && l[i].head && n == per - 1) { col++; n = 0 }
            r[i] = col
            n++
        }
        return r
    }

    private const val MENU_W = 1728

    /** Bố cục thực đơn: chữ to nhất mà vẫn đủ chỗ; quá dài thì chia trang, 15 giây lật một trang. */
    private fun menu(c: Config, x: Extra): List<Op> {
        val out = ArrayList<Op>()
        val en = c.lang == "en"
        val acc = (0xFF000000L or c.accent.substring(1).toLong(16)).toInt()
        val bottom = if (c.notices.any { it.text.isNotEmpty() }) 880 else 1010
        var top = 250
        val l = parseMenu(c.menu)
        fun t(px: Int, py: Int, w: Int, h: Int, size: Int, font: Char, align: Int, color: Int, s: String) { out += Op('t', px, py, w, h, size, font, align, 1, color, s) }
        if (c.menuTitle.isNotEmpty()) {
            t(96, top, 1400, 76, 56, 'h', 0, acc, c.menuTitle)
            top += 96
        } else top += 12
        if (l.isEmpty()) return out
        val high = bottom - top
        var size = 32
        var cols = 3
        var at = IntArray(0)
        search@ for (s in intArrayOf(60, 54, 48, 42, 38, 34, 32)) for (k in 1..(if (s >= 48) 2 else 3)) {
            at = flow(l, high / (s * 3 / 2))
            if (at.last() < k) { size = s; cols = at.last() + 1; break@search }
        }
        val pages = at.last() / cols + 1
        val page = x.tick % pages
        if (pages > 1) t(1500, 250, 324, 76, 28, 'r', 2, DIM, "${page + 1}/$pages")
        val rh = size * 3 / 2
        val cw = if (cols == 1) 1200 else (MENU_W - (cols - 1) * 64) / cols
        val x0 = 96 + (MENU_W - cols * cw - (cols - 1) * 64) / 2
        val most = (0..at.last()).maxOf { k -> at.count { it == k } }
        for (k in 0 until cols) if (at.any { it == page * cols + k }) out += Op('r', x0 + k * (cw + 64) - 24, top - 12, cw + 48, most * rh + 24, 18, 'r', 0, 0, CARD, "")
        var n = 0
        for (i in l.indices) {
            n = if (i > 0 && at[i] == at[i - 1]) n + 1 else 0
            val k = at[i] - page * cols
            if (k !in 0 until cols) continue
            val px = x0 + k * (cw + 64)
            val y = top + n * rh
            val d = l[i]
            if (d.head) {
                t(px, y, cw, rh, size, 'h', 0, acc, d.name)
                out += Op('r', px, y + rh - 5, cw, 2, 1, 'r', 0, 0, 0x4DFFFFFF, "")
            } else {
                val tail = if (d.sold) (if (en) "Sold out" else "Hết") else d.price
                val pw = if (tail.isEmpty()) 0 else cw * 2 / 5
                t(px, y, cw - pw, rh, size * 9 / 10, 'b', 0, if (d.sold) DIM else WHITE, d.name)
                if (pw > 0) t(px + cw - pw, y, pw, rh, size * 9 / 10, 'h', 2, if (d.sold) DIM else acc, tail)
            }
        }
        return out
    }

    private class Card {
        val ops = ArrayList<Op>()
        var h = 0

        fun t(x: Int, y: Int, w: Int, h: Int, size: Int, font: Char, align: Int, color: Int, text: String, lines: Int = 1) {
            ops += Op('t', x, y, w, h, size, font, align, lines, color, text)
        }

        fun head(text: String) = t(28, 20, 504, 44, 30, 'b', 0, WHITE, text)

        fun fill(id: String, c: Config, now: Now, wx: Wx, x: Extra): Boolean {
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
                "birthday" -> {
                    val all = parseStaff(c.staff)
                    val hit = all.filter { bornOn(it, today) }
                    if (hit.isNotEmpty()) {
                        t(28, 24, 504, 36, 26, 'b', 0, acc, if (en) "BIRTHDAYS TODAY" else "SINH NHẬT HÔM NAY")
                        val n = minOf(hit.size, 4)
                        for (i in 0 until n) t(28, 64 + i * 52, 504, 50, 36, 'h', 0, WHITE,
                            if (i == 3 && hit.size > 4) (if (en) "and ${hit.size - 3} more" else "và ${hit.size - 3} người nữa") else hit[i].name)
                        h = 64 + n * 52 + 18
                    } else {
                        var n = 0
                        for (i in 1..30) for (p in all) if (n < 4 && bornOn(p, fromJd(today.jd + i))) {
                            val y = 72 + n * 50
                            t(28, y, 88, 44, 28, 'h', 0, acc, "${two(p.d)}/${two(p.m)}")
                            t(120, y, 262, 44, 25, 'b', 0, WHITE, p.name)
                            t(386, y, 146, 44, 21, 'r', 2, SOFT, left(i, en))
                            n++
                        }
                        if (n == 0) return false
                        head(if (en) "Upcoming birthdays" else "Sinh nhật sắp tới")
                        h = 72 + n * 50 + 18
                    }
                }
                "rooms" -> {
                    if (c.rooms.isBlank()) return false
                    head(if (en) "Meeting rooms" else "Lịch phòng họp")
                    val l = parseRooms(c.rooms, today).filter { it.to > now.minute }.sortedBy { it.from }.take(4)
                    if (l.isEmpty()) t(28, 72, 504, 40, 26, 'r', 0, SOFT, if (en) "No more meetings today" else "Hôm nay không còn lịch họp")
                    l.forEachIndexed { i, r ->
                        val y = 74 + i * 66
                        val on = r.from <= now.minute
                        t(28, y, 150, 34, 28, 'h', 0, if (on) acc else WHITE, two(r.from / 60) + ":" + two(r.from % 60))
                        t(28, y + 32, 150, 26, 20, 'r', 0, SOFT, "– " + two(r.to / 60) + ":" + two(r.to % 60))
                        t(136, y, 396, 34, 26, 'b', 0, WHITE, r.topic.ifEmpty { r.room })
                        t(136, y + 32, 396, 26, 20, 'r', 0, if (on) acc else SOFT,
                            listOf(if (r.topic.isEmpty()) "" else r.room, if (on) (if (en) "in progress" else "đang họp") else "").filter { it.isNotEmpty() }.joinToString(" · "))
                    }
                    h = if (l.isEmpty()) 130 else 74 + l.size * 66 + 12
                }
                "bank" -> {
                    val code = Bank.code(c.bank, c.bankAcc, c.bankSum, c.bankNote) ?: return false
                    ops += Op('r', 28, 24, 202, 202, 14, 'r', 0, 0, WHITE, "")
                    ops += Op('q', 40, 36, 178, 178, 0, 'r', 0, 0, 0xFF000000.toInt(), code)
                    t(254, 24, 278, 34, 22, 'b', 0, acc, if (en) "SCAN TO PAY" else "QUÉT ĐỂ CHUYỂN KHOẢN")
                    t(254, 58, 278, 44, 32, 'h', 0, WHITE, Bank.ALL.first { it.first == c.bank }.second)
                    t(254, 102, 278, 38, 27, 'b', 0, WHITE, c.bankAcc)
                    t(254, 140, 278, 54, 21, 'r', 0, SOFT, c.bankName, 2)
                    if (c.bankSum.isNotEmpty()) t(254, 194, 278, 36, 27, 'h', 0, acc, group(c.bankSum, en) + if (en) " VND" else " đ")
                    h = 250
                }
                "rates" -> {
                    val l = c.rates.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.take(6)
                    if (l.isEmpty()) return false
                    head(if (en) "Rates" else "Tỷ giá, giá vàng")
                    var auto = false
                    l.forEachIndexed { i, s ->
                        val cut = s.indexOfFirst { it == '|' || it == '\t' }
                        val y = 72 + i * 50
                        val name: String
                        val v: String
                        if (cut >= 0) { name = s.substring(0, cut).trim(); v = s.substring(cut + 1).split('|', '\t').joinToString(" – ") { it.trim() } }
                        else if (s.length == 3 && s.all { it in 'A'..'Z' }) {
                            auto = true
                            name = if (s == "XAU") (if (en) "World gold / tael" else "Vàng thế giới / lượng") else "1 $s"
                            v = x.fx[s]?.let { money(it, en) } ?: "–"
                        } else { name = s; v = "" }
                        t(28, y, 290, 46, 25, 'b', 0, WHITE, name)
                        t(320, y, 212, 46, 28, 'h', 2, acc, v)
                    }
                    h = 72 + l.size * 50 + 16
                    if (auto) {
                        t(28, h - 8, 504, 30, 19, 'r', 0, DIM, (if (en) "For reference" else "Giá tham khảo") + if (x.fxDate.isEmpty()) "" else " · " + x.fxDate)
                        h += 32
                    }
                }
                "timer" -> {
                    val s = x.timer ?: return false
                    val a = if (s < 0) -s else s
                    t(28, 22, 504, 38, 26, 'b', 0, acc, x.timerName.ifEmpty { if (en) "TIMER" else "ĐẾM GIỜ" })
                    t(28, 60, 504, 112, 96, 'h', 0, if (x.timerUp) WHITE else if (s <= 0) RED else if (s <= 60) AMBER else WHITE,
                        (if (s < 0) "+" else "") + (if (a >= 3600) "${a / 3600}:" else "") + two(a / 60 % 60) + ":" + two(a % 60))
                    h = 188
                    if (s <= 0 && !x.timerUp) { t(28, 168, 504, 34, 24, 'b', 0, RED, if (en) "Time is up" else "Đã hết giờ"); h = 218 }
                }
                "score" -> {
                    val s = x.score ?: return false
                    t(28, 22, 236, 40, 28, 'b', 1, WHITE, x.teamA.ifEmpty { if (en) "Team A" else "Đội A" })
                    t(296, 22, 236, 40, 28, 'b', 1, WHITE, x.teamB.ifEmpty { if (en) "Team B" else "Đội B" })
                    t(28, 64, 220, 120, 104, 'h', 1, acc, s[0].toString())
                    t(248, 64, 64, 120, 60, 'h', 1, DIM, "–")
                    t(312, 64, 220, 120, 104, 'h', 1, acc, s[1].toString())
                    h = 204
                }
                "guest" -> {
                    if (x.guest.isEmpty()) return false
                    ops += Op('r', 28, 24, 162, 162, 14, 'r', 0, 0, WHITE, "")
                    ops += Op('q', 40, 36, 138, 138, 0, 'r', 0, 0, 0xFF000000.toInt(), x.guest)
                    t(214, 24, 318, 34, 24, 'b', 0, acc, if (en) "SEND YOUR WISHES" else "GỬI LỜI CHÚC")
                    t(214, 62, 318, 80, 30, 'h', 0, WHITE, if (en) "Your words and photos on this TV" else "Lời chúc, ảnh của bạn hiện lên TV", 2)
                    t(214, 146, 318, 40, 20, 'r', 0, SOFT, if (en) "Same Wi-Fi, then scan" else "Vào cùng Wi-Fi rồi quét mã")
                    h = 210
                }
                // khung hình thật do SaverView đặt đè lên ô 'v'
                "video" -> {
                    ops += Op('v', 0, 0, COL, 315, 18, 'r', 0, 0, 0xFF000000.toInt(), c.wvSrc)
                    t(28, 130, 504, 56, 32, 'b', 1, DIM, if (c.wvSrc == "youtube") "YouTube" else "Video")
                    h = 315
                }
                "queue" -> {
                    if (x.queue.isEmpty()) return false
                    t(28, 22, 504, 38, 26, 'b', 0, acc, if (en) "NOW SERVING" else "ĐANG MỜI SỐ")
                    t(28, 60, 300, 112, 96, 'h', 0, WHITE, x.queue)
                    if (x.counter.isNotEmpty()) {
                        t(332, 70, 200, 34, 24, 'r', 1, SOFT, if (en) "Counter" else "Quầy")
                        t(332, 104, 200, 64, 54, 'h', 1, acc, x.counter)
                    }
                    h = 188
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
    private val boxes: List<Box> = emptyList(),
) {
    fun apply(c: Config) = c.copy(layout = layout, widgets = widgets, boxes = boxes, clock = clock, date = date, lunar = lunar, ticker = ticker)
    fun toJson(): JSONObject = JSONObject().put("layout", layout).put("widgets", JSONArray(widgets)).put("boxes", Box.json(boxes))
        .put("clock", clock).put("date", date).put("lunar", lunar).put("ticker", ticker)
    fun matches(c: Config) = apply(c) == c

    companion object {
        private const val OWN = "own"

        fun own(c: Config) = Preset(OWN, "Bản của bạn", "Your layout", c.layout, c.widgets, c.clock, c.date, c.lunar, c.ticker, c.boxes)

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
