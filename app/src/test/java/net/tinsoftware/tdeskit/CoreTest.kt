package net.tinsoftware.tdeskit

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

class ShareTest {
    private fun nal(start: Int, vararg b: Int) = ByteArray(start - 1) + 1 + ByteArray(b.size) { b[it].toByte() }

    /** Cắt luồng ở mọi cỡ vẫn ra đúng từng khung; khung nhiều lát không bị tách đôi. */
    @Test fun framesSurviveAnyChunking() {
        val f1 = nal(4, 0x67, 1, 2) + nal(4, 0x68, 3) + nal(3, 0x65, 0x88, 9, 0, 0) + nal(3, 0x65, 0x40, 7)
        val f2 = nal(4, 0x41, 0x9a, 5) + nal(3, 0x41, 0x40, 6)
        val f3 = nal(3, 0x41, 0x9a, 5)
        val tail = nal(4, 0x67, 1)
        val all = f1 + f2 + f3 + tail
        for (n in 1..all.size) {
            val got = ArrayList<Pair<List<Byte>, Boolean>>()
            val sp = FrameSplitter { b, len, key -> got += b.copyOf(len).toList() to key }
            for (i in all.indices step n) sp.feed(byteArrayOf(5) + all.copyOfRange(i, minOf(all.size, i + n)), 1)
            assertEquals("n=$n", listOf(f1.toList() to true, f2.toList() to false, f3.toList() to false), got)
        }
    }

    @Test fun sealedShareCommand() {
        val sk = Crypt.random(32)
        val pk = Crypt.publicKey(sk)
        val k = Crypt.hmac(Crypt.shared(sk, ShareState.publicKey), "tdk tv share".toByteArray(), pk, ShareState.publicKey)
        val d = Crypt.seal(k, ByteArray(12), """{"port":47590,"code":"123456"}""".toByteArray(), ByteArray(0))
        assertEquals("123456", ShareState.unseal(pk, d).getString("code"))
        d[3] = (d[3] + 1).toByte()
        assertThrows(java.io.IOException::class.java) { ShareState.unseal(pk, d) }
        assertThrows(java.io.IOException::class.java) { Crypt.shared(sk, ByteArray(32)) }
    }

    @Test fun updateManifest() {
        val sha = "a".repeat(64)
        val r = Updater.parse("""{"app":"tDesKit-TV","version":"0.3.0","code":300,"assets":[{"name":"x.apk","url":"https://a/x.apk","size":5,"sha256":"$sha"}]}""")
        assertEquals(Updater.Release("0.3.0", 300, "https://a/x.apk", 5, sha), r)
        val h = 3600_000L   // vừa mở app: hỏi ngay; chưa có mạng: thử lại sau 5 phút; hỏi được rồi: 4 giờ
        assertTrue(Updater.due(1000, 0, 0) && !Updater.due(60_000, 0, 1000) && Updater.due(302_000, 0, 1000))
        assertTrue(!Updater.due(3 * h, 1000, 1000) && Updater.due(5 * h, 1000, 1000))
        assertThrows(Exception::class.java) { Updater.parse("""{"version":"1","code":1,"assets":[{"url":"u","size":5,"sha256":"x"}]}""") }
    }

    @Test fun discoveryReply() {
        assertEquals(Presenter("PC", "123456789", "1.2.3.4", 47590, "A"),
            Finder.parse("""{"app":"tDesKit","name":"PC","id":"123456789","fp":"A","port":47590,"present":true}""", "1.2.3.4"))
        assertNull(Finder.parse("""{"app":"tDesKit","name":"PC","present":false}""", "1.2.3.4"))
        assertNull(Finder.parse("x", "1.2.3.4"))
    }

    /** Nối thật với tDesKit-cli --host --present trên máy build: TDK_TEST="mã tham gia" (cổng 47590). */
    @Test fun watchRealHost() {
        val code = System.getenv("TDK_TEST") ?: return
        java.net.Socket("127.0.0.1", Wire.PORT).use { s ->
            s.soTimeout = 15000
            val w = Wire(s.getInputStream().buffered(65536), s.getOutputStream())
            w.handshake("TV thử")
            println("fp=${w.fingerprint} name=${w.hostName}")
            w.auth(code)
            var frames = 0
            var keys = 0
            val sp = FrameSplitter { _, _, k -> frames++; if (k) keys++ }
            val types = HashSet<Int>()
            while (frames < 60) {
                val m = w.recv()
                types += m[0].toInt()
                if (m[0].toInt() == Wire.M_AUTH_RESULT) println(String(m, 1, m.size - 1))
                if (m[0].toInt() == Wire.M_VIDEO) sp.feed(m, 1)
            }
            println("types=$types frames=$frames keys=$keys")
            assertTrue(keys >= 1)
        }
        val b = ByteArray(1 shl 20)
        val t = System.nanoTime()
        repeat(20) { Crypt.seal(ByteArray(32), ByteArray(12), b, ByteArray(4)) }
        println("aead MB/s=" + 20e9 / (System.nanoTime() - t))
    }
}
