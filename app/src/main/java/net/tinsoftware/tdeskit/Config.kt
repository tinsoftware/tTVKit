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

data class Config(
    val company: String, val slogan: String, val accent: String,
    val layout: String,
    val bgMode: String, val color1: String, val color2: String,
    val slideSec: Int, val motion: Boolean, val shuffle: Boolean, val dim: Int,
    val clock: Boolean, val clock24: Boolean, val date: Boolean, val lunar: Boolean, val lang: String,
    val weather: Boolean, val place: String, val lat: Double, val lon: Double,
    val notices: List<Notice>, val noticeSec: Int,
    val qr: String, val qrLabel: String, val qrLink: String, val ssid: String, val wifiPass: String,
    val homeApps: List<String>, val syncUrl: String,
) {
    /** Nội dung mã QR trên màn hình chờ; null = không hiện. */
    fun qrContent(): String? = when (qr) {
        "link" -> qrLink.ifBlank { null }
        "wifi" -> if (ssid.isBlank()) null
        else if (wifiPass.isEmpty()) "WIFI:T:nopass;S:${esc(ssid)};;"
        else "WIFI:T:WPA;S:${esc(ssid)};P:${esc(wifiPass)};;"
        else -> null
    }

    private fun esc(v: String) = v.replace(Regex("([\\\\;,:\"])"), "\\\\$1")

    fun toJson(): JSONObject = JSONObject()
        .put("company", company).put("slogan", slogan).put("accent", accent).put("layout", layout)
        .put("bgMode", bgMode).put("color1", color1).put("color2", color2)
        .put("slideSec", slideSec).put("motion", motion).put("shuffle", shuffle).put("dim", dim)
        .put("clock", clock).put("clock24", clock24).put("date", date).put("lunar", lunar).put("lang", lang)
        .put("weather", weather).put("place", place).put("lat", lat).put("lon", lon)
        .put("notices", JSONArray(notices.map {
            JSONObject().put("text", it.text).put("from", it.from).put("to", it.to).put("days", it.days)
        }))
        .put("noticeSec", noticeSec)
        .put("qr", qr).put("qrLabel", qrLabel).put("qrLink", qrLink).put("ssid", ssid).put("wifiPass", wifiPass)
        .put("homeApps", JSONArray(homeApps)).put("syncUrl", syncUrl)

    companion object {
        private val HEX = Regex("^#[0-9a-fA-F]{6}$")

        fun from(j: JSONObject): Config {
            fun str(k: String, max: Int, def: String = "") = j.optString(k, def).trim().take(max)
            fun hex(k: String, def: String) = j.optString(k, def).let { if (HEX.matches(it)) it else def }
            fun pick(k: String, vararg v: String) = j.optString(k).let { if (it in v) it else v[0] }
            fun num(k: String, def: Double, lo: Double, hi: Double) =
                j.optDouble(k, def).let { if (it.isNaN()) def else it.coerceIn(lo, hi) }

            val notices = ArrayList<Notice>()
            j.optJSONArray("notices")?.let { a ->
                for (i in 0 until minOf(a.length(), 50)) {
                    val o = a.optJSONObject(i) ?: continue
                    val days = o.optString("days").let { if (it == "work" || it == "weekend") it else "all" }
                    notices += Notice(o.optString("text").trim().take(300), o.optString("from").take(5), o.optString("to").take(5), days)
                }
            }
            val apps = ArrayList<String>()
            j.optJSONArray("homeApps")?.let { a -> for (i in 0 until minOf(a.length(), 200)) apps += a.optString(i).take(200) }
            return Config(
                company = str("company", 80), slogan = str("slogan", 160), accent = hex("accent", "#3D9BFF"),
                layout = pick("layout", "corner", "center", "float"),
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
                homeApps = apps,
                syncUrl = str("syncUrl", 500).let { if (it.startsWith("https://")) it else "" },
            )
        }
    }
}
