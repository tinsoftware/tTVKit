package net.tinsoftware.tdeskit

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

/** Việc nền: tải thời tiết và đồng bộ hồ sơ. Mỗi lần gọi tự bỏ qua nếu chưa tới hạn. */
object Net {
    data class Weather(val temp: Int, val symbol: String, val key: String, val at: Long)

    private val pool = Executors.newSingleThreadExecutor { r -> Thread(r, "tTVKit-net").apply { isDaemon = true } }

    @Volatile
    var weather: Weather? = null
        private set
    private var weatherTry = 0L
    private var syncTry = 0L

    fun tick(ctx: Context) {
        val app = ctx.applicationContext
        Updater.tick(app)
        val c = Store.config
        if (c.weather) pool.execute { runCatching { loadWeather(c) }.onFailure { Log.w("tTVKit", "weather: $it") } }
        if (c.syncUrl.isNotEmpty()) pool.execute { runCatching { sync(app, false) }.onFailure { Log.w("tTVKit", "sync: $it") } }
    }

    fun weatherFor(c: Config) = weather?.takeIf { it.key == key(c) && System.currentTimeMillis() - it.at < 3 * HOUR }

    private fun key(c: Config) = String.format(Locale.US, "lat=%.2f&lon=%.2f", c.lat, c.lon)

    /** MET Norway (api.met.no) – miễn phí, CC BY 4.0, cho phép dùng thương mại, bắt buộc có User-Agent. */
    private fun loadWeather(c: Config) {
        val now = System.currentTimeMillis()
        val k = key(c)
        if (weather?.key == k && now - weather!!.at < 40 * MIN) return
        if (now - weatherTry < 15_000 || (weather?.key == k && now - weatherTry < 10 * MIN)) return
        weatherTry = now
        val con = URL("https://api.met.no/weatherapi/locationforecast/2.0/compact?$k").openConnection() as HttpURLConnection
        con.connectTimeout = 15_000
        con.readTimeout = 15_000
        con.setRequestProperty("User-Agent", "tDesKit-TV/${BuildConfig.VERSION_NAME} https://tinsoftware.net")
        try {
            val body = con.inputStream.bufferedReader().use { it.readText() }
            weather = parseWeather(body, k, now)
            Store.changed()
        } finally {
            con.disconnect()
        }
    }

    fun parseWeather(body: String, key: String, now: Long): Weather {
        val d = JSONObject(body).getJSONObject("properties").getJSONArray("timeseries").getJSONObject(0).getJSONObject("data")
        val t = d.getJSONObject("instant").getJSONObject("details").getDouble("air_temperature")
        val n = d.optJSONObject("next_1_hours") ?: d.optJSONObject("next_6_hours")
        return Weather(Math.round(t).toInt(), n?.optJSONObject("summary")?.optString("symbol_code") ?: "", key, now)
    }

    /** Tải hồ sơ .zip từ địa chỉ https khi nó đổi (ETag / Last-Modified). Trả về true nếu đã nhập bản mới. */
    @Synchronized
    fun sync(ctx: Context, force: Boolean): Boolean {
        val now = System.currentTimeMillis()
        if (!force && now - syncTry < 30 * MIN) return false
        syncTry = now
        val url = Store.config.syncUrl
        require(url.startsWith("https://")) { "https" }
        val prefs = ctx.getSharedPreferences("sync", 0)
        val con = URL(url).openConnection() as HttpURLConnection
        con.connectTimeout = 15_000
        con.readTimeout = 60_000
        val same = prefs.getString("url", "") == url
        if (same && !force) {
            prefs.getString("etag", null)?.let { con.setRequestProperty("If-None-Match", it) }
            prefs.getString("mod", null)?.let { con.setRequestProperty("If-Modified-Since", it) }
        }
        try {
            if (con.responseCode == 304) return false
            check(con.responseCode == 200) { "HTTP ${con.responseCode}" }
            val etag = con.getHeaderField("ETag")
            val mod = con.getHeaderField("Last-Modified")
            // máy chủ bỏ qua điều kiện nhưng nhãn không đổi → không tải lại
            if (same && !force && etag != null && etag == prefs.getString("etag", null)) return false
            Store.import(con.inputStream)
            prefs.edit().putString("url", url).putString("etag", etag).putString("mod", mod).apply()
            return true
        } finally {
            con.disconnect()
        }
    }

    private const val MIN = 60_000L
    private const val HOUR = 60 * MIN
}
