package net.tinsoftware.ttvkit

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CoreTest {
    private fun lunar(d: Int, m: Int, y: Int, ld: Int, lm: Int, ly: Int, leap: Boolean = false) =
        assertEquals(Lunar.Day(ld, lm, ly, leap), Lunar.of(d, m, y))

    @Test fun lunarDates() {
        lunar(10, 2, 2024, 1, 1, 2024)
        lunar(29, 1, 2025, 1, 1, 2025)
        lunar(28, 1, 2025, 29, 12, 2024)
        lunar(25, 7, 2025, 1, 6, 2025, true)   // tháng 6 nhuận
        lunar(17, 2, 2026, 1, 1, 2026)
        lunar(25, 9, 2026, 15, 8, 2026)        // Trung thu
        lunar(6, 2, 2027, 1, 1, 2027)
        assertEquals("Bính Ngọ", Lunar.of(17, 2, 2026).yearName)
        assertEquals("Ất Tỵ", Lunar.of(16, 2, 2026).yearName)
    }

    @Test fun noticeWindow() {
        val day = Notice("x", "08:00", "17:00", "work")
        assertTrue(day.activeAt(8 * 60, 1))
        assertFalse(day.activeAt(17 * 60, 1))
        assertFalse(day.activeAt(9 * 60, 6))
        val night = Notice("x", "22:00", "06:00", "work")
        assertTrue(night.activeAt(23 * 60, 5))
        assertTrue(night.activeAt(60, 6))      // rạng sáng thứ Bảy vẫn thuộc ca tối thứ Sáu
        assertFalse(night.activeAt(60, 1))     // rạng sáng thứ Hai thuộc tối Chủ nhật
        assertFalse(night.activeAt(12 * 60, 3))
        assertTrue(Notice("x", "", "", "all").activeAt(0, 7))
    }

    @Test fun configIsAlwaysValid() {
        val c = Config.from(JSONObject("""{"accent":"red","slideSec":1,"dim":999,"layout":"zz","syncUrl":"http://a","lat":"x","notices":[1,{"text":"a"}]}"""))
        assertEquals("#3D9BFF", c.accent)
        assertEquals(5, c.slideSec)
        assertEquals(80, c.dim)
        assertEquals("corner", c.layout)
        assertEquals("", c.syncUrl)
        assertEquals(10.78, c.lat, 0.0)
        assertEquals(1, c.notices.size)
        assertEquals(c, Config.from(JSONObject(c.toJson().toString())))
    }

    @Test fun wifiQr() {
        val c = Config.from(JSONObject().put("qr", "wifi").put("ssid", "Khách; A").put("wifiPass", "a:b\\\"c"))
        assertEquals("WIFI:T:WPA;S:Khách\\; A;P:a\\:b\\\\\\\"c;;", c.qrContent())
        assertNull(Config.from(JSONObject().put("qr", "link")).qrContent())
    }

    @Test fun safeNames() {
        assertEquals("a b.jpg", Store.safeName("../../a b.jpg"))
        assertEquals("ảnh 1.png", Store.safeName("C:\\x\\ảnh 1.png"))
        assertNull(Store.safeName("x.apk"))
        assertNull(Store.safeName("..jpg"))
        assertNull(Store.safeName(""))
    }

    @Test fun weatherParse() {
        val w = Net.parseWeather("""{"properties":{"timeseries":[{"data":{"instant":{"details":{"air_temperature":30.6}},"next_1_hours":{"summary":{"symbol_code":"partlycloudy_day"}}}}]}}""", "k", 5)
        assertEquals(Net.Weather(31, "partlycloudy_day", "k", 5), w)
    }
}
