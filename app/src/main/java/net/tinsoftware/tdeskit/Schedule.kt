package net.tinsoftware.tdeskit

import org.json.JSONObject
import java.util.Calendar

/** Một dòng lịch phát: đúng giờ, đúng ngày thì màn hình đổi sang [show], hết thì tự về như cũ (cấu hình gốc không bị sửa). */
data class Rule(
    /** occ:<mẫu dịp lễ> · pre:<bố cục mẫu> · lay:<cách bày> */
    val show: String, val from: String, val to: String, val days: String,
    /** "24/12" (hằng năm) hoặc "24/12/2026"; rỗng = không giới hạn */
    val d1: String, val d2: String,
) {
    fun toJson(): JSONObject = JSONObject().put("show", show).put("from", from).put("to", to).put("days", days).put("d1", d1).put("d2", d2)

    fun activeAt(t: Calendar): Boolean {
        val weekday = (t.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1
        return Notice("", from, to, days).activeAt(t.get(Calendar.HOUR_OF_DAY) * 60 + t.get(Calendar.MINUTE), weekday) &&
            inDates(t.get(Calendar.YEAR), t.get(Calendar.MONTH) + 1, t.get(Calendar.DAY_OF_MONTH))
    }

    private fun inDates(y: Int, m: Int, d: Int): Boolean {
        val a = day(d1)
        val b = day(d2)
        if (a == null && b == null) return true
        val yearly = (a == null || a.y == 0) && (b == null || b.y == 0)
        if (yearly) {
            val n = m * 100 + d
            val lo = a?.let { it.m * 100 + it.d }
            val hi = b?.let { it.m * 100 + it.d }
            // chỉ có một đầu: đúng ngày đó; khoảng vắt qua năm mới (28/12 – 3/1) vẫn đúng
            return if (lo == null || hi == null) n == (lo ?: hi) else if (lo <= hi) n in lo..hi else n >= lo || n <= hi
        }
        val n = y * 10000 + m * 100 + d
        fun full(x: Widgets.Date, near: Widgets.Date?) = (if (x.y != 0) x.y else near?.y ?: y) * 10000 + x.m * 100 + x.d
        return (a == null || n >= full(a, b)) && (b == null || n <= full(b, a))
    }

    companion object {
        val LAYOUTS = listOf("corner", "center", "board", "float", "greet", "video", "menu", "right", "clock")
        private val DAY = Regex("^(\\d{1,2})/(\\d{1,2})(?:/(\\d{4}))?$")

        fun day(s: String): Widgets.Date? {
            val g = DAY.find(s.trim())?.groupValues ?: return null
            val d = g[1].toInt()
            val m = g[2].toInt()
            return if (d in 1..31 && m in 1..12) Widgets.Date(if (g[3].isEmpty()) 0 else g[3].toInt(), m, d) else null
        }

        fun known(show: String): Boolean = show.substringAfter(':').let { id ->
            when (show.substringBefore(':')) {
                "occ" -> Occasion.ALL.any { it.id == id }
                "pre" -> Preset.ALL.any { it.id == id }
                "lay" -> id in LAYOUTS
                else -> false
            }
        }
    }
}

object Schedule {
    /** Đang phải hiện gì theo lịch; rỗng = màn hình gốc. Dòng đứng trên được ưu tiên, sau cùng mới tới tự đổi theo dịp lễ. */
    fun now(c: Config, t: Calendar): String {
        c.schedule.firstOrNull { it.activeAt(t) }?.let { return it.show }
        // người dùng đang tự chọn một mẫu dịp lễ thì không giành
        if (c.autoOcc && c.occasion.isEmpty()) auto(Widgets.Date(t.get(Calendar.YEAR), t.get(Calendar.MONTH) + 1, t.get(Calendar.DAY_OF_MONTH))).let { if (it.isNotEmpty()) return "occ:$it" }
        return ""
    }

    fun auto(d: Widgets.Date): String {
        val l = Lunar.of(d.d, d.m, d.y)
        val n = d.m * 100 + d.d
        return when {
            !l.leap && (l.month == 12 && l.day >= 23 || l.month == 1 && l.day <= 10) -> "tet"
            n in 1218..1226 -> "noel"
            n >= 1228 || n <= 103 -> "newyear"
            n in 306..308 || n in 1018..1020 -> "women"
            n in 1118..1120 -> "teacher"
            !l.leap && l.month == 8 && l.day in 10..15 -> "midautumn"
            else -> ""
        }
    }

    fun apply(c: Config, show: String): Config {
        val id = show.substringAfter(':')
        return when (show.substringBefore(':')) {
            "occ" -> Occasion.ALL.find { it.id == id }?.apply(c)
            "pre" -> Preset.ALL.find { it.id == id }?.apply(c)
            "lay" -> c.copy(layout = id)
            else -> null
        } ?: c
    }
}
