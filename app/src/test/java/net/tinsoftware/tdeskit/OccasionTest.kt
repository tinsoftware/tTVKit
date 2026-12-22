package net.tinsoftware.tdeskit

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

class OccasionTest {
    private fun at(y: Int, m: Int, d: Int, h: Int = 8, n: Int = 0, s: Int = 0): Calendar = GregorianCalendar(y, m - 1, d, h, n, s)

    @Test fun templatesAreValidAndUndoable() {
        val mine = Config.from(JSONObject("""{"company":"A","layout":"board","widgets":["month"],"font":"round","color1":"#112233","bgMode":"media","greeting":"cũ"}"""))
        for (lang in listOf("vi", "en")) for (o in Occasion.ALL) {
            val c = o.apply(mine.copy(lang = lang))
            assertEquals(o.id, c, Config.from(c.toJson()))   // mọi giá trị trong mẫu đều hợp lệ
            assertTrue(o.id, c.greeting.isNotEmpty() && c.layout == "greet" && c.company == "A")
        }
        // đi qua hai mẫu rồi bỏ: về đúng bản gốc
        val keep = Occasion.keep(mine)
        val c = Occasion.ALL[1].apply(Occasion.ALL[0].apply(mine)).copy(company = "B")
        assertEquals(mine.copy(company = "B"), Occasion.off(c, JSONObject(keep.toString())))
        assertEquals("center", Occasion.off(c, null).layout)
    }

    @Test fun countsDown() {
        assertEquals("Còn 10 ngày", Occasion.countdown("newyear", at(2026, 12, 22), false))
        assertEquals("00:00:05", Occasion.countdown("newyear", at(2026, 12, 31, 23, 59, 55), false))
        assertEquals("", Occasion.countdown("newyear", at(2027, 1, 1, 0, 0, 0), false))
        assertEquals("3 days to go", Occasion.countdown("noel", at(2026, 12, 22), true))
        // mùng 1 Tết Đinh Mùi: 6/2/2027
        assertEquals("Còn 46 ngày", Occasion.countdown("tet", at(2026, 12, 22), false))
        assertEquals("15:30:00", Occasion.countdown("tet", at(2027, 2, 5, 8, 30), false))
        assertEquals("", Occasion.countdown("tet", at(2027, 2, 6), false))
        assertEquals("", Occasion.countdown("birthday", at(2027, 2, 6), false))
    }

    @Test fun fillsYear() {
        for (t in listOf(at(2026, 12, 22), at(2027, 1, 2), at(2027, 2, 6))) assertEquals("2027 Đinh Mùi", Occasion.fill("{year} {tet}", t))
    }

    @Test fun youtubeLinks() {
        val id = "dQw4w9WgXcQ"
        for (u in listOf(id, "https://youtu.be/$id?si=x", "https://www.youtube.com/watch?v=$id&t=3s", "https://m.youtube.com/watch?app=x&v=$id",
            "youtube.com/shorts/$id", "https://www.youtube.com/embed/$id", "https://www.youtube.com/live/$id?x=1")) assertEquals(u, id, Occasion.youtubeId(u))
        for (u in listOf("", "https://www.youtube.com/@kenh", "https://www.youtube.com/playlist?list=PL12345678901", "https://vimeo.com/?v=$id", "https://youtu.be/${id}abc", "');alert(1)//"))
            assertNull(u, Occasion.youtubeId(u))
        val c = Config.from(JSONObject("""{"layout":"video","videoSrc":"youtube","youtube":"https://youtu.be/$id"}"""))
        assertEquals(id, c.youtubeId())
        assertNull(c.copy(videoSrc = "file").youtubeId())
    }

    @Test fun oldProfilesUnchanged() {
        val c = Config.from(JSONObject("{}"))
        assertEquals(listOf("", "none", false, "file", false), listOf(c.occasion, c.effect, c.music, c.videoSrc, c.videoSound))
    }
}
