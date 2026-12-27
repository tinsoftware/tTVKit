package net.tinsoftware.tdeskit

import android.content.Context
import android.os.SystemClock
import android.util.Log
import org.bouncycastle.util.encoders.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * "Gia đình" từ xa: điện thoại của bố mẹ mở trang tdeskit.tinsoftware.net/tv, nói chuyện với TV qua máy chủ chuyển tiếp. Tắt sẵn.
 * Nội dung mã hóa đầu cuối (web/public/tv/crypt.js kho tDesKit – đổi một bên thì đổi cả hai), máy chủ chỉ thấy gói đã mã hóa.
 * Từ xa gọi được phần Gia đình và phần tùy chỉnh TV ([WebServer.remote]); giờ xem và tùy chỉnh đòi mã của bố mẹ nếu đã đặt.
 */
object Remote {
    class Push(val endpoint: String, val p256dh: String, val auth: String, val lang: String)
    class Dev(val id: String, val key: ByteArray, var name: String, var at: Long, var push: Push?)
    private class Pending(val id: String, val key: ByteArray, val till: Long)
    private class Session(val dev: String, val fresh: Boolean, val link: Link)

    const val PAIR_MS = 600_000L
    private const val MAX_DEVS = 12
    private const val MAX_PHOTO = 900_000L
    /** Tệp lớn nhất gửi từ xa, chia khúc: video dài thì chép ở trong nhà. */
    const val MAX_FILE = 40_000_000L
    private lateinit var app: Context
    private lateinit var file: File
    private val devs = ArrayList<Dev>()
    private val pending = ArrayList<Pending>()
    private val sessions = HashMap<String, Session>()
    private var secret = ByteArray(0)
    private var vapid = ""
    private val out = Executors.newSingleThreadExecutor { r -> Thread(r, "tdk-push").apply { isDaemon = true } }
    private val work = Executors.newSingleThreadExecutor { r -> Thread(r, "tdk-setup").apply { isDaemon = true } }
    @Volatile var on = false; private set
    /** Đang nối được với máy chủ. */
    @Volatile var online = false; private set
    @Volatile private var sock: Ws? = null
    private var thread: Thread? = null
    @Volatile private var eventAt = 0L

    private val site get() = BuildConfig.RELAY_URL

    fun init(ctx: Context, dir: File) {
        app = ctx
        file = File(dir, "remote.json")
        val j = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return
        on = j.optBoolean("on")
        secret = Crypt.unhex(j.optString("secret"))
        vapid = j.optString("vapid")
        val a = j.optJSONArray("devs") ?: JSONArray()
        for (i in 0 until a.length()) a.getJSONObject(i).let { d ->
            devs += Dev(d.getString("id"), Crypt.unhex(d.getString("key")), d.optString("name"), d.optLong("at"),
                d.optJSONObject("push")?.let { Push(it.getString("endpoint"), it.getString("p256dh"), it.getString("auth"), it.optString("lang")) })
        }
    }

    private fun save() {
        val j = JSONObject().put("on", on).put("secret", Crypt.hex(secret)).put("vapid", vapid).put("devs", JSONArray(devs.map { d ->
            JSONObject().put("id", d.id).put("key", Crypt.hex(d.key)).put("name", d.name).put("at", d.at).apply {
                d.push?.let { put("push", JSONObject().put("endpoint", it.endpoint).put("p256dh", it.p256dh).put("auth", it.auth).put("lang", it.lang)) }
            }
        }))
        runCatching {
            val t = File(file.path + ".tmp")
            t.writeText(j.toString())
            Store.move(t, file)
        }.onFailure { Log.w("tDesKit", "remote: $it") }
    }

    @Synchronized
    fun set(v: Boolean) {
        if (v && secret.isEmpty()) { secret = Crypt.random(32); vapid = WebPush.newKey() }
        on = v
        if (!v) pending.clear()
        save()
        if (v) start() else stop()
    }

    // ── thiết bị ──

    private fun room() = Crypt.sha256("tdk tv room".toByteArray(), secret).copyOf(16)

    /** Liên kết ghép dùng một lần trong 10 phút; khoá nằm sau dấu # nên trình duyệt không gửi lên máy chủ. */
    @Synchronized
    fun invite(): String {
        if (!on) throw Family.Bad(409, "remoteoff")
        clearOld()
        if (devs.size >= MAX_DEVS) throw Family.Bad(409, "devs")
        while (pending.size >= 5) pending.removeAt(0)
        val id = Crypt.random(8)
        val key = Crypt.random(32)
        pending += Pending(b64(id), key, SystemClock.elapsedRealtime() + PAIR_MS)
        return "$site/tv/#1.${b64(room())}.${b64(id)}.${b64(key)}.${URLEncoder.encode(name(), "UTF-8").replace("+", "%20")}"
    }

    private fun clearOld() { val now = SystemClock.elapsedRealtime(); pending.removeAll { it.till < now } }

    @Synchronized
    fun waiting(link: String): Boolean { clearOld(); return pending.any { link.contains("." + it.id + ".") } }

    @Synchronized
    fun list(): List<Dev> = devs.toList()

    @Synchronized
    fun forget(id: String) {
        if (devs.removeAll { it.id == id }) save()
        sessions.filterValues { it.dev == id }.keys.forEach { s -> sessions.remove(s); sock?.text("""{"t":"bye","s":"$s"}""") }
        Store.status()
    }

    @Synchronized
    fun setPush(id: String, j: JSONObject) {
        val d = devs.find { it.id == id } ?: throw Family.Bad(403, "dev")
        val p = Push(j.optString("endpoint"), j.optString("p256dh"), j.optString("auth"), j.optString("lang"))
        if (!WebPush.allowed(p.endpoint) || unb64(p.p256dh).size != 65 || unb64(p.auth).size != 16) throw Family.Bad(400, "push")
        d.push = p
        save()
    }

    @Synchronized
    fun state(dev: String?): JSONObject = JSONObject().put("on", on).put("online", online).put("setup", true).put("vapid", if (vapid.isEmpty()) "" else WebPush.publicOf(vapid))
        .put("devs", JSONArray(devs.map { JSONObject().put("id", it.id).put("name", it.name).put("at", it.at).put("me", it.id == dev).put("push", it.push != null) }))

    private fun name() = WebServer.tvName(app)

    // ── báo cho điện thoại ──

    /** Có gì đổi trên TV: nhắc các trang đang mở tải lại. Gộp các thay đổi dồn dập. */
    fun changed() {
        if (!on || !online) return
        val now = SystemClock.elapsedRealtime()
        if (now < eventAt) return
        eventAt = now + 400
        out.execute {
            Thread.sleep(400)
            synchronized(this) { sessions.filterValues { !it.fresh }.forEach { (s, x) -> runCatching { sock?.binary(Crypt.unhex(s) + x.link.seal(Link.pack(JSONObject().put("e", 1)))) } } }
        }
    }

    /** Con xin xem thêm: gửi thông báo tới điện thoại đã bật nhận, kể cả khi trang đang đóng. */
    fun asked(text: String, min: Int) {
        if (!on) return
        val r = Crypt.hex(room())
        for (d in list()) d.push?.let { p ->
            val vi = p.lang != "en"
            val body = if (text.isEmpty()) (if (vi) "Con xin xem thêm $min phút" else "Your child asks for $min more minutes")
            else if (vi) "Con nhận việc: $text (+$min phút)" else "Your child offers a chore: $text (+$min min)"
            out.execute {
                val code = runCatching { WebPush.send(p, vapid, JSONObject().put("t", name()).put("b", body).put("g", "ask-$r").put("r", r).toString().toByteArray()) }
                    .getOrElse { Log.i("tDesKit", "push: $it"); 0 }
                if (code == 404 || code == 410) synchronized(this) { if (d.push === p) { d.push = null; save() } }   // người dùng đã tắt thông báo
                else if (code !in 200..299) Log.i("tDesKit", "push: $code")
            }
        }
    }

    // ── nối máy chủ ──

    /** [FamilyService] gọi khi bắt đầu chạy nền. */
    @Synchronized
    fun start() {
        if (!on || thread?.isAlive == true) return
        thread = Thread(::run, "tdk-remote").apply { isDaemon = true; start() }
    }

    @Synchronized
    fun stop() {
        thread?.interrupt()
        thread = null
        sock?.close()
    }

    private fun run() {
        val me = Thread.currentThread()
        var wait = 2_000L
        while (on && thread === me) {
            val began = SystemClock.elapsedRealtime()
            try {
                val url = site.replaceFirst("http", "ws") + "/relay/tv/host?room=" + Crypt.hex(room())
                val w = Ws(url, mapOf("Authorization" to "Bearer " + Crypt.hex(secret)))
                synchronized(this) { if (thread !== me) { w.close(); return }; sock = w }
                online = true
                Store.status()
                Thread({ while (sock === w) { try { Thread.sleep(25_000); w.text("ping") } catch (e: Exception) { w.close(); break } } }, "tdk-ping").apply { isDaemon = true; start() }
                while (true) {
                    val m = w.read() ?: break
                    if (m.text) control(JSONObject(String(m.data)).takeIf { it.has("t") }) else data(w, m.data)
                }
            } catch (e: Exception) {
                Log.i("tDesKit", "remote: $e")
            } finally {
                synchronized(this) { if (thread === me || thread == null) { sock?.close(); sock = null; sessions.clear(); online = false } }
                Store.status()
            }
            // vừa nối được lâu thì nối lại ngay; hỏng liên tục thì thưa dần, tối đa một phút
            wait = if (SystemClock.elapsedRealtime() - began > 60_000) 2_000 else (wait * 2).coerceAtMost(60_000)
            try { Thread.sleep(wait + (Math.random() * 1000).toLong()) } catch (e: InterruptedException) { return }
        }
    }

    @Synchronized
    private fun control(j: JSONObject?) { if (j?.optString("t") == "out") sessions.remove(j.optString("s")) }

    private fun data(w: Ws, b: ByteArray) {
        if (b.size < 10) return
        val sid = b.copyOf(8)
        val s = Crypt.hex(sid)
        val f = b.copyOfRange(8, b.size)
        fun bye() { synchronized(this) { sessions.remove(s) }; w.text("""{"t":"bye","s":"$s"}""") }
        if (f[0].toInt() == 1) {
            if (f.size != 25) return bye()
            val id = b64(f.copyOfRange(1, 9))
            val reply = synchronized(this) {
                clearOld()
                val d = devs.find { it.id == id }
                val key = d?.key ?: pending.find { it.id == id }?.key ?: return bye()
                val nt = Crypt.random(16)
                sessions[s] = Session(id, d == null, Link.server(key, f.copyOfRange(1, 9), f.copyOfRange(9, 25), nt))
                if (d != null && System.currentTimeMillis() - d.at > 60_000) { d.at = System.currentTimeMillis(); save() }
                Link.proof(key, f.copyOfRange(1, 9), f.copyOfRange(9, 25), nt)
            }
            return w.binary(sid + reply)
        }
        val x = synchronized(this) { sessions[s] } ?: return bye()
        val (j, blob) = try { Link.unpack(x.link.open(f)) } catch (e: Exception) { return bye() }   // gói hỏng hoặc phát lại
        val i = j.optInt("i")
        var extra = ByteArray(0)
        val r = JSONObject().put("i", i)
        try {
            if (x.fresh) {
                if (j.optString("m") != "PAIR") return bye()
                r.put("b", pair(x.dev, j.optString("name")))
            } else if (synchronized(this) { devs.none { it.id == x.dev } }) return bye()
            else when (j.optString("m") + " " + j.optString("p")) {
                "GET /api/family" -> r.put("b", Family.state(j.optString("k"), x.dev))
                "GET /api/family/photo" -> {
                    val p = Family.photo((j.optJSONObject("q") ?: JSONObject()).optString("id").toIntOrNull() ?: 0)
                    if (p.length() !in 1..MAX_PHOTO) throw Family.Bad(404, "nofound")
                    extra = p.readBytes()
                }
                "POST /api/family/msg" -> {
                    val q = j.optJSONObject("q") ?: JSONObject()
                    r.put("b", Family.message({ k -> q.optString(k) }, blob, j.optString("k"), x.dev))
                }
                "POST /api/family" -> r.put("b", Family.post(j.optJSONObject("b") ?: JSONObject(), j.optString("k"), x.dev))
                "BYE " -> forget(x.dev)
                else -> {
                    val call = j.optString("m") + " " + j.optString("p")
                    if (!WebServer.remotable(call)) throw Family.Bad(404, "nofound")
                    if (!Family.knows(j.optString("k"))) throw Family.Bad(403, "family")
                    // có việc phải chờ mạng (đồng bộ) hoặc ghi tệp: làm ở luồng riêng, lần lượt, để kênh vẫn nhận tin khác
                    work.execute { reply(w, sid, s, x, r) { setup(x, j, blob, r) } }
                    return
                }
            }
            r.put("s", 200)
        } catch (e: Family.Bad) {
            r.put("s", e.code).put("b", JSONObject().put("error", e.message))
        } catch (e: Exception) {
            Log.w("tDesKit", "remote", e)
            r.put("s", 500).put("b", JSONObject().put("error", "error"))
        }
        reply(w, sid, s, x, r) { extra }
    }

    private fun reply(w: Ws, sid: ByteArray, s: String, x: Session, r: JSONObject, f: () -> ByteArray) {
        val b = runCatching(f).getOrElse {
            Log.w("tDesKit", "remote", it)
            r.put("s", 500).put("b", JSONObject().put("error", "error"))
            ByteArray(0)
        }
        // mất kết nối trong lúc làm: điện thoại tự nối lại và hỏi lại
        runCatching { synchronized(this) { if (sessions[s] === x) w.binary(sid + x.link.seal(Link.pack(r, b))) } }
    }

    /** Tùy chỉnh TV. Tệp lớn gửi từng khúc: q.o = vị trí, q.n = cỡ cả tệp; đủ rồi mới làm. */
    private fun setup(x: Session, j: JSONObject, blob: ByteArray, r: JSONObject): ByteArray {
        val m = j.optString("m")
        val p = j.optString("p")
        val o = j.optJSONObject("q") ?: JSONObject()
        val q = o.keys().asSequence().associateWith { o.optString(it) }
        fun done(t: Triple<Int, JSONObject?, ByteArray>): ByteArray { r.put("s", t.first); t.second?.let { r.put("b", it) }; return t.third }
        val n = q["n"]?.toLongOrNull()
        if (m != "PUT" || n == null) {
            val b = j.optJSONObject("b")?.toString()?.toByteArray() ?: blob
            return done(WebServer.remote(m, p, q, b.inputStream(), b.size.toLong()))
        }
        val at = q["o"]?.toLongOrNull() ?: -1
        val f = File(app.cacheDir, "remote-" + Crypt.sha256(x.dev.toByteArray()).copyOf(8).let(Crypt::hex) + ".tmp")
        val bad = when {
            n !in 1..MAX_FILE || at + blob.size > n -> 413 to "too large"
            app.cacheDir.usableSpace < n * 2 + Store.MIN_FREE -> 507 to "disk"
            blob.isEmpty() || at < 0 || at > 0 && f.length() != at -> 409 to "part"
            else -> null
        }
        if (bad != null) { f.delete(); return done(Triple(bad.first, JSONObject().put("error", bad.second), ByteArray(0))) }
        java.io.FileOutputStream(f, at > 0).use { it.write(blob) }
        if (at + blob.size < n) return done(Triple(200, JSONObject().put("ok", true), ByteArray(0)))
        return try { f.inputStream().use { done(WebServer.remote(m, p, q - "o" - "n", it, n)) } } finally { f.delete() }
    }

    /** Mã QR chỉ để làm quen: đổi ngay sang khoá riêng của điện thoại, mã cũ hết dùng được. */
    @Synchronized
    private fun pair(id: String, name: String): JSONObject {
        if (!pending.removeAll { it.id == id }) throw Family.Bad(403, "pair")
        if (devs.size >= MAX_DEVS) throw Family.Bad(409, "devs")
        val d = Dev(b64(Crypt.random(8)), Crypt.random(32), name.filter { !it.isISOControl() }.trim().take(30).ifEmpty { "Web" }, System.currentTimeMillis(), null)
        devs += d
        save()
        Store.status()
        return JSONObject().put("dev", d.id).put("key", b64(d.key)).put("name", name())
    }

    fun b64(b: ByteArray): String = Base64.toBase64String(b).replace('+', '-').replace('/', '_').trimEnd('=')
    fun unb64(s: String): ByteArray = runCatching { Base64.decode(s.replace('-', '+').replace('_', '/').let { it + "=".repeat((4 - it.length % 4) % 4) }) }.getOrDefault(ByteArray(0))
}

/** Kênh mã hóa với một điện thoại: AES-256-GCM, mỗi chiều một khoá, số thứ tự làm nonce. */
class Link(private val send: ByteArray, private val recv: ByteArray) {
    private var ns = 0L
    private var nr = 0L

    private fun aes(mode: Int, key: ByteArray, n: Long) = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, ByteBuffer.allocate(12).putInt(0).putLong(n).array()))
        updateAAD(TAG)
    }

    @Synchronized fun seal(p: ByteArray): ByteArray = TAG + aes(Cipher.ENCRYPT_MODE, send, ns++).doFinal(p)

    @Synchronized fun open(f: ByteArray): ByteArray {
        if (f.size < 17 || f[0] != TAG[0]) throw IOException("frame")
        return aes(Cipher.DECRYPT_MODE, recv, nr++).doFinal(f, 1, f.size - 1)
    }

    companion object {
        private val TAG = byteArrayOf(0x10)
        private fun keys(key: ByteArray, dev: ByteArray, np: ByteArray, nt: ByteArray): Pair<ByteArray, ByteArray> {
            val k = Crypt.hmac(key, "tdk tv keys".toByteArray(), dev, np, nt)
            return Crypt.hmac(k, "c2s".toByteArray()) to Crypt.hmac(k, "s2c".toByteArray())
        }

        fun server(key: ByteArray, dev: ByteArray, np: ByteArray, nt: ByteArray) = keys(key, dev, np, nt).let { Link(it.second, it.first) }
        fun client(key: ByteArray, dev: ByteArray, np: ByteArray, nt: ByteArray) = keys(key, dev, np, nt).let { Link(it.first, it.second) }
        fun proof(key: ByteArray, dev: ByteArray, np: ByteArray, nt: ByteArray) = byteArrayOf(2) + nt + Crypt.hmac(key, "tdk tv srv".toByteArray(), dev, np, nt)

        fun pack(j: JSONObject, blob: ByteArray = ByteArray(0)): ByteArray = j.toString().toByteArray().let { ByteBuffer.allocate(4 + it.size + blob.size).putInt(it.size).put(it).put(blob).array() }
        fun unpack(b: ByteArray): Pair<JSONObject, ByteArray> {
            val n = ByteBuffer.wrap(b).int
            if (n !in 2..b.size - 4) throw IOException("frame")
            return JSONObject(String(b, 4, n)) to b.copyOfRange(4 + n, b.size)
        }
    }
}

/** WebSocket phía máy khách (RFC 6455), vừa đủ dùng: không nén, không giao thức con. */
class Ws(url: String, head: Map<String, String>) {
    class Msg(val text: Boolean, val data: ByteArray)

    private val s: Socket
    private val i: DataInputStream
    private val lock = Any()

    init {
        val u = URI(url)
        val tls = u.scheme == "wss"
        val port = if (u.port > 0) u.port else if (tls) 443 else 80
        val raw = Socket()
        try {
            raw.connect(InetSocketAddress(u.host, port), 15_000)
            raw.soTimeout = 70_000   // "ping" mỗi 25 giây: quá 70 giây không nghe gì là đã đứt
            raw.tcpNoDelay = true
            s = if (!tls) raw else (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, u.host, port, true).also {
                (it as SSLSocket).startHandshake()
                if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(u.host, it.session)) throw IOException("certificate")
            }
            val key = Base64.toBase64String(Crypt.random(16))
            val h = StringBuilder("GET ${u.rawPath}?${u.rawQuery} HTTP/1.1\r\nHost: ${u.host}${if (u.port > 0) ":$port" else ""}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                "Sec-WebSocket-Version: 13\r\nSec-WebSocket-Key: $key\r\nUser-Agent: tDesKit-TV/${BuildConfig.VERSION_NAME}\r\n")
            head.forEach { (k, v) -> h.append("$k: $v\r\n") }
            s.getOutputStream().run { write(h.append("\r\n").toString().toByteArray()); flush() }
            i = DataInputStream(BufferedInputStream(s.getInputStream(), 32768))
            val lines = ArrayList<String>()
            while (true) { val l = line(); if (l.isEmpty()) break; lines += l; if (lines.size > 60) throw IOException("head") }
            if (lines.firstOrNull()?.split(' ')?.getOrNull(1) != "101") throw IOException("refused: ${lines.firstOrNull()}")
            val accept = lines.firstOrNull { it.startsWith("sec-websocket-accept:", true) }?.substringAfter(':')?.trim()
            if (accept != accept(key)) throw IOException("accept")
        } catch (e: Exception) {
            runCatching { raw.close() }
            throw e
        }
    }

    private fun line(): String {
        val b = ByteArrayOutputStream()
        while (true) { val c = i.readUnsignedByte(); if (c == 10) break; if (c != 13) b.write(c); if (b.size() > 8000) throw IOException("head") }
        return b.toString("UTF-8")
    }

    /** null = máy chủ đóng. */
    fun read(): Msg? {
        val o = ByteArrayOutputStream()
        var kind = 0
        while (true) {
            val a = i.readUnsignedByte()
            val b = i.readUnsignedByte()
            val n = when (val l = b and 127) { 126 -> i.readUnsignedShort().toLong(); 127 -> i.readLong(); else -> l.toLong() }
            if (b and 128 != 0 || n < 0 || n + o.size() > MAX) throw IOException("frame")
            val d = ByteArray(n.toInt()).also(i::readFully)
            when (val op = a and 15) {
                8 -> { runCatching { frame(8, d) }; return null }
                9 -> frame(10, d)
                10 -> Unit
                0, 1, 2 -> {
                    if (op != 0) { kind = op; o.reset() }
                    o.write(d)
                    if (a and 128 != 0) { val r = o.toByteArray(); if (kind == 1 && String(r) == "pong") { kind = 0; o.reset() } else return Msg(kind == 1, r) }
                }
                else -> throw IOException("frame")
            }
        }
    }

    fun text(t: String) = frame(1, t.toByteArray())
    fun binary(b: ByteArray) = frame(2, b)
    fun close() { runCatching { s.close() } }

    private fun frame(op: Int, d: ByteArray) = synchronized(lock) { s.getOutputStream().run { write(encode(op, d, Crypt.random(4))); flush() } }

    companion object {
        private const val MAX = 1_100_000
        fun accept(key: String): String = Base64.toBase64String(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()))

        /** Khung của máy khách luôn có mặt nạ. */
        fun encode(op: Int, d: ByteArray, mask: ByteArray): ByteArray {
            val b = ByteBuffer.allocate(d.size + 14).put((128 or op).toByte())
            when {
                d.size < 126 -> b.put((128 or d.size).toByte())
                d.size < 65536 -> b.put((128 or 126).toByte()).putShort(d.size.toShort())
                else -> b.put((128 or 127).toByte()).putLong(d.size.toLong())
            }
            b.put(mask)
            for (k in d.indices) b.put((d[k].toInt() xor mask[k and 3].toInt()).toByte())
            return b.array().copyOf(b.position())
        }
    }
}

/** Gửi thông báo tới trình duyệt (RFC 8030, 8291, 8292): TV mã hóa và ký rồi gửi thẳng tới dịch vụ thông báo của trình duyệt. */
object WebPush {
    private val HOSTS = listOf("fcm.googleapis.com", "android.googleapis.com", "push.services.mozilla.com", "push.apple.com", "notify.windows.com")

    fun allowed(endpoint: String): Boolean {
        val u = runCatching { URI(endpoint) }.getOrNull() ?: return false
        if (endpoint.length > 1000 || u.rawUserInfo != null) return false
        if (BuildConfig.RELAY_URL.startsWith("http:") && u.host == "10.0.2.2") return true   // bản thử
        return u.scheme == "https" && u.port == -1 && HOSTS.any { u.host == it || u.host?.endsWith(".$it") == true }
    }

    /** Khoá riêng P-256 dạng hex. */
    fun newKey(): String {
        while (true) { val b = Crypt.random(32); val d = java.math.BigInteger(1, b); if (d.signum() > 0 && d < P256.curve.n) return Crypt.hex(b) }
    }

    private fun pub(d: String) = P256.curve.g.multiply(java.math.BigInteger(d, 16)).normalize().getEncoded(false)
    fun publicOf(d: String) = Remote.b64(pub(d))

    /** aes128gcm: chỉ trình duyệt đã đăng ký giải được. */
    fun encrypt(plain: ByteArray, theirs: ByteArray, auth: ByteArray, eph: String, salt: ByteArray): ByteArray {
        val point = P256.curve.curve.decodePoint(theirs)   // từ chối điểm không nằm trên đường cong
        val shared = point.multiply(java.math.BigInteger(eph, 16)).normalize().affineXCoord.encoded
        val mine = pub(eph)
        val one = byteArrayOf(1)
        val ikm = Crypt.hmac(Crypt.hmac(auth, shared), "WebPush: info\u0000".toByteArray(), theirs, mine, one)
        val prk = Crypt.hmac(salt, ikm)
        val cek = Crypt.hmac(prk, "Content-Encoding: aes128gcm\u0000".toByteArray(), one).copyOf(16)
        val nonce = Crypt.hmac(prk, "Content-Encoding: nonce\u0000".toByteArray(), one).copyOf(12)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(cek, "AES"), GCMParameterSpec(128, nonce)) }
        return salt + ByteBuffer.allocate(4).putInt(4096).array() + byteArrayOf(65) + mine + c.doFinal(plain + byteArrayOf(2))
    }

    fun token(aud: String, now: Long, d: String): String {
        val t = Remote.b64("""{"typ":"JWT","alg":"ES256"}""".toByteArray()) + "." +
            Remote.b64(JSONObject().put("aud", aud).put("exp", now / 1000 + 12 * 3600).put("sub", "https://tdeskit.tinsoftware.net/").toString().toByteArray())
        val sg = org.bouncycastle.crypto.signers.ECDSASigner(org.bouncycastle.crypto.signers.HMacDSAKCalculator(org.bouncycastle.crypto.digests.SHA256Digest()))
        sg.init(true, org.bouncycastle.crypto.params.ECPrivateKeyParameters(java.math.BigInteger(d, 16), P256.curve))
        val r = sg.generateSignature(Crypt.sha256(t.toByteArray()))
        return t + "." + Remote.b64(r.map { org.bouncycastle.util.BigIntegers.asUnsignedByteArray(32, it) }.let { it[0] + it[1] })
    }

    fun send(p: Remote.Push, d: String, plain: ByteArray): Int {
        if (!allowed(p.endpoint)) return 0
        val u = URL(p.endpoint)
        val body = encrypt(plain, Remote.unb64(p.p256dh), Remote.unb64(p.auth), newKey(), Crypt.random(16))
        val aud = u.protocol + "://" + u.host + if (u.port > 0) ":${u.port}" else ""
        val c = u.openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.instanceFollowRedirects = false
            c.doOutput = true
            c.setRequestProperty("TTL", "3600")
            c.setRequestProperty("Urgency", "high")
            c.setRequestProperty("Content-Type", "application/octet-stream")
            c.setRequestProperty("Content-Encoding", "aes128gcm")
            c.setRequestProperty("Authorization", "vapid t=${token(aud, System.currentTimeMillis(), d)}, k=${publicOf(d)}")
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { it.write(body) }
            return c.responseCode
        } finally {
            c.disconnect()
        }
    }

    private object P256 {
        val curve: org.bouncycastle.crypto.params.ECDomainParameters =
            org.bouncycastle.crypto.ec.CustomNamedCurves.getByName("secp256r1").let { org.bouncycastle.crypto.params.ECDomainParameters(it.curve, it.g, it.n, it.h) }
    }
}
