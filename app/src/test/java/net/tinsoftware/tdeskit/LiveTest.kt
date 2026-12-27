package net.tinsoftware.tdeskit

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File

class LiveTest {
    private companion object { var t = 1_000_000L }
    private lateinit var d: File

    private fun act(vararg kv: Any) = Live.act(JSONObject().also { j -> kv.toList().chunked(2).forEach { (k, v) -> j.put(k as String, v) } })
    private fun names(vararg n: String) = JSONArray(n.toList())
    private fun bad(code: Int, f: () -> Unit) { try { f(); fail("phải báo $code") } catch (e: Live.Bad) { assertEquals(code, e.code) } }

    @Before fun up() {
        d = java.nio.file.Files.createTempDirectory("live").toFile()
        Live.clock = { t }
        Live.post = { it() }
        Live.init(d)
        act("op", "winsClear"); act("op", "joinClear"); act("op", "guestClear"); act("op", "queueOff")
        act("op", "wheel", "items", names(), "numbers", false, "remove", true, "join", false, "title", "", "prize", "")
        act("op", "guest", "open", false, "auto", false)
        t += 100_000
    }

    @After fun down() { d.deleteRecursively() }

    @Test fun everyoneWinsOnce() {
        act("op", "wheel", "items", names("An", "Bình", "An", " ", "Cúc"))
        val got = ArrayList<String>()
        repeat(4) {
            act("op", "spin")
            assertTrue(Live.spinning)
            assertEquals(Live.spinList[Live.spinIndex], Live.spinName)
            assertEquals(it, Live.winners.size)   // chưa dừng thì chưa lộ
            val id = Live.spinId
            act("op", "spin")                     // bấm dồn dập không quay chồng
            assertEquals(id, Live.spinId)
            got += Live.spinName
            t += 60_000
            assertEquals(it + 1, Live.winners.size)
        }
        assertEquals(listOf("An", "An", "Bình", "Cúc"), got.sorted())
        bad(409) { act("op", "spin") }
        act("op", "unwin", "i", 0)
        assertEquals(1, Live.pool().size)
    }

    @Test fun listChangeIsSeen() {
        act("op", "wheel", "items", names("An", "Bình")); val r = Live.state().getString("itemsRev")
        act("op", "wheel", "title", "Tiệc"); assertEquals(r, Live.state().getString("itemsRev"))
        assertEquals(listOf("An", "Bình"), Live.items)
        // đổi tên, số lượng vẫn hai
        act("op", "wheel", "items", names("An", "Cúc")); assertNotEquals(r, Live.state().getString("itemsRev"))
    }

    @Test fun drawIsFair() {
        act("op", "wheel", "items", names("a", "b", "c", "d"), "remove", false)
        val n = HashMap<String, Int>()
        repeat(4000) { act("op", "spin"); n.merge(Live.spinName, 1, Int::plus); t += 60_000; act("op", "winsClear") }
        n.values.forEach { assertTrue("$n", it in 850..1150) }
    }

    @Test fun numbers() {
        act("op", "wheel", "numbers", true, "from", 250, "to", 1)
        assertEquals(250, Live.pool().size)
        assertEquals("001", Live.pool().first())
        act("op", "spin"); t += 60_000
        assertFalse(Live.spinName in Live.pool())
        act("op", "wheel", "from", 0, "to", 999_999)
        assertEquals(100_000, Live.pool().size + 1 - (if (Live.spinName.length == 5) 0 else 1))
    }

    @Test fun guests() {
        val pic = { _: File -> false }
        bad(403) { Live.send(Live.key, "1", "A", "chúc mừng", pic) }
        act("op", "guest", "open", true)
        bad(403) { Live.send("sai", "1", "A", "chúc mừng", pic) }
        Live.send(Live.key, "1", "A\u0000\n", "chúc <b>mừng</b>\nnăm mới", pic)
        assertTrue(Live.shown.isEmpty())   // chưa duyệt thì không hiện
        bad(429) { Live.send(Live.key, "1", "A", "x", pic) }
        t += 5000
        bad(400) { Live.send(Live.key, "1", "A", "  ", pic) }
        val m = Live.state().getJSONArray("msgs").getJSONObject(0)
        assertEquals("A", m.getString("name"))
        assertEquals("chúc <b>mừng</b>\nnăm mới", m.getString("text"))
        act("op", "guestOk", "id", m.getInt("id"))
        assertEquals(1, Live.shown.size)
        assertFalse(Live.state().toString().contains("\"from\":\"1\""))   // không đưa địa chỉ máy của khách ra ngoài
        val old = Live.key
        act("op", "guestKey")
        t += 5000
        bad(403) { Live.send(old, "1", "A", "x", pic) }
    }

    @Test fun joinOncePerPhone() {
        act("op", "guest", "open", true)
        bad(403) { Live.join(Live.key, "1", "An") }
        act("op", "wheel", "join", true)
        Live.join(Live.key, "1", "An"); Live.join(Live.key, "2", "Bình"); t += 3000
        Live.join(Live.key, "1", "An Nguyễn")
        assertEquals(listOf("An Nguyễn", "Bình"), Live.pool())
        repeat(2) { act("op", "spin"); t += 60_000 }
        bad(409) { Live.join(Live.key, "1", "Tên khác") }
    }

    @Test fun queue() {
        act("op", "call", "prefix", "A", "digits", 3, "number", 15, "counter", "2")
        assertEquals("A015", Live.label())
        assertEquals("Mời số A 15 đến quầy 2", Live.callText(false))
        val id = Live.callId
        act("op", "call", "step", 1); assertEquals("A016", Live.label())
        act("op", "call"); assertEquals("A016", Live.label()); assertEquals(id + 2, Live.callId)
        assertEquals(listOf("A016", "A015"), Live.calls.map { it.first })
        act("op", "queueOff"); assertFalse(Live.queueOn)
    }

    @Test fun timer() {
        assertNull(Live.timerLeft())
        act("op", "timer", "sec", 60); t += 10_000; assertEquals(50, Live.timerLeft())
        act("op", "timer", "run", false); t += 99_000; assertEquals(50, Live.timerLeft())
        act("op", "timer", "add", 60); act("op", "timer", "run", true); t += 111_000; assertEquals(-1, Live.timerLeft())
        act("op", "timer", "up", true); t += 65_500; assertEquals(65, Live.extra(java.util.Calendar.getInstance()).timer)
        act("op", "timer", "run", false); t += 9_000; act("op", "timer", "run", true); t += 5_000
        assertEquals(70, Live.extra(java.util.Calendar.getInstance()).timer)
        act("op", "timer", "sec", 9); assertEquals(9, Live.timerLeft())
        act("op", "timer", "off", true); assertNull(Live.timerLeft())
    }

    @Test fun keptAfterRestart() {
        act("op", "wheel", "items", names("An", "Bình"), "prize", "Tivi"); act("op", "spin"); t += 60_000
        act("op", "score", "a", 3, "addB", 2, "teamA", "Đỏ")
        val s = Live.state().toString(); val pool = Live.pool()
        Live.init(d)
        assertEquals(pool, Live.pool()); assertEquals(s, Live.state().toString())
        assertEquals("Tivi", Live.winners[0].prize)
    }

    @Test
    fun `vong quay dung dung nguoi trung, ten khong lon nguoc`() {
        for (n in 1..40) for (i in 0 until n) for (id in 1..60) {
            val stop = Live.wheelStop(i, n, id)
            val at = Math.floorMod(-stop.toInt(), 360) / (360f / n)          // phần đang ở kim
            assertEquals(i, at.toInt())
            val name = stop + (i + .5f) * 360f / n                            // góc tên người trúng
            assertTrue(kotlin.math.abs(Math.IEEEremainder(name.toDouble(), 360.0)) <= 10.01)
            assertFalse(Live.wheelFlip(name))
        }
        assertTrue(Live.wheelFlip(180f))
        assertFalse(Live.wheelFlip(90f))
    }

    @Test
    fun `phim remote goi so, dem gio, ti so`() {
        act("op", "queueOff"); act("op", "call", "number", 4); act("op", "show", "mode", "queue")
        assertTrue(Live.remote("ok")); assertEquals(5, Live.number)
        assertTrue(Live.remote("right")); assertTrue(Live.remote("left")); assertEquals(5, Live.number)
        val id = Live.callId
        assertTrue(Live.remote("down")); assertEquals(5, Live.number); assertEquals(id + 1, Live.callId)
        assertFalse(Live.remote("up"))

        act("op", "timer", "off", true)
        Live.openHere("timer")
        assertEquals("timer", Live.mode); assertEquals(300, Live.timerLeft()); assertFalse(Live.timerRun)
        Live.remote("right"); assertEquals(600, Live.timerLeft()); assertFalse(Live.timerRun)
        Live.remote("left"); Live.remote("left"); assertEquals(1800, Live.timerLeft())   // hết đầu này thì vòng sang đầu kia
        Live.remote("right"); assertEquals(300, Live.timerLeft())
        Live.remote("ok"); assertTrue(Live.timerRun); t += 10_000
        assertFalse(Live.remote("right"))                                               // đang chạy: không đổi mốc
        Live.remote("up"); assertEquals(350, Live.timerLeft())
        repeat(9) { Live.remote("down") }; assertEquals(50, Live.timerLeft())
        Live.remote("ok"); assertFalse(Live.timerRun)
        Live.remote("ok"); t += 60_000; assertEquals(-10, Live.timerLeft())
        Live.remote("ok"); assertEquals(300, Live.timerLeft()); assertTrue(Live.timerRun)  // hết giờ thì OK chạy lượt mới
        act("op", "timer", "off", true)

        act("op", "score", "a", 0, "b", 0); act("op", "show", "mode", "score")
        Live.remote("up", 0); Live.remote("up", 1); Live.remote("up", 1); Live.remote("down", 0); Live.remote("down", 0)
        assertEquals(0, Live.a); assertEquals(2, Live.b)
        reset(); assertEquals(0, Live.b); assertFalse(Live.canReset())
        act("op", "score", "on", false)
        Live.openHere("wall"); assertTrue(Live.open)
        act("op", "show", "mode", "")
    }

    private fun reset() = act("op", "reset", "mode", Live.mode)

    @Test
    fun `giu OK dat lai tung su kien`() {
        act("op", "call", "number", 41); act("op", "call", "step", 1); act("op", "show", "mode", "queue")
        act("op", "reset", "mode", "score"); assertEquals(42, Live.number)       // khác màn hình đang chiếu: bỏ qua
        reset(); assertEquals("queue", Live.mode); assertFalse(Live.queueOn); assertTrue(Live.calls.isEmpty())
        Live.remote("ok"); assertEquals(1, Live.number)

        act("op", "timer", "sec", 600); act("op", "show", "mode", "timer"); t += 90_000
        Live.remote("up"); assertEquals(570, Live.timerLeft())
        reset(); assertEquals(600, Live.timerLeft()); assertFalse(Live.timerRun); assertFalse(Live.canReset())
        act("op", "timer", "run", true); t += 700_000; assertEquals(-100, Live.timerLeft())
        reset(); assertEquals(600, Live.timerLeft())                             // đã quá giờ
        act("op", "timer", "up", true); t += 5_000; reset(); assertEquals(0, Live.timerLeft()); assertFalse(Live.timerRun)
        act("op", "timer", "off", true)

        act("op", "wheel", "items", names("A", "B", "C")); act("op", "show", "mode", "wheel")
        assertFalse(Live.canReset())
        act("op", "spin"); assertFalse(Live.canReset()); reset()                 // đang quay: không xóa
        t += 60_000; assertEquals(1, Live.winners.size); assertEquals(2, Live.pool().size)
        reset(); assertTrue(Live.winners.isEmpty()); assertEquals(3, Live.pool().size); assertEquals(3, Live.items.size)
        act("op", "show", "mode", "")
    }
}
