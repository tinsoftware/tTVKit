package net.tinsoftware.tdeskit

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Calendar
import java.util.TimeZone

class WidgetsTest {
    private val golden = File("src/test/resources/tv-widgets.txt")

    /** Mỗi mẫu: dòng "@ năm tháng ngày phút lệch-UTC", dòng JSON, rồi các nét vẽ. tDesKit chạy cùng tệp này. */
    @Test fun goldenMatchesPc() {
        val made = StringBuilder()
        golden.readText().split("\n@ ").map { it.removePrefix("@ ").split("\n") }.forEach { b ->
            val n = b[0].split(' ').map { it.toInt() }
            val c = Config.from(JSONObject(b[1]))
            val r = Widgets.build(c, Widgets.Now(Widgets.Date(n[0], n[1], n[2]), n[3], n[4]), Widgets.Wx("29°", "TP. Hồ Chí Minh · Ít mây", "cloud-sun"), extra(JSONObject(b[1]).optJSONObject("_x")))
            made.append("@ ").append(b[0]).append('\n').append(b[1]).append('\n')
            r.ops.forEach { made.append(it).append('\n') }
            made.append("dropped ").append(r.dropped.joinToString(",")).append('\n')
        }
        if (System.getenv("TV_GOLDEN") == "write") golden.writeText(made.toString())
        assertEquals(golden.readText(), made.toString())
    }

    /** Chỗ tự đặt: đọc – ghi giữ nguyên, số quá giới hạn bị kéo về, đổi bố cục mẫu thì bỏ, bản tự chỉnh thì giữ. */
    @Test fun boxes() {
        val c = Config.from(JSONObject("""{"widgets":["week","video"],"wvFile":"a.mp4","boxes":[{"id":"week","x":5000,"y":-3,"s":999},{"id":"week","x":1},{"id":"la"},{"id":"qr","x":40,"y":50,"s":160}]}"""))
        assertEquals(listOf(Box("week", 1919, 0, 250), Box("qr", 40, 50, 160)), c.boxes)
        assertEquals(c, Config.from(c.toJson()))
        val (next, own) = Preset.step(c, null, true)
        assertEquals(emptyList<Box>(), next.apply(c).boxes)
        assertEquals(c, own!!.apply(next.apply(c)))
        val files = listOf(File("a.mp4"), File("b.jpg"))
        assertEquals("a.mp4", c.widgetFile(files)?.name)
        assertEquals(listOf("b.jpg"), c.backFiles(files).map { it.name })
    }

    /** Phần đổi liên tục của mẫu, để trong khóa "_x" (cấu hình bỏ qua khóa lạ). */
    private fun extra(j: JSONObject?): Widgets.Extra = if (j == null) Widgets.Extra() else Widgets.Extra(
        j.optJSONObject("fx")?.let { f -> f.keys().asSequence().associateWith { f.getDouble(it) } } ?: emptyMap(), j.optString("fxDate"),
        if (j.has("timer")) j.getInt("timer") else null, j.optString("timerName"),
        if (j.has("a")) intArrayOf(j.getInt("a"), j.getInt("b")) else null, j.optString("teamA"), j.optString("teamB"),
        j.optString("guest"), j.optString("queue"), j.optString("counter"), j.optInt("tick"))

    /** Lõi không dùng cơ sở dữ liệu múi giờ (PC không có) nên đối chiếu quy tắc giờ mùa hè với Java. */
    @Test fun worldClock() {
        val id = mapOf("hanoi" to "Asia/Ho_Chi_Minh", "tokyo" to "Asia/Tokyo", "seoul" to "Asia/Seoul", "beijing" to "Asia/Shanghai", "singapore" to "Asia/Singapore",
            "bangkok" to "Asia/Bangkok", "delhi" to "Asia/Kolkata", "dubai" to "Asia/Dubai", "berlin" to "Europe/Berlin", "paris" to "Europe/Paris",
            "london" to "Europe/London", "newyork" to "America/New_York", "losangeles" to "America/Los_Angeles", "sydney" to "Australia/Sydney")
        val from = Lunar.jd(1, 1, 2026) * 1440L
        for (c in Widgets.CITIES) {
            val z = TimeZone.getTimeZone(id.getValue(c.id))
            for (i in 0 until 4 * 365 * 48) {
                val utc = from + i * 30L
                assertEquals("${c.id} $i", z.getOffset((utc - 2440588L * 1440) * 60000) / 60000, Widgets.cityOffset(c, utc))
            }
        }
    }

    @Test fun calendar() {
        val t = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { clear(); set(2024, 0, 1) }
        for (i in 0 until 3000) {
            val d = Widgets.fromJd(Lunar.jd(1, 1, 2024) + i)
            assertEquals(Triple(t[Calendar.YEAR], t[Calendar.MONTH] + 1, t[Calendar.DAY_OF_MONTH]), Triple(d.y, d.m, d.d))
            assertEquals((t[Calendar.DAY_OF_WEEK] + 5) % 7, d.dow)
            t.add(Calendar.DATE, 1)
        }
        // mùng 1 Tết Giáp Thìn 10/2/2024: ngày Giáp Thìn, tháng Bính Dần; Đông chí 2026 rơi vào 22/12
        assertEquals("Giáp Thìn", Lunar.canChiDay(Lunar.jd(10, 2, 2024)))
        assertEquals("Bính Dần", Lunar.canChiMonth(Lunar.of(10, 2, 2024)))
        assertEquals(17, Lunar.term(Lunar.jd(21, 12, 2026)))
        assertEquals(18, Lunar.term(Lunar.jd(22, 12, 2026)))
    }

    @Test fun ownDates() {
        assertEquals(listOf(Widgets.Own(24, 12, 2026, false, "Khai trương"), Widgets.Own(15, 8, 0, true, "Giỗ ông"), Widgets.Own(1, 2, 0, false, "x y")),
            Widgets.parseDates("24/12/2026 Khai trương\n 15/8 âm Giỗ ông\nsai\n32/1 sai\n1/2  x y\n5/5"))
    }

    /** Bản tự chỉnh nằm trong vòng trái / phải: đi hết vòng, hoặc bấm ngược lại, là về đúng nó. */
    @Test fun ownLayoutComesBack() {
        val mine = Config.from(JSONObject("""{"company":"An Phát","layout":"center","widgets":["wifi","month"],"clockStyle":"led","ticker":true}"""))
        for (right in listOf(true, false)) {
            var c = mine
            var own: Preset? = null
            val seen = HashSet<String>()
            repeat(Preset.ALL.size + 1) {
                val (p, o) = Preset.step(c, own, right)
                own = o; c = p.apply(c); seen += p.id
            }
            assertEquals(mine, c)
            assertEquals(Preset.ALL.size + 1, seen.size)
            val (a, o) = Preset.step(mine, null, right)
            assertEquals(mine, Preset.step(a.apply(mine), o, !right).first.apply(mine))
        }
        // chưa tự chỉnh gì: chỉ có các bố cục mẫu
        assertEquals(null, Preset.step(Preset.ALL[0].apply(mine), null, true).second)
    }

    @Test fun presets() {
        val c = Config.from(JSONObject("""{"company":"An Phát","color1":"#112233","notices":[{"text":"a"}]}"""))
        for (p in Preset.ALL) {
            val n = p.apply(c)
            assertTrue(p.matches(n))
            assertEquals(n, Config.from(n.toJson()))
            assertEquals(c.company + c.color1 + c.notices, n.company + n.color1 + n.notices)
        }
    }
}
