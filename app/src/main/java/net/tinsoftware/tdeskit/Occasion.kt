package net.tinsoftware.tdeskit

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/** Mẫu dịp lễ (tDesKit có bản Pascal tdk_tvoccasion.pas, so bằng tv-occasion.txt – đổi một bên thì đổi cả hai): đổi cả bố cục, màu, họa tiết, hiệu ứng và lời chúc. Bỏ mẫu thì trả lại đúng những gì mẫu đã đổi ([KEYS]). */
class Occasion(
    val id: String, val vi: String, val en: String, private val theme: String, private val font: String, private val back: String, private val effect: String,
    private val hiVi: String, private val subVi: String, private val hiEn: String, private val subEn: String, private val count: Boolean = false,
) {
    fun apply(c: Config): Config {
        val t = Decor.THEMES.first { it.id == theme }
        val en = c.lang == "en"
        return c.copy(
            occasion = id, layout = "greet", widgets = emptyList(), bgMode = "gradient", bgStyle = back, font = font, effect = effect,
            accent = t.accent, color1 = t.color1, color2 = t.color2, textColor = t.text, clockColor = t.clock,
            greeting = if (en) hiEn else hiVi, greetSub = if (en) subEn else subVi, greetCount = count,
        )
    }

    companion object {
        val EFFECTS = listOf("none", "fireworks", "petals", "balloons", "confetti", "hearts", "snow")
        val KEYS = listOf("occasion", "layout", "widgets", "bgMode", "bgStyle", "font", "effect", "accent", "color1", "color2", "textColor", "clockColor",
            "greeting", "greetSub", "greetCount")

        val ALL = listOf(
            Occasion("birthday", "Sinh nhật", "Birthday", "rose", "hand", "bokeh", "balloons",
                "Chúc mừng sinh nhật", "Thêm tuổi mới, thêm thật nhiều niềm vui", "Happy Birthday", "Wishing you a wonderful year ahead"),
            Occasion("newyear", "Năm mới", "New Year", "night", "poster", "stars", "fireworks",
                "Chúc mừng năm mới {year}", "Sức khỏe – Thành công – Hạnh phúc", "Happy New Year {year}", "Health, happiness and success", true),
            Occasion("tet", "Tết Nguyên đán", "Lunar New Year", "tet", "hand", "blossom", "petals",
                "Chúc mừng năm mới", "Xuân {tet} – An khang thịnh vượng", "Happy Lunar New Year", "Peace, prosperity and good fortune", true),
            Occasion("midautumn", "Tết Trung thu", "Mid-Autumn", "night", "hand", "stars", "petals",
                "Vui Tết Trung thu", "Trăng tròn sum vầy, nhà nhà ấm áp", "Happy Mid-Autumn", "Full moon, warm hearts, together again"),
            Occasion("noel", "Giáng sinh", "Christmas", "noel", "hand", "stars", "snow",
                "Giáng sinh an lành", "Chúc bạn và gia đình một mùa lễ ấm áp", "Merry Christmas", "Warm wishes to you and your family", true),
            Occasion("women", "Phụ nữ 8/3, 20/10", "Women's Day", "rose", "hand", "blossom", "hearts",
                "Chúc mừng ngày Phụ nữ", "Luôn xinh đẹp, hạnh phúc và thành công", "Happy Women's Day", "Strength, joy and success"),
            Occasion("teacher", "Nhà giáo 20/11", "Teachers' Day", "forest", "serif", "bokeh", "petals",
                "Tri ân thầy cô", "Chúc mừng ngày Nhà giáo Việt Nam 20/11", "Happy Teachers' Day", "Thank you for everything you do"),
            Occasion("opening", "Khai trương", "Grand opening", "tet", "poster", "rays", "confetti",
                "Khai trương hồng phát", "Trân trọng cảm ơn quý khách", "Grand Opening", "Thank you for joining us"),
            Occasion("wedding", "Đám cưới", "Wedding", "rose", "serif", "bokeh", "hearts",
                "Lễ thành hôn", "Trăm năm hạnh phúc", "Just Married", "With love, today and always"),
            Occasion("guest", "Đón khách, hội nghị", "Guests, events", "blue", "serif", "waves", "none",
                "Kính chào quý khách", "Rất hân hạnh được đón tiếp", "Welcome", "We are glad to have you here"),
            Occasion("sale", "Khuyến mãi", "Sale", "sunset", "poster", "rays", "confetti",
                "Khuyến mãi lớn", "Giảm giá đến 50%", "Big Sale", "Up to 50% off"),
        )

        /** Các khóa mẫu sẽ đổi, lấy từ cấu hình trước khi dùng mẫu. */
        fun keep(c: Config): JSONObject = c.toJson().let { j -> JSONObject().apply { KEYS.forEach { put(it, j.get(it)) } } }

        /** Bỏ mẫu. [old] = kết quả của [keep]; mất thì về bố cục mặc định. */
        fun off(c: Config, old: JSONObject?): Config {
            val j = c.toJson()
            if (old == null) j.put("occasion", "").put("layout", "center").put("effect", "none").put("widgets", JSONArray())
            else KEYS.forEach { if (old.has(it)) j.put(it, old.get(it)) }
            return Config.from(j)
        }

        /** Ngày đang chờ của mẫu; null = không đếm (đã tới, hoặc mẫu không gắn với ngày nào). */
        fun target(id: String, t: Widgets.Date): Widgets.Date? = when (id) {
            "newyear" -> if (t.m == 1 && t.d <= 7) null else Widgets.Date(t.y + 1, 1, 1)
            "noel" -> if (t.m == 12 && t.d in 25..26) null else Widgets.Date(if (t.m == 12 && t.d > 26) t.y + 1 else t.y, 12, 25)
            "tet" -> {
                val l = Lunar.of(t.d, t.m, t.y)
                if (l.month == 1 && !l.leap && l.day <= 15) null
                else (1..400).firstNotNullOfOrNull { n -> Widgets.fromJd(t.jd + n).takeIf { d -> Lunar.of(d.d, d.m, d.y).let { it.day == 1 && it.month == 1 && !it.leap } } }
            }
            else -> null
        }

        fun countdown(id: String, now: Calendar, en: Boolean): String {
            val t = Widgets.Date(now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH))
            val days = (target(id, t) ?: return "").jd - t.jd
            if (days > 1) return if (en) "$days days to go" else "Còn $days ngày"
            val left = 86400 - now.get(Calendar.HOUR_OF_DAY) * 3600 - now.get(Calendar.MINUTE) * 60 - now.get(Calendar.SECOND)
            return String.format(java.util.Locale.US, "%02d:%02d:%02d", left / 3600, left / 60 % 60, left % 60)
        }

        /** {year}: năm mới sắp tới hoặc vừa sang; {tet}: tên can chi của năm âm lịch đó. */
        fun fill(s: String, now: Calendar): String {
            if ('{' !in s) return s
            val y = now.get(Calendar.YEAR)
            val m = now.get(Calendar.MONTH) + 1
            val l = Lunar.of(now.get(Calendar.DAY_OF_MONTH), m, y)
            return s.replace("{year}", "${if (m >= 7) y + 1 else y}")
                .replace("{tet}", Lunar.Day(1, 1, if (l.month >= 7) l.year + 1 else l.year, false).yearName)
        }

        private val YT = Regex("(?:youtu\\.be/|[?&]v=|/embed/|/shorts/|/live/)([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])")
        private val ID = Regex("^[A-Za-z0-9_-]{11}$")

        fun youtubeId(s: String): String? = if (ID.matches(s)) s else if ("youtu" in s) YT.find(s)?.groupValues?.get(1) else null
    }
}
