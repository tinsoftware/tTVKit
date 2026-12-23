package net.tinsoftware.tdeskit

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar

class ScheduleTest {
    private fun at(y: Int, m: Int, d: Int, h: Int = 9, n: Int = 0) = Calendar.getInstance().apply { clear(); set(y, m - 1, d, h, n) }
    private fun cfg(s: String) = Config.from(JSONObject(s))

    @Test fun rulesByTimeAndDate() {
        val c = cfg("""{"company":"A","layout":"corner","schedule":[
            {"show":"lay:menu","from":"11:00","to":"13:00","days":"work"},
            {"show":"occ:noel","d1":"24/12","d2":"25/12"},
            {"show":"pre:shop","d1":"28/12","d2":"3/1"},
            {"show":"occ:opening","d1":"10/01/2027"},{"show":"lay:sai"},{"show":"pre:sai"}]}""")
        assertEquals(4, c.schedule.size)
        assertEquals(c, Config.from(c.toJson()))
        assertEquals("", Schedule.now(c, at(2026, 12, 23)))
        assertEquals("lay:menu", Schedule.now(c, at(2026, 12, 23, 11)))
        assertEquals("", Schedule.now(c, at(2026, 12, 23, 13)))
        assertEquals("", Schedule.now(c, at(2026, 12, 26, 11)))         // thứ Bảy
        assertEquals("occ:noel", Schedule.now(c, at(2026, 12, 25)))
        assertEquals("lay:menu", Schedule.now(c, at(2026, 12, 25, 12))) // dòng trên được ưu tiên
        assertEquals("pre:shop", Schedule.now(c, at(2026, 12, 31)))
        assertEquals("pre:shop", Schedule.now(c, at(2027, 1, 3)))
        assertEquals("", Schedule.now(c, at(2027, 1, 4)))
        assertEquals("occ:opening", Schedule.now(c, at(2027, 1, 10)))
        assertEquals("menu", Schedule.apply(c, "lay:menu").layout)
        assertEquals("noel", Schedule.apply(c, "occ:noel").occasion)
        assertEquals(c, Schedule.apply(c, ""))
    }

    @Test fun holidaysByThemselves() {
        val c = cfg("""{"autoOcc":true}""")
        assertEquals("occ:noel", Schedule.now(c, at(2026, 12, 23)))
        assertEquals("", Schedule.now(c, at(2026, 12, 27)))
        assertEquals("occ:newyear", Schedule.now(c, at(2026, 12, 31)))
        assertEquals("occ:tet", Schedule.now(c, at(2027, 2, 6)))
        assertEquals("occ:midautumn", Schedule.now(c, at(2026, 9, 25)))
        assertEquals("", Schedule.now(cfg("""{"autoOcc":true,"occasion":"wedding"}"""), at(2026, 12, 23)))
    }

    /** Chuỗi mẫu trong tài liệu VietQR của NAPAS. */
    @Test fun vietQr() {
        assertEquals("00020101021138570010A00000072701270006970403011300110123456780208QRIBFTTA53037045802VN63049E6F", Bank.code("970403", "0011012345678", "", ""))
        assertEquals("Thanh toan don hang Do 1", Bank.plain("Thanh toán đơn hàng – Đỏ #1"))
        assertNull(Bank.code("970403", "", "", ""))
    }

    @Test fun rates() {
        val r = Net.parseRates("""{"date":"2026-12-22","usd":{"vnd":26000,"eur":0.93,"xau":0.00028,"1inch":2}}""", 1)
        assertEquals("22/12", r.date)
        assertEquals(26000.0, r.vnd.getValue("VND").let { 26000.0 / it }, 1e-6)
        assertEquals("111.953.000", Widgets.money(r.vnd.getValue("XAU"), false))
        assertEquals("161,6", Widgets.money(161.55, false))
        assertEquals("26,112", Widgets.money(26112.02, true))
    }
}
