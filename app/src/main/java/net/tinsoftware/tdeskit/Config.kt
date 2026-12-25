package net.tinsoftware.tdeskit

import org.json.JSONArray
import org.json.JSONObject

/** Cấu hình – một đối tượng JSON phẳng. [from] luôn trả về giá trị hợp lệ, dù tệp vào thiếu hay sai. */
data class Notice(val text: String, val from: String, val to: String, val days: String) {
    /** [minute] phút trong ngày; [weekday] 1 = Thứ Hai … 7 = Chủ nhật. Khung giờ qua nửa đêm (22:00–06:00) dùng được. */
    fun activeAt(minute: Int, weekday: Int): Boolean {
        val a = parse(from)
        val b = parse(to)
        // sau nửa đêm của khung qua đêm vẫn tính là ngày hôm trước
        val overnight = a != null && b != null && a > b
        val day = if (overnight && minute < b!!) (weekday + 5) % 7 + 1 else weekday
        if (days == "work" && day > 5) return false
        if (days == "weekend" && day < 6) return false
        if (overnight) return minute >= a!! || minute < b!!
        return minute >= (a ?: 0) && minute < (b ?: 1440)
    }

    companion object {
        fun parse(t: String): Int? {
            val m = Regex("^(\\d{1,2}):(\\d{2})$").find(t) ?: return null
            val h = m.groupValues[1].toInt()
            val n = m.groupValues[2].toInt()
            return if (h < 24 && n < 60) h * 60 + n else null
        }
    }
}

/** Widget người dùng tự đặt chỗ: góc trái trên theo khung 1920 × 1080, cỡ theo phần trăm. */
data class Box(val id: String, val x: Int, val y: Int, val s: Int) {
    companion object {
        fun json(l: List<Box>) = JSONArray(l.map { JSONObject().put("id", it.id).put("x", it.x).put("y", it.y).put("s", it.s) })
    }
}

/** Chữ của đồng hồ, ngày dương, ngày âm: cỡ (%), phông riêng ("" = theo phông chung), đậm, nghiêng. */
data class TextStyle(val size: Int, val font: String, val bold: Boolean, val italic: Boolean)

data class Config(
    val company: String, val slogan: String,
    /** Chữ riêng của tên và câu giới thiệu: cỡ (%), [nameOwn] bật thì dùng phông, màu riêng thay cho bộ chung. */
    val nameSize: Int, val nameOwn: Boolean, val nameFont: String, val nameColor: String,
    val sloganSize: Int, val sloganOwn: Boolean, val sloganFont: String, val sloganColor: String,
    val nameBold: Boolean, val nameItalic: Boolean, val sloganBold: Boolean, val sloganItalic: Boolean,
    val clockText: TextStyle, val dateText: TextStyle, val lunarText: TextStyle,
    val accent: String,
    val layout: String,
    /** Logo: cỡ (% cỡ mặc định), bo góc (% cạnh ngắn, 50 = bầu dục), làm mờ (%), nền trắng phía sau. */
    val logoSize: Int, val logoRound: Int, val logoFade: Int, val logoPlate: Boolean,
    val bgMode: String, val color1: String, val color2: String,
    val slideSec: Int, val motion: Boolean, val shuffle: Boolean, val dim: Int,
    val clock: Boolean, val clock24: Boolean, val date: Boolean, val lunar: Boolean, val lang: String,
    val weather: Boolean, val place: String, val lat: Double, val lon: Double,
    val notices: List<Notice>, val noticeSec: Int,
    val qr: String, val qrLabel: String, val qrLink: String, val ssid: String, val wifiPass: String,
    val widgets: List<String>, val boxes: List<Box>, val wvSrc: String, val wvFile: String, val wvLink: String, val wvSound: Boolean, val welcome: String, val quotes: String, val dates: String,
    val world1: String, val world2: String, val world3: String, val world4: String, val ticker: Boolean,
    val font: String, val textColor: String, val clockColor: String, val clockStyle: String, val clockSec: Boolean, val bgStyle: String,
    val occasion: String, val greeting: String, val greetSub: String, val greetCount: Boolean, val effect: String,
    val music: Boolean, val musicVol: Int, val videoSrc: String, val youtube: String, val videoSound: Boolean,
    val homeApps: List<String>, val syncUrl: String,
    val menuTitle: String, val menu: String, val staff: String, val rooms: String, val rates: String,
    val bank: String, val bankAcc: String, val bankName: String, val bankNote: String, val bankSum: String,
    val schedule: List<Rule>, val autoOcc: Boolean,
) {
    /** Chữ phụ (khẩu hiệu, ngày âm…): nhạt hơn chữ chính một chút. Màu ARGB. */
    fun softColor(): Int {
        val v = textColor.substring(1).toInt(16)
        if (v == 0xFFFFFF) return 0xFFE2E8F0.toInt()
        return 0xFF000000.toInt() or ((v shr 16 and 255) * 9 / 10 shl 16) or ((v shr 8 and 255) * 9 / 10 shl 8) or ((v and 255) * 9 / 10)
    }

    /** Video YouTube đang dùng cho bố cục video; null = phát tệp trên TV. */
    fun youtubeId(): String? = if (layout == "video" && videoSrc == "youtube") Occasion.youtubeId(youtube) else null

    /** Widget Video đang hiện trên màn hình. */
    fun widgetVideo() = "video" in widgets && Widgets.active(this) && layout != "menu"

    /** Tệp cho widget Video: tệp đã chọn, không còn thì video đầu tiên. */
    fun widgetFile(files: List<java.io.File>): java.io.File? =
        files.find { it.name == wvFile } ?: files.find { Store.kind(it.name) == "video" }

    /** Ảnh / video làm nền: bỏ video đã chọn riêng cho widget. */
    fun backFiles(files: List<java.io.File>) =
        if (widgetVideo() && wvSrc == "file" && wvFile.isNotEmpty()) files.filter { it.name != wvFile } else files

    /** Nội dung mã QR trên màn hình chờ; null = không hiện. */
    fun qrContent(): String? = when (qr) {
        "link" -> qrLink.ifBlank { null }
        // đã có widget Wi-Fi thì không hiện trùng ở góc
        "wifi" -> if (layout != "float" && layout != "video" && "wifi" in widgets) null else wifiContent()
        else -> null
    }

    fun wifiContent(): String? = if (ssid.isBlank()) null
    else if (wifiPass.isEmpty()) "WIFI:T:nopass;S:${esc(ssid)};;"
    else "WIFI:T:WPA;S:${esc(ssid)};P:${esc(wifiPass)};;"

    private fun esc(v: String) = v.replace(Regex("([\\\\;,:\"])"), "\\\\$1")

    fun toJson(): JSONObject = JSONObject()
        .put("company", company).put("slogan", slogan)
        .put("nameSize", nameSize).put("nameOwn", nameOwn).put("nameFont", nameFont).put("nameColor", nameColor)
        .put("sloganSize", sloganSize).put("sloganOwn", sloganOwn).put("sloganFont", sloganFont).put("sloganColor", sloganColor)
        .put("nameBold", nameBold).put("nameItalic", nameItalic).put("sloganBold", sloganBold).put("sloganItalic", sloganItalic)
        .apply {
            for ((k, s) in listOf("clock" to clockText, "date" to dateText, "lunar" to lunarText))
                put(k + "Size", s.size).put(k + "Font", s.font).put(k + "Bold", s.bold).put(k + "Italic", s.italic)
        }
        .put("accent", accent).put("layout", layout)
        .put("logoSize", logoSize).put("logoRound", logoRound).put("logoFade", logoFade).put("logoPlate", logoPlate)
        .put("bgMode", bgMode).put("color1", color1).put("color2", color2)
        .put("slideSec", slideSec).put("motion", motion).put("shuffle", shuffle).put("dim", dim)
        .put("clock", clock).put("clock24", clock24).put("date", date).put("lunar", lunar).put("lang", lang)
        .put("weather", weather).put("place", place).put("lat", lat).put("lon", lon)
        .put("notices", JSONArray(notices.map {
            JSONObject().put("text", it.text).put("from", it.from).put("to", it.to).put("days", it.days)
        }))
        .put("noticeSec", noticeSec)
        .put("qr", qr).put("qrLabel", qrLabel).put("qrLink", qrLink).put("ssid", ssid).put("wifiPass", wifiPass)
        .put("widgets", JSONArray(widgets)).put("boxes", Box.json(boxes))
        .put("wvSrc", wvSrc).put("wvFile", wvFile).put("wvLink", wvLink).put("wvSound", wvSound).put("welcome", welcome).put("quotes", quotes).put("dates", dates)
        .put("world1", world1).put("world2", world2).put("world3", world3).put("world4", world4).put("ticker", ticker)
        .put("font", font).put("textColor", textColor).put("clockColor", clockColor)
        .put("clockStyle", clockStyle).put("clockSec", clockSec).put("bgStyle", bgStyle)
        .put("occasion", occasion).put("greeting", greeting).put("greetSub", greetSub).put("greetCount", greetCount).put("effect", effect)
        .put("music", music).put("musicVol", musicVol).put("videoSrc", videoSrc).put("youtube", youtube).put("videoSound", videoSound)
        .put("homeApps", JSONArray(homeApps)).put("syncUrl", syncUrl)
        .put("menuTitle", menuTitle).put("menu", menu).put("staff", staff).put("rooms", rooms).put("rates", rates)
        .put("bank", bank).put("bankAcc", bankAcc).put("bankName", bankName).put("bankNote", bankNote).put("bankSum", bankSum)
        .put("schedule", JSONArray(schedule.map { it.toJson() })).put("autoOcc", autoOcc)

    companion object {
        private val HEX = Regex("^#[0-9a-fA-F]{6}$")

        fun from(j: JSONObject): Config {
            fun str(k: String, max: Int, def: String = "") = j.optString(k, def).trim().take(max)
            fun hex(k: String, def: String) = j.optString(k, def).let { if (HEX.matches(it)) it else def }
            fun pick(k: String, vararg v: String) = j.optString(k).let { if (it in v) it else v[0] }
            fun num(k: String, def: Double, lo: Double, hi: Double) =
                j.optDouble(k, def).let { if (it.isNaN()) def else it.coerceIn(lo, hi) }

            fun style(k: String, bold: Boolean = false) = TextStyle(num(k + "Size", 100.0, 50.0, 200.0).toInt(),
                pick(k + "Font", "", *Decor.FONTS.toTypedArray()), j.optBoolean(k + "Bold", bold), j.optBoolean(k + "Italic", false))

            val notices = ArrayList<Notice>()
            j.optJSONArray("notices")?.let { a ->
                for (i in 0 until minOf(a.length(), 50)) {
                    val o = a.optJSONObject(i) ?: continue
                    val days = o.optString("days").let { if (it == "work" || it == "weekend") it else "all" }
                    notices += Notice(o.optString("text").trim().take(300), o.optString("from").take(5), o.optString("to").take(5), days)
                }
            }
            val wid = ArrayList<String>()
            j.optJSONArray("widgets")?.let { a -> for (i in 0 until minOf(a.length(), 20)) a.optString(i).let { if (it in Widgets.ALL && it !in wid) wid += it } }
            val boxes = ArrayList<Box>()
            j.optJSONArray("boxes")?.let { a ->
                for (i in 0 until minOf(a.length(), 40)) {
                    val o = a.optJSONObject(i) ?: continue
                    val id = o.optString("id")
                    if ((id == "weather" || id == "qr" || id in Widgets.ALL) && boxes.none { it.id == id })
                        boxes += Box(id, o.optInt("x").coerceIn(0, 1919), o.optInt("y").coerceIn(0, 1079), o.optInt("s", 100).coerceIn(40, 250))
                }
            }
            val world = Array(4) { k -> j.optString("world${k + 1}", if (k == 0 && !j.has("world1")) "tokyo" else if (k == 1 && !j.has("world2")) "london" else if (k == 2 && !j.has("world3")) "newyork" else "")
                .let { id -> if (Widgets.CITIES.any { it.id == id }) id else "" } }
            fun text(k: String, max: Int = 3000, def: String = "") = str(k, max, def).replace("\r", "")
            val plan = ArrayList<Rule>()
            j.optJSONArray("schedule")?.let { a ->
                for (i in 0 until minOf(a.length(), 40)) {
                    val o = a.optJSONObject(i) ?: continue
                    val r = Rule(o.optString("show").take(30), o.optString("from").take(5), o.optString("to").take(5),
                        o.optString("days").let { if (it == "work" || it == "weekend") it else "all" }, o.optString("d1").take(10), o.optString("d2").take(10))
                    if (Rule.known(r.show)) plan += r
                }
            }
            val apps = ArrayList<String>()
            j.optJSONArray("homeApps")?.let { a -> for (i in 0 until minOf(a.length(), 200)) apps += a.optString(i).take(200) }
            return Config(
                company = str("company", 80), slogan = str("slogan", 160),
                nameSize = num("nameSize", 100.0, 50.0, 200.0).toInt(), nameOwn = j.optBoolean("nameOwn", false),
                nameFont = pick("nameFont", *Decor.FONTS.toTypedArray()), nameColor = hex("nameColor", "#FFFFFF"),
                sloganSize = num("sloganSize", 100.0, 50.0, 200.0).toInt(), sloganOwn = j.optBoolean("sloganOwn", false),
                sloganFont = pick("sloganFont", *Decor.FONTS.toTypedArray()), sloganColor = hex("sloganColor", "#FFFFFF"),
                nameBold = j.optBoolean("nameBold", false), nameItalic = j.optBoolean("nameItalic", false),
                sloganBold = j.optBoolean("sloganBold", false), sloganItalic = j.optBoolean("sloganItalic", false),
                // ngày dương vốn đã là chữ đậm
                clockText = style("clock"), dateText = style("date", true), lunarText = style("lunar"),
                accent = hex("accent", "#3D9BFF"),
                layout = pick("layout", *Rule.LAYOUTS.toTypedArray()),
                logoSize = num("logoSize", 100.0, 50.0, 200.0).toInt(), logoRound = num("logoRound", 0.0, 0.0, 50.0).toInt(), logoFade = num("logoFade", 0.0, 0.0, 90.0).toInt(), logoPlate = j.optBoolean("logoPlate", false),
                bgMode = pick("bgMode", "gradient", "media"),
                color1 = hex("color1", "#0F172A"), color2 = hex("color2", "#1D4ED8"),
                slideSec = num("slideSec", 12.0, 5.0, 600.0).toInt(),
                motion = j.optBoolean("motion", true), shuffle = j.optBoolean("shuffle", false),
                dim = num("dim", 30.0, 0.0, 80.0).toInt(),
                clock = j.optBoolean("clock", true), clock24 = j.optBoolean("clock24", true),
                date = j.optBoolean("date", true), lunar = j.optBoolean("lunar", true),
                lang = pick("lang", "vi", "en"),
                weather = j.optBoolean("weather", false), place = str("place", 60, "TP. Hồ Chí Minh"),
                lat = num("lat", 10.78, -90.0, 90.0), lon = num("lon", 106.7, -180.0, 180.0),
                notices = notices, noticeSec = num("noticeSec", 10.0, 4.0, 120.0).toInt(),
                qr = pick("qr", "none", "link", "wifi"), qrLabel = str("qrLabel", 60),
                qrLink = str("qrLink", 500), ssid = str("ssid", 64), wifiPass = j.optString("wifiPass").take(64),
                widgets = wid, boxes = boxes,
                wvSrc = pick("wvSrc", "file", "youtube"), wvFile = str("wvFile", 200), wvLink = str("wvLink", 300), wvSound = j.optBoolean("wvSound", false), welcome = str("welcome", 120), quotes = text("quotes"), dates = text("dates"),
                world1 = world[0], world2 = world[1], world3 = world[2], world4 = world[3], ticker = j.optBoolean("ticker", false),
                font = pick("font", *Decor.FONTS.toTypedArray()), textColor = hex("textColor", "#FFFFFF"), clockColor = hex("clockColor", "#FFFFFF"),
                clockStyle = pick("clockStyle", *Decor.CLOCKS.toTypedArray()), clockSec = j.optBoolean("clockSec", false),
                bgStyle = pick("bgStyle", *Decor.BACKS.toTypedArray()),
                occasion = j.optString("occasion").let { id -> if (Occasion.ALL.any { it.id == id }) id else "" },
                greeting = str("greeting", 120), greetSub = str("greetSub", 160), greetCount = j.optBoolean("greetCount", false),
                effect = pick("effect", *Occasion.EFFECTS.toTypedArray()),
                music = j.optBoolean("music", false), musicVol = num("musicVol", 60.0, 0.0, 100.0).toInt(),
                videoSrc = pick("videoSrc", "file", "youtube"), youtube = str("youtube", 300), videoSound = j.optBoolean("videoSound", false),
                homeApps = apps,
                syncUrl = str("syncUrl", 500).let { if (it.startsWith("https://")) it else "" },
                menuTitle = str("menuTitle", 80), menu = text("menu", 8000), staff = text("staff", 20000), rooms = text("rooms", 5000),
                rates = text("rates", 1000, "USD\nEUR\nXAU"),
                bank = str("bank", 6).let { b -> if (Bank.ALL.any { it.first == b }) b else "" },
                bankAcc = str("bankAcc", 40).filter { it in '0'..'9' || it in 'A'..'Z' || it in 'a'..'z' }.take(19), bankName = str("bankName", 60),
                bankNote = str("bankNote", 50), bankSum = str("bankSum", 20).filter { it in '0'..'9' }.trimStart('0').take(12),
                schedule = plan, autoOcc = j.optBoolean("autoOcc", false),
            )
        }
    }
}
