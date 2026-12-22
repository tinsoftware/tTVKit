package net.tinsoftware.tdeskit

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DecorTest {
    private val golden = File("src/test/resources/tv-decor.txt")

    /** tDesKit chạy cùng tệp này (tests/tv-decor.txt). */
    @Test fun goldenMatchesPc() {
        val o = StringBuilder()
        for (b in Decor.BACKS) o.append("back $b ").append(Decor.back(b, 0xFF3D9BFF.toInt()).hash()).append('\n')
        for (s in Decor.CLOCKS.drop(1)) for ((h, m, n) in listOf(Triple(0, 9, 5), Triple(9, 41, 30), Triple(12, 0, 59), Triple(23, 58, 1)))
            for (k in 0..3) o.append("clock $s $h $m $n $k ")
                .append(Decor.clock(s, h, m, n, k and 1 == 1, k and 2 == 0, 0xFFF8FAFC.toInt(), 0xFFFBBF24.toInt()).hash()).append('\n')
        if (System.getenv("TV_GOLDEN") == "write") golden.writeText(o.toString())
        assertEquals(golden.readText(), o.toString())
    }

    @Test fun configKeepsOldProfiles() {
        // hồ sơ của bản cũ không có khóa mới: phải ra đúng vẻ ngoài cũ
        val c = Config.from(JSONObject("{}"))
        assertEquals(listOf("tech", "digital", "plain", "#FFFFFF", "#FFFFFF", false), listOf(c.font, c.clockStyle, c.bgStyle, c.textColor, c.clockColor, c.clockSec))
        val n = Config.from(JSONObject("""{"font":"hand","clockStyle":"led","bgStyle":"geo","textColor":"#112233","clockSec":true}"""))
        assertEquals(n, Config.from(n.toJson()))
        assertEquals("led", n.clockStyle)
        assertEquals("tech", Config.from(JSONObject("""{"font":"x"}""")).font)
    }

    @Test fun shapesStayInside() {
        for (s in Decor.CLOCKS.drop(1)) for (h in 0..23) for (k in 0..3) {
            val d = Decor.clock(s, h, 58, 47, k and 1 == 1, k and 2 == 0, -1, -1)
            for (p in d.shapes.flatMap { it.pts }) for (i in p.indices) assertTrue("$s $h $k ${p[i]}", p[i] in -1..(if (i % 2 == 0) d.w else d.h) + 1)
        }
    }
}
