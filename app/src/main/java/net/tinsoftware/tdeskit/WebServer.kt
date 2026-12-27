package net.tinsoftware.tdeskit

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Trang tùy chỉnh trong mạng nội bộ. Chỉ chạy khi app đang mở trên TV (không chạy lúc hiện màn hình chờ), hoặc chạy nền khi người dùng bật "Gia đình";
 * chỉ nhận máy cùng mạng, phải có mã PIN đang hiện trên TV; sai 5 lần thì đổi mã.
 */
object WebServer {
    private const val PORT = 8765
    private const val MAX_MEDIA = 1_000_000_000L
    private val rnd = SecureRandom()
    private var users = 0
    private var front = 0
    private var socket: ServerSocket? = null
    private var app: Context? = null
    private var wrong = 0

    @Volatile
    var pin = newPin()
        private set

    /** Khóa ghép: cấp cho máy đã nhập đúng PIN, giữ qua các lần mở app để PC điều khiển được khi TV đang chiếu tTVKit (không hiện PIN). */
    @Volatile
    private var token = ""

    fun paired(ctx: Context) = ShareActivity.prefs(ctx).getBoolean("paired", false)

    /** Quên mọi điện thoại, máy tính đã ghép: đổi khóa và PIN. */
    @Synchronized
    fun forget(ctx: Context) {
        token = newToken()
        pin = newPin()
        ShareActivity.prefs(ctx).edit().putString("token", token).putBoolean("paired", false).apply()
        Store.status()
    }

    /** Khóa ghép cho máy tính vừa cài app qua ADB – xem [PairReceiver]. */
    @Synchronized
    fun pair(ctx: Context): String {
        load(ctx)
        ShareActivity.prefs(ctx).edit().putBoolean("paired", true).apply()
        return token
    }

    private fun load(ctx: Context) {
        if (token.isNotEmpty()) return
        val p = ShareActivity.prefs(ctx)
        token = p.getString("token", null) ?: newToken().also { p.edit().putString("token", it).apply() }
    }

    /** Mã nhận diện suy ra từ khóa ghép: máy đã ghép tính ra được nên tìm lại đúng TV khi TV đổi địa chỉ; máy khác không đoán ra khóa. */
    fun idOf(token: String) = Crypt.hex(java.security.MessageDigest.getInstance("SHA-256").digest("tdk-tv-id:$token".toByteArray())).take(16)

    private fun newPin() = String.format(java.util.Locale.US, "%06d", rnd.nextInt(1_000_000))
    private fun newToken() = ByteArray(24).also(rnd::nextBytes).joinToString("") { "%02x".format(it) }

    @Synchronized
    fun acquire(ctx: Context, screen: Boolean = true) {
        if (screen) front++
        app = ctx
        load(ctx)
        if (users++ > 0) return
        val s = runCatching { ServerSocket(PORT) }.getOrElse { runCatching { ServerSocket(0) }.getOrNull() } ?: return
        socket = s
        val pool = ThreadPoolExecutor(0, 48, 20, TimeUnit.SECONDS, SynchronousQueue())
        Thread({
            while (!s.isClosed) {
                val c = runCatching { s.accept() }.getOrNull() ?: continue
                runCatching { pool.execute { c.use(::serve) } }.onFailure { runCatching { c.close() } }
            }
            pool.shutdown()
        }, "tdk-web").apply { isDaemon = true }.start()
    }

    @Synchronized
    fun release(screen: Boolean = true) {
        if (screen) front--
        if (--users > 0) return
        users = 0
        runCatching { socket?.close() }
        socket = null
    }

    /** App đang mở trên màn hình. */
    val active @Synchronized get() = front > 0

    private var urlNow: String? = null
    private var urlAt = 0L

    /** Hỏi địa chỉ mạng tốn vài ms, mà màn hình vòng quay hỏi ở mọi khung hình: nhớ 3 giây. */
    fun url(): String? {
        if (socket == null) return null
        val now = System.nanoTime() / 1_000_000
        if (urlNow == null || now - urlAt > 3000) { urlNow = findUrl(); urlAt = now }
        return urlNow
    }

    private fun findUrl(): String? {
        val port = socket?.localPort ?: return null
        val ip = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .sortedBy { if (it.name.startsWith("eth")) 0 else if (it.name.startsWith("wlan")) 1 else 2 }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
        }.getOrNull() ?: return null
        return "http://${ip.hostAddress}:$port"
    }

    private fun local(a: InetAddress) = a.isSiteLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress

    private class Req(val method: String, val path: String, val query: Map<String, String>, val head: Map<String, String>, val body: InputStream, val len: Long) {
        fun drain() {
            val b = ByteArray(65536)
            while (body.read(b) >= 0) Unit
        }

        fun json(): JSONObject {
            if (len > 1_000_000) throw Http(413, "too large")
            return JSONObject(body.readBytes().toString(Charsets.UTF_8))
        }
    }

    class Http(val code: Int, msg: String) : Exception(msg)

    /** Chỉ đọc đúng Content-Length byte. */
    private class Limited(private val i: InputStream, private var left: Long) : InputStream() {
        override fun read(): Int = if (left <= 0) -1 else i.read().also { if (it >= 0) left-- else throw java.io.EOFException() }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (left <= 0) return -1
            val n = i.read(b, off, minOf(len.toLong(), left).toInt())
            if (n < 0) throw java.io.EOFException()   // mất mạng giữa chừng: báo lỗi, không lưu tệp cụt
            left -= n
            return n
        }
    }

    private fun serve(s: Socket) {
        s.soTimeout = 30_000
        val out = s.getOutputStream()
        var req: Req? = null
        try {
            if (!local(s.inetAddress)) return
            req = parse(BufferedInputStream(s.getInputStream(), 65536)) ?: return
            route(req, s.inetAddress, out)
        } catch (e: Http) {
            // đọc hết phần đang gửi rồi mới trả lời, nếu không trình duyệt chỉ thấy "mất kết nối"
            runCatching { req?.drain() }
            runCatching { send(out, e.code, JSONObject().put("error", e.message)) }
        } catch (e: java.io.IOException) {
            Log.i("tTVKit", "web: $e")
        } catch (e: OutOfMemoryError) {
            Log.w("tTVKit", "web: $e")
            runCatching { send(out, 507, JSONObject().put("error", "memory")) }
        } catch (e: Exception) {
            Log.w("tTVKit", "web", e)
            runCatching { send(out, 400, JSONObject().put("error", e.message ?: "$e")) }
        }
    }

    private fun parse(i: InputStream): Req? {
        val sb = StringBuilder()
        while (!sb.endsWith("\r\n\r\n")) {
            val b = i.read()
            if (b < 0) return null
            sb.append(b.toChar())
            if (sb.length > 32_000) throw Http(431, "header")
        }
        val lines = sb.trim().split("\r\n")
        val first = lines[0].split(' ')
        if (first.size < 2) throw Http(400, "request")
        val head = lines.drop(1).associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        val q = first[1].substringAfter('?', "").split('&').filter { it.isNotEmpty() }
            .associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }
        val len = head["content-length"]?.toLongOrNull() ?: 0
        return Req(first[0], URLDecoder.decode(first[1].substringBefore('?'), "UTF-8"), q, head, Limited(i, len), len)
    }

    private fun send(out: OutputStream, code: Int, j: Any) = send(out, code, "application/json; charset=utf-8", j.toString().toByteArray())

    private fun send(out: OutputStream, code: Int, type: String, b: ByteArray) {
        header(out, code, type, b.size.toLong())
        out.write(b)
        out.flush()
    }

    private fun header(out: OutputStream, code: Int, type: String, len: Long, extra: String = "") {
        val l = if (len >= 0) "Content-Length: $len\r\n" else ""
        out.write(("HTTP/1.1 $code X\r\nContent-Type: $type\r\n${l}Connection: close\r\nCache-Control: no-store\r\n" +
            "X-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\nX-Frame-Options: DENY\r\n$extra\r\n").toByteArray())
    }

    private fun file(out: OutputStream, f: File, type: String) {
        if (!f.exists()) throw Http(404, "not found")
        header(out, 200, type, f.length())
        f.inputStream().use { it.copyTo(out) }
        out.flush()
    }

    @Synchronized
    private fun login(p: String): String {
        if (p == pin) {
            wrong = 0
            app?.let { ShareActivity.prefs(it).edit().putBoolean("paired", true).apply() }
            return token
        }
        if (++wrong >= 5) {
            wrong = 0
            pin = newPin()
            Store.status()
        }
        throw Http(403, "pin")
    }

    private fun route(r: Req, from: InetAddress, out: OutputStream) {
        val ctx = app ?: return
        val ok = JSONObject().put("ok", true)
        when (r.path) {
            "/" -> return send(out, 200, "text/html; charset=utf-8", ctx.assets.open("web.html").readBytes())
            "/font/head.ttf" -> return send(out, 200, "font/ttf", ctx.assets.open("fonts/ChakraPetch-SemiBold.ttf").readBytes())
            "/font/body.ttf" -> return send(out, 200, "font/ttf", ctx.assets.open("fonts/Exo2-Regular.ttf").readBytes())
            // trang cho khách: không cần PIN, chỉ mở khi đã bật nhận và đúng mã trong QR
            "/g" -> return send(out, 200, "text/html; charset=utf-8", ctx.assets.open("guest.html").readBytes())
            "/g/info" -> {
                val c = Store.shown
                val on = Live.open && r.query["k"] == Live.key
                return send(out, 200, JSONObject().put("open", on).put("lang", c.lang).put("accent", c.accent)
                    .put("company", if (on) c.company else "").put("title", if (on) Live.wallTitle else "").put("join", on && Live.join).put("wheel", if (on) Live.title else ""))
            }
            "/g/send", "/g/join" -> return guest(r, from.hostAddress ?: "", out)
            "/api/who" -> return send(out, 200, JSONObject().put("app", "tDesKit-TV").put("version", BuildConfig.VERSION_NAME).put("name", tvName(ctx)).put("id", idOf(token)))
            "/api/login" -> return send(out, 200, JSONObject().put("token", login(r.json().optString("pin"))))
        }
        // Ảnh và tải hồ sơ là thẻ <img> / liên kết nên nhận mã qua ?t=, chỉ với GET.
        val t = r.head["x-token"] ?: if (r.method == "GET") r.query["t"] else null
        if (t == null || !java.security.MessageDigest.isEqual(t.toByteArray(), token.toByteArray())) throw Http(401, "auth")

        when (r.method + " " + r.path) {
            "GET /api/state" -> send(out, 200, JSONObject()
                .put("config", Store.config.toJson())
                .put("logo", Store.logo.exists())
                .put("media", JSONArray(Store.mediaFiles().map {
                    JSONObject().put("name", it.name).put("kind", Store.kind(it.name)).put("size", it.length())
                }))
                .put("widgets", JSONArray(Widgets.ALL))
                .put("cities", JSONArray(Widgets.CITIES.map { JSONObject().put("id", it.id).put("vi", it.vi).put("en", it.en) }))
                .put("presets", JSONArray(Preset.ALL.map { JSONObject().put("id", it.id).put("vi", it.vi).put("en", it.en).put("set", it.toJson()) }))
                .put("fonts", JSONArray(Decor.FONTS)).put("clocks", JSONArray(Decor.CLOCKS)).put("backs", JSONArray(Decor.BACKS))
                .put("themes", JSONArray(Decor.THEMES.map { JSONObject().put("vi", it.vi).put("en", it.en).put("set", JSONObject()
                    .put("accent", it.accent).put("color1", it.color1).put("color2", it.color2).put("textColor", it.text).put("clockColor", it.clock)) }))
                .put("occasions", JSONArray(Occasion.ALL.map { JSONObject().put("id", it.id).put("vi", it.vi).put("en", it.en) }))
                .put("effects", JSONArray(Occasion.EFFECTS))
                .put("songs", JSONArray(Store.songs().map { JSONObject().put("name", it.name).put("size", it.length()) }))
                .put("banks", JSONArray(Bank.ALL.map { JSONObject().put("bin", it.first).put("name", it.second) }))
                .put("free", Store.usable())
                .put("apps", JSONArray(Apps.list(ctx).map { JSONObject().put("pkg", it.pkg).put("label", it.label) })))
            // nhắn lên TV: khóa ghép là đủ. Giờ xem TV: thêm khóa của bố mẹ, lấy bằng mã 4 số
            "GET /api/family" -> send(out, 200, Family.state(r.head["x-family"]))
            "GET /api/family/photo" -> file(out, Family.photo(r.query["id"]?.toIntOrNull() ?: 0), "image/jpeg")
            "POST /api/family/msg" -> {
                if (r.len > 12_000_000) throw Http(413, "too large")
                send(out, 200, family { Family.message({ r.query[it] ?: "" }, if (r.len > 0) r.body.readBytes() else ByteArray(0), r.head["x-family"]) })
            }
            "POST /api/family" -> send(out, 200, family { Family.post(r.json(), r.head["x-family"]) })
            "GET /api/live" -> send(out, 200, Live.state())
            "GET /api/live/items" -> send(out, 200, synchronized(Live) { JSONObject().put("items", JSONArray(Live.items)).put("itemsRev", Live.itemsRev) })
            "GET /api/live/photo" -> file(out, Live.photo(r.query["id"]?.toIntOrNull() ?: 0), "image/jpeg")
            "POST /api/live" -> {
                val j = r.json()
                try { Live.act(j) } catch (e: Live.Bad) { throw Http(e.code, e.message ?: "") }
                val op = j.optString("op")
                if (op == "spin" || op == "call" || op == "show" && Live.mode.isNotEmpty()) preview(ctx)
                send(out, 200, Live.state())
            }
            // báo hết món: chỉ sửa thực đơn, không đụng phần khác của hồ sơ
            "POST /api/menu" -> {
                Store.save(Config.from(Store.config.toJson().put("menu", r.json().getString("menu"))))
                send(out, 200, ok)
            }
            "PUT /api/config" -> {
                Store.save(Config.from(r.json()))
                send(out, 200, ok)
            }
            "PUT /api/logo" -> {
                if (r.len > 20_000_000) throw Http(413, "too large")
                upload(r, Store.logo) { f ->
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(f.path, o)
                    if (o.outWidth <= 0) throw Http(415, "image")
                }
                send(out, 200, ok)
            }
            "DELETE /api/logo" -> {
                Store.logo.delete()
                Store.changed()
                send(out, 200, ok)
            }
            "GET /api/logo" -> file(out, Store.logo, "image/png")
            "PUT /api/media" -> {
                val name = Store.safeName(r.query["name"] ?: "") ?: throw Http(415, "type")
                if (r.len > MAX_MEDIA) throw Http(413, "too large")
                upload(r, File(Store.media, name)) {}
                send(out, 200, ok)
            }
            "DELETE /api/media" -> {
                File(Store.media, Store.safeName(r.query["name"] ?: "") ?: throw Http(404, "name")).delete()
                Store.changed()
                send(out, 200, ok)
            }
            "GET /api/media" -> {
                val name = Store.safeName(r.query["name"] ?: "") ?: throw Http(404, "name")
                val ext = name.substringAfterLast('.').lowercase()
                file(out, File(Store.media, name), if (Store.kind(name) == "video") "video/mp4" else "image/" + ext.replace("jpg", "jpeg"))
            }
            "POST /api/occasion" -> {
                Store.occasion(r.json().optString("id"))
                send(out, 200, ok)
            }
            "PUT /api/music" -> {
                val name = Store.safeName(r.query["name"] ?: "", true) ?: throw Http(415, "type")
                if (r.len > 200_000_000) throw Http(413, "too large")
                upload(r, File(Store.music, name)) {}
                send(out, 200, ok)
            }
            "DELETE /api/music" -> {
                File(Store.music, Store.safeName(r.query["name"] ?: "", true) ?: throw Http(404, "name")).delete()
                Store.changed()
                send(out, 200, ok)
            }
            "GET /api/profile" -> {
                header(out, 200, "application/zip", -1, "Content-Disposition: attachment; filename=\"tTVKit-profile.zip\"\r\n")
                Store.export(out)
                out.flush()
            }
            "PUT /api/profile" -> {
                if (r.len > Store.MAX_PROFILE) throw Http(413, "too large")
                try {
                    Store.import(r.body)
                } catch (e: java.net.SocketException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("tTVKit", "profile", e)
                    throw Http(422, "profile")
                }
                r.drain()
                send(out, 200, ok)
            }
            "POST /api/sync" -> send(out, 200, ok.put("updated", Net.sync(ctx, true)))
            "POST /api/preview" -> {
                preview(ctx)
                send(out, 200, ok)
            }
            // cập nhật app
            "GET /api/app" -> send(out, 200, JSONObject()
                .put("name", tvName(ctx))
                .put("version", BuildConfig.VERSION_NAME).put("code", BuildConfig.VERSION_CODE)
                .put("state", Updater.state).put("error", Updater.error).put("percent", Updater.percent))
            "POST /api/update" -> {
                Updater.now(ctx)
                send(out, 200, ok)
            }
            "PUT /api/update" -> {
                if (r.len <= 0 || r.len > Updater.MAX_APK) throw Http(413, "too large")
                if (ctx.cacheDir.usableSpace < r.len * 3) throw Http(507, "disk")
                val tmp = File(ctx.cacheDir, "update-pc.tmp")
                try {
                    tmp.outputStream().use { r.body.copyTo(it, 65536) }
                    Updater.fromPc(ctx, tmp)
                } catch (e: Updater.Fail) {
                    throw Http(422, e.code)
                } finally {
                    tmp.delete()
                }
                send(out, 200, ok)
            }
            // trình chiếu từ PC (tShare)
            "GET /api/share" -> send(out, 200, JSONObject()
                .put("key", Crypt.hex(ShareState.publicKey))
                .put("state", ShareState.state).put("error", ShareState.error))
            "POST /api/share" -> {
                val j = r.json()
                val t = try {
                    ShareState.unseal(Crypt.unhex(j.getString("k")), Crypt.unhex(j.getString("d")))
                } catch (e: Exception) {
                    throw Http(409, "key")   // app TV vừa mở lại nên khóa đã đổi – PC lấy khóa mới rồi gửi lại
                }
                val port = t.optInt("port")
                if (port !in 1..65535 || t.optString("code").length !in 4..64) throw Http(400, "share")
                ShareActivity.open(ctx, ShareTarget(
                    t.optString("host").ifEmpty { from.hostAddress ?: throw Http(400, "host") }, port, t.getString("code"), t.optString("fp")))
                send(out, 200, ok)
            }
            else -> throw Http(404, "not found")
        }
    }

    // ── từ xa ──

    /** Phần tùy chỉnh gọi được từ xa ([Remote], qua kênh đã mã hóa). Không có: đăng nhập, cài app từ tệp, trình chiếu, chép cả hồ sơ. */
    private val REMOTE = setOf("GET /api/state", "GET /api/live", "GET /api/live/items", "GET /api/live/photo", "POST /api/live", "POST /api/menu", "PUT /api/config",
        "PUT /api/logo", "DELETE /api/logo", "GET /api/logo", "PUT /api/media", "DELETE /api/media", "GET /api/media", "POST /api/occasion", "PUT /api/music", "DELETE /api/music",
        "POST /api/sync", "POST /api/preview", "GET /api/app", "POST /api/update")

    fun remotable(call: String) = call in REMOTE

    /** Làm một việc trong [REMOTE] như thể gọi trong nhà; trả mã, JSON (hoặc ảnh thu nhỏ). */
    fun remote(method: String, path: String, query: Map<String, String>, body: InputStream, len: Long): Triple<Int, JSONObject?, ByteArray> {
        val none = ByteArray(0)
        try {
            if (!remotable("$method $path")) throw Http(404, "not found")
            if (method == "GET") when (path) {
                "/api/logo" -> return Triple(200, null, thumb(Store.logo, true))
                "/api/media" -> return Triple(200, null, thumb(File(Store.media, Store.safeName(query["name"] ?: "")?.takeIf { Store.kind(it) == "image" } ?: throw Http(404, "name")), false))
                "/api/live/photo" -> return Triple(200, null, thumb(Live.photo(query["id"]?.toIntOrNull() ?: 0), false))
            }
            val out = java.io.ByteArrayOutputStream()
            route(Req(method, path, query, mapOf("x-token" to token), Limited(body, len), len), InetAddress.getLoopbackAddress(), out)
            val s = out.toString("UTF-8")
            return Triple(200, JSONObject(s.substringAfter("\r\n\r\n")), none)
        } catch (e: Http) {
            return Triple(e.code, JSONObject().put("error", e.message), none)
        } catch (e: OutOfMemoryError) {
            return Triple(507, JSONObject().put("error", "memory"), none)
        } catch (e: Exception) {
            Log.w("tTVKit", "remote", e)
            return Triple(400, JSONObject().put("error", e.message ?: "$e"), none)
        }
    }

    /** Ảnh nhỏ để xem trên điện thoại qua Internet. */
    private fun thumb(f: File, png: Boolean): ByteArray {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0) throw Http(404, "not found")
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / s > 900) s *= 2
        val b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: throw Http(404, "not found")
        return java.io.ByteArrayOutputStream().also {
            b.compress(if (png) android.graphics.Bitmap.CompressFormat.PNG else android.graphics.Bitmap.CompressFormat.JPEG, 80, it)
            b.recycle()
        }.toByteArray().also { if (it.size > 900_000) throw Http(413, "too large") }
    }

    private inline fun <T> family(f: () -> T): T = try { f() } catch (e: Family.Bad) { throw Http(e.code, e.message ?: "") }

    private fun preview(ctx: Context) = ctx.startActivity(Intent(ctx, PreviewActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))

    private val photos = java.util.concurrent.Semaphore(2)

    /** Lời chúc (ảnh nằm trong thân yêu cầu, có thể trống) hoặc tên vào vòng quay. */
    private fun guest(r: Req, ip: String, out: OutputStream) {
        if (r.method != "POST") throw Http(405, "method")
        if (r.len > 6_000_000) throw Http(413, "too large")
        val k = r.query["k"] ?: ""
        val name = r.query["name"] ?: ""
        try {
            if (r.path == "/g/join") Live.join(k, ip, name)
            else {
                // đọc xong ảnh trước, không giữ khóa của Live trong lúc chờ mạng
                if (!Live.knows(k)) throw Http(403, "closed")
                // mỗi lúc chỉ nhận vài ảnh, TV ít bộ nhớ
                if (r.len > 0 && !photos.tryAcquire(20, TimeUnit.SECONDS)) throw Http(429, "slow")
                try {
                    val b = if (r.len > 0) r.body.readBytes() else null
                    Live.send(k, ip, name, r.query["text"] ?: "") { f -> b != null && picture(b, f) }
                } finally {
                    if (r.len > 0) photos.release()
                }
            }
        } catch (e: Live.Bad) {
            throw Http(e.code, e.message ?: "")
        }
        send(out, 200, JSONObject().put("ok", true).put("auto", Live.auto))
    }

    /** Vẽ lại ảnh khách gửi thành JPEG mới: bỏ mọi thứ không phải điểm ảnh (vị trí chụp, dữ liệu lạ). */
    fun picture(b: ByteArray, to: File): Boolean {
        if (Store.usable() < Store.MIN_FREE) throw Http(507, "disk")
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        if (o.outWidth !in 1..6000 || o.outHeight !in 1..6000) throw Http(415, "image")
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / s > 1600) s *= 2
        val bmp = BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = s }) ?: throw Http(415, "image")
        to.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }
        bmp.recycle()
        return true
    }

    /** Tên người dùng đặt cho TV, để tDesKit liệt kê các TV đã ghép. */
    fun tvName(ctx: Context) = (runCatching { android.provider.Settings.Global.getString(ctx.contentResolver, "device_name") }.getOrNull()
        ?: listOf(android.os.Build.MANUFACTURER, android.os.Build.MODEL).joinToString(" ")).trim().take(60)

    private fun upload(r: Req, to: File, check: (File) -> Unit) {
        if (r.len <= 0) throw Http(411, "empty")
        if (Store.usable() - r.len < Store.MIN_FREE) throw Http(507, "disk")
        val tmp = Store.tmpFile()
        try {
            tmp.outputStream().use { r.body.copyTo(it, 65536) }
            check(tmp)
            Store.move(tmp, to)
        } finally {
            tmp.delete()
        }
        Store.changed()
    }
}
