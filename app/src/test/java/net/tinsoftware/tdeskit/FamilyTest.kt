package net.tinsoftware.tdeskit

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class FamilyTest {
    private fun at(d: Int, h: Int, n: Int = 0) = Calendar.getInstance().apply { clear(); set(2026, 11, d, h, n) }.timeInMillis   // 12/2026
    private val min = 60_000L
    private fun FamilyClock.watch(from: Long, minutes: Int): List<String> {
        val out = ArrayList<String>()
        for (i in 1..minutes * 60) out += tick(from + i * 1000L, 1000, true)
        return out
    }

    @Test fun rulesRoundTripAndBounds() {
        val r = FamilyRules(90, 180, true, "20:45", "07:00", 45, "Đi ngủ nhé", "Rửa bát | 20\nQuét nhà", 2, 10, false, listOf("a.b"))
        assertEquals(r, FamilyRules.from(r.toJson()))
        assertEquals(listOf("Rửa bát" to 20, "Quét nhà" to 15), r.choreList())
        val b = FamilyRules.from(JSONObject("""{"workMin":-5,"restMin":99999,"bedFrom":"25:99","bedTo":"7:05","asks":99}"""))
        assertEquals(listOf(0, 1440, 20), listOf(b.workMin, b.restMin, b.asks))
        assertEquals("21:30" to "07:05", b.bedFrom to b.bedTo)
    }

    @Test fun warnsThenLocks() {
        val c = FamilyClock(FamilyRules(workMin = 60, bed = false))
        val t = at(28, 9)   // thứ Hai
        assertEquals(listOf("break", "warn10", "warn2"), c.watch(t, 60))
        assertEquals("time", c.reason(t + 60 * min))
        c.tick(t + 61 * min, 1000, true)
        assertEquals(60 * min, c.usedMs)                       // đang khoá thì không đếm thêm
        c.grant(t + 61 * min, 15)
        assertEquals("" to 15 * min, c.reason(t + 61 * min) to c.left(t + 61 * min))
        assertEquals("time", FamilyClock(FamilyRules(workMin = 30, bed = false)).apply { load(c.toJson()) }.reason(t))
    }

    @Test fun grantIsUsableAfterLimitLowered() {
        val c = FamilyClock(FamilyRules(workMin = 120, bed = false))
        val t = at(28, 9)
        c.watch(t, 100)
        c.rules = c.rules.copy(workMin = 60)
        val now = t + 100 * min
        assertEquals("time", c.reason(now))
        c.grant(now, 15)
        assertEquals(15 * min, c.left(now))
    }

    @Test fun weekendAndNoLimit() {
        val c = FamilyClock(FamilyRules(60, 0, false))
        assertEquals(60, c.limit(at(25, 9)))
        assertEquals(0, c.limit(at(26, 9)))
        assertEquals(Long.MAX_VALUE, c.left(at(26, 9)))
    }

    @Test fun bedtime() {
        val c = FamilyClock(FamilyRules(0, 0, true, "21:30", "06:30"))
        assertEquals(30 * min, c.left(at(28, 21)))
        assertEquals("bed", c.reason(at(28, 21, 30)))
        assertEquals("bed", c.reason(at(29, 5)))
        assertEquals("", c.reason(at(29, 6, 30)))
        c.grant(at(28, 22), 15)
        assertEquals("", c.reason(at(28, 22, 14)))
        assertEquals("bed", c.reason(at(28, 22, 15)))
        // bật lúc đang trong giờ ngủ: tối nay chưa khoá
        val d = FamilyClock(FamilyRules(0, 0, true))
        d.skipBed(at(28, 23))
        assertEquals("", d.reason(at(29, 6)))
        assertEquals("bed", d.reason(at(29, 21, 30)))
        // chưa có giờ đúng
        assertEquals("", d.reason(1000))
    }

    @Test fun parentAndManual() {
        val c = FamilyClock(FamilyRules(workMin = 1, bed = false))
        val t = at(28, 9)
        c.parentMode(t, 120)
        c.watch(t, 10)
        assertEquals(0, c.usedMs)
        c.lock()
        assertEquals("manual", c.reason(t))
        c.unlock()
        assertEquals("", c.reason(t))
    }

    @Test fun newDayAndClockMovedBack() {
        val c = FamilyClock(FamilyRules(bed = false))
        c.watch(at(28, 9), 10)
        c.roll(1000)                                           // TV vừa bật, giờ 1970
        c.roll(at(28, 10))
        assertEquals(10 * min, c.usedMs)
        c.roll(at(27, 10))                                     // lùi ngày để gian giờ
        assertEquals(10 * min, c.usedMs)
        c.roll(at(28, 10))
        assertEquals(10 * min, c.usedMs)
        c.roll(at(29, 0, 1))
        assertEquals(0, c.usedMs)
    }

    @Test fun asks() {
        val c = FamilyClock(FamilyRules(workMin = 1, bed = false, asks = 2))
        val t = at(28, 9)
        c.watch(t, 1)
        assertTrue(c.askFor(t, "Rửa bát", 20))
        assertFalse(c.askFor(t, "x", 20))                      // còn đang chờ
        c.answer(t + min, false)
        assertEquals("time", c.reason(t + min))
        assertTrue(c.askFor(t + min, "", 10))
        c.answer(t + min, true)
        assertEquals(10 * min, c.left(t + min))
        assertFalse(c.canAsk())
    }
}

class PowerTest {
    private fun at(d: Int, h: Int, n: Int = 0) = Calendar.getInstance().apply { clear(); set(2026, 11, d, h, n) }.timeInMillis   // 28/12/2026 là thứ Hai

    @Test fun nextTime() {
        val p = PowerPlan(true, true, listOf(PowerRule(true, "06:30", "12345"), PowerRule(false, "22:00", "1234567")))
        assertEquals(at(28, 6, 30) to true, p.next(at(28, 5))!!.let { it.first to it.second.on })
        assertEquals(at(28, 22) to false, p.next(at(28, 6, 30))!!.let { it.first to it.second.on })
        assertEquals(at(26, 22), p.next(at(26, 1))!!.first)                       // thứ Bảy không có giờ bật
        assertEquals(at(28, 6, 30), p.next(at(27, 22))!!.first)
        assertEquals(at(35, 6, 30), PowerPlan(true, true, p.list.take(1)).copy(list = listOf(PowerRule(true, "06:30", "1"))).next(at(28, 6, 30))!!.first)   // đúng một tuần sau
        assertEquals(null, PowerPlan(true).next(at(28, 5)))
        assertFalse(PowerPlan(true).active)
    }

    @Test fun planFromJson() {
        val p = PowerPlan.from(JSONObject("""{"on":true,"list":[{"on":false,"at":"22:00","days":""},{"on":true,"at":"6:30"},{"on":true,"at":"06:30","days":"975a1"},{"on":true,"at":"24:00"},5]}"""))
        assertEquals(listOf(PowerRule(true, "06:30", "157"), PowerRule(false, "22:00", "1234567")), p.list)
        assertEquals(p, PowerPlan.from(p.toJson()))
    }
}
