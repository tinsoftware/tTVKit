package net.tinsoftware.tdeskit

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Nơi cần nối tới để xem. [fp] mã xác minh của PC (PC tự gửi) – khác thì không xem; rỗng khi người dùng tự nhập mã. */
data class ShareTarget(val host: String, val port: Int, val code: String, val fp: String)

/** Trạng thái phần xem trình chiếu – PC hỏi lại qua GET /api/share. */
object ShareState {
    @Volatile var state = "idle"      // idle | connecting | playing | error
        private set
    @Volatile var error = ""          // mã lỗi, PC và TV tự đổi ra câu chữ
        private set
    @Volatile var target: ShareTarget? = null

    /** Đang nối hoặc đang chiếu. "error" chỉ là kết quả lần trước, giữ lại cho PC hỏi. */
    val busy get() = state == "connecting" || state == "playing"

    fun set(s: String, e: String = "") { state = s; error = e }

    private val sk = Crypt.random(32)
    val publicKey: ByteArray = Crypt.publicKey(sk)

    /** Mở gói lệnh PC gửi: mã tham gia được mã hóa bằng khóa riêng của TV, người nghe lén mạng không đọc được. */
    fun unseal(epk: ByteArray, sealed: ByteArray): JSONObject {
        require(epk.size == 32) { "key" }
        val k = Crypt.hmac(Crypt.shared(sk, epk), "tdk tv share".toByteArray(), epk, publicKey)
        return JSONObject(String(Crypt.open(k, ByteArray(12), sealed, ByteArray(0))))
    }
}

/** Kết nối tới tDesKit trên PC, nhận hình, giải mã thẳng ra [surface]. Chạy tới khi [stop] hoặc PC dừng. */
class ShareSession(
    private val to: ShareTarget, private val myName: String, private val surface: Surface,
    private val onInfo: (host: String) -> Unit, private val onSize: (w: Int, h: Int) -> Unit,
    private val onNote: (String) -> Unit, private val onEnd: (code: String) -> Unit,
) {
    @Volatile private var stopped = false
    @Volatile private var sock: Socket? = null
    private var decoder: Decoder? = null

    private class End(val code: String) : Exception(code)

    private val worker = thread(name = "tdk-share", isDaemon = true) {
        var tries = 0
        var played = false
        var end = ""
        while (!stopped) {
            try {
                run { played = true; tries = 0 }
            } catch (e: End) {
                end = e.code
                break
            } catch (e: Exception) {
                Log.i("tDesKit", "share: $e")
                // rớt mạng giữa chừng: tự nối lại; chưa vào được lần nào thì báo ngay
                if (stopped || !played || ++tries > 5) { end = if (played) "lost" else "connect"; break }
                ShareState.set("connecting")
                onNote("retry")
                runCatching { Thread.sleep(1500) }
            } finally {
                decoder?.close()
                decoder = null
                runCatching { sock?.close() }
            }
        }
        if (!stopped) onEnd(end)
    }

    /** Dừng và chờ bộ giải mã nhả màn hình (gọi trước khi khung hình bị hủy). */
    fun stop() {
        stopped = true
        runCatching { sock?.close() }
        worker.interrupt()
        runCatching { worker.join(2000) }
    }

    private fun run(onPlay: () -> Unit) {
        val s = Socket()
        sock = s
        if (stopped) return
        s.receiveBufferSize = 512 * 1024
        s.tcpNoDelay = true
        s.connect(InetSocketAddress(to.host, to.port), 6000)
        s.soTimeout = 15_000
        val w = Wire(s.getInputStream().buffered(65536), s.getOutputStream())
        w.handshake(myName)
        if (to.fp.isNotEmpty() && to.fp != w.fingerprint) throw End("identity")
        w.auth(to.code)
        val a = w.recv()
        if (a[0].toInt() == Wire.M_BYE) throw End("ended")
        if (a[0].toInt() != Wire.M_AUTH_RESULT) throw IOException("auth")
        val r = json(a)
        if (!r.optBoolean("ok")) throw End(if (r.optString("err") == "blocked") "blocked" else "code")
        // mã này là mật khẩu điều khiển chứ không phải mã trình chiếu: TV chỉ xem trình chiếu
        if (r.optBoolean("wait")) throw End("code")
        onInfo(w.hostName)

        val ping = thread(name = "tdk-ping", isDaemon = true) {
            runCatching { while (!s.isClosed) { w.send(Wire.M_PING, ByteArray(8)); Thread.sleep(2000) } }
        }
        try {
            val split = arrayOfNulls<FrameSplitter>(1)
            while (!stopped) {
                val m = w.recv()
                when (m[0].toInt()) {
                    Wire.M_VIDEO_START -> {
                        val v = json(m)
                        decoder?.close()
                        val d = Decoder(v.getInt("w"), v.getInt("h"), surface) { if (ShareState.state != "playing") { ShareState.set("playing"); onNote("") }; onPlay() }
                        decoder = d
                        split[0] = FrameSplitter(d::frame)
                        onSize(v.getInt("w"), v.getInt("h"))
                    }
                    Wire.M_VIDEO -> split[0]?.feed(m, 1)
                    Wire.M_ERROR -> onNote(String(m, 1, m.size - 1))   // PC đang khóa màn hình… – PC tự thử lại
                    Wire.M_BYE -> throw End("ended")
                }
            }
        } finally {
            runCatching { s.close() }
            ping.interrupt()
        }
    }

    private fun json(m: ByteArray) = JSONObject(String(m, 1, m.size - 1))

    /** Giải mã H.264 bằng phần cứng của TV, đưa hình ra ngay khi xong (không đệm – trễ thấp). */
    private class Decoder(w: Int, h: Int, surface: Surface, private val onFrame: () -> Unit) {
        private val codec: MediaCodec
        private val drain: Thread
        @Volatile private var open = true
        @Volatile private var failed = false
        private var synced = false
        private val queue = LinkedBlockingQueue<ByteArray>()
        private val feeder: Thread
        private val t0 = System.nanoTime()

        init {
            if (w !in 16..8192 || h !in 16..8192) throw End("decoder")
            codec = start(w, h, surface) ?: throw End("decoder")
            feeder = thread(name = "tdk-feed", isDaemon = true) { feed() }
            drain = thread(name = "tdk-video", isDaemon = true) {
                val info = MediaCodec.BufferInfo()
                try {
                    while (open) {
                        val i = codec.dequeueOutputBuffer(info, 20_000)
                        if (i >= 0) { codec.releaseOutputBuffer(i, true); onFrame() }
                    }
                } catch (e: Exception) {
                    if (open) { Log.w("tDesKit", "decoder", e); failed = true }
                }
            }
        }

        /** Bộ giải mã phần cứng trước, phần mềm sau; bộ nào từ chối tham số phụ thì thử lại với tham số tối thiểu. */
        private fun start(w: Int, h: Int, surface: Surface): MediaCodec? {
            val all = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filter { !it.isEncoder && it.supportedTypes.any { t -> t.equals(MIME, true) } }
                .sortedBy { val n = it.name.lowercase(); n.startsWith("omx.google.") || n.startsWith("c2.android.") }
            for (c in all) {
                val cap = runCatching { c.getCapabilitiesForType(MIME) }.getOrNull() ?: continue
                if (cap.videoCapabilities?.isSizeSupported(w, h) == false) continue
                for (plain in listOf(false, true)) {
                    val f = MediaFormat.createVideoFormat(MIME, w, h)
                    if (!plain) {
                        f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, maxOf(w * h, 1 shl 20))
                        f.setInteger(MediaFormat.KEY_PRIORITY, 0)
                        // chỉ bật khi bộ giải mã có hỗ trợ – bật bừa thì có bộ báo lỗi ngay
                        if (Build.VERSION.SDK_INT >= 30 && cap.isFeatureSupported(CodecCapabilities.FEATURE_LowLatency))
                            f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                    }
                    var m: MediaCodec? = null
                    try {
                        m = MediaCodec.createByCodecName(c.name)
                        m.configure(f, surface, null, 0)
                        m.start()
                        Log.i("tDesKit", "decoder ${c.name} ${w}x$h")
                        return m
                    } catch (e: Exception) {
                        Log.w("tDesKit", "decoder ${c.name} ${w}x$h: $e")
                        runCatching { m?.release() }
                    }
                }
            }
            return null
        }

        /**
         * Nhận một khung từ mạng, không chờ bộ giải mã. Giải mã không kịp thì bỏ hình cũ, bắt lại ở khung khóa (PC gửi mỗi 2 giây)
         * – hình trên TV luôn gần với hiện tại và lệnh dừng của PC có tác dụng ngay.
         */
        fun frame(b: ByteArray, len: Int, key: Boolean) {
            if (failed) throw End("decoder")
            if (key) {
                if (queue.size > 10) queue.clear()
                synced = true
            } else if (queue.size > 60) {
                queue.clear()
                synced = false
            }
            if (synced) queue.put(b.copyOf(len))
        }

        private fun feed() {
            try {
                while (open) {
                    val b = queue.poll(200, TimeUnit.MILLISECONDS) ?: continue
                    var i = -1
                    while (open && i < 0) i = codec.dequeueInputBuffer(20_000)
                    if (!open) return
                    val ib = codec.getInputBuffer(i)!!
                    val n = if (b.size <= ib.capacity()) b.size else 0   // khung quá cỡ: bỏ, hình tự lành ở khung khóa sau
                    ib.clear()
                    ib.put(b, 0, n)
                    codec.queueInputBuffer(i, 0, n, (System.nanoTime() - t0) / 1000, 0)
                }
            } catch (e: Exception) {
                if (open) { Log.w("tDesKit", "decoder", e); failed = true }
            }
        }

        fun close() {
            open = false
            runCatching { feeder.join(1000) }
            runCatching { drain.join(1000) }
            runCatching { codec.stop() }
            codec.release()
        }
    }

    private companion object { const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC }
}

/** PC đang trình chiếu trong mạng (tdk_host.pas › TDiscoveryThread). */
data class Presenter(val name: String, val id: String, val host: String, val port: Int, val fp: String)

object Finder {
    /** Hỏi một lượt, chờ trả lời ~1,2 giây. [last] PC đã chiếu lần trước – hỏi thẳng vì VPN / mạng con khác không nhận quảng bá. */
    fun find(last: String?): List<Presenter> {
        val out = LinkedHashMap<String, Presenter>()
        DatagramSocket().use { s ->
            s.broadcast = true
            s.soTimeout = 200
            val q = "TDK?1".toByteArray()
            val to = LinkedHashSet<InetAddress>()
            to += InetAddress.getByName("255.255.255.255")
            runCatching {
                NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
                    .forEach { n -> n.interfaceAddresses.mapNotNullTo(to) { it.broadcast } }
            }
            last?.let { runCatching { to += InetAddress.getByName(it) } }
            for (a in to) runCatching { s.send(DatagramPacket(q, q.size, a, Wire.DISCOVERY)) }
            val end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(1200)
            val p = DatagramPacket(ByteArray(2048), 2048)
            while (System.nanoTime() < end) {
                p.length = 2048
                if (runCatching { s.receive(p) }.isFailure) continue
                parse(String(p.data, 0, p.length), p.address.hostAddress ?: continue)?.let { out.putIfAbsentCompat(it.fp, it) }
            }
        }
        return out.values.sortedBy { it.name.lowercase() }
    }

    fun parse(text: String, host: String): Presenter? {
        val j = runCatching { JSONObject(text) }.getOrNull() ?: return null
        if (j.optString("app") != "tDesKit" || !j.optBoolean("present")) return null
        val port = j.optInt("port", Wire.PORT)
        if (port !in 1..65535) return null
        return Presenter(j.optString("name").take(64), j.optString("id").take(9), host, port, j.optString("fp").take(19))
    }

    private fun <K, V> MutableMap<K, V>.putIfAbsentCompat(k: K, v: V) { if (!containsKey(k)) put(k, v) }
}

/** Màn hình xem trình chiếu, toàn màn hình. Bấm Back để thôi xem. */
class ShareActivity : ServedActivity(), SurfaceHolder.Callback {
    private lateinit var ui: Ui
    private lateinit var video: SurfaceView
    private lateinit var note: TextView
    private val main = Handler(Looper.getMainLooper())
    private var session: ShareSession? = null
    private var surface: Surface? = null
    private var size = Pair(16, 9)
    private var host = ""

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ui = Ui(this)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        video = SurfaceView(this)
        root.addView(video, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        note = ui.text(32, ui.bold).apply {
            background = ui.box(0xE60F172A.toInt(), 18)
            setPadding(ui.px(36), ui.px(22), ui.px(36), ui.px(22))
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.2f)
        }
        root.addView(note, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = ui.px(70); marginStart = ui.px(200); marginEnd = ui.px(200)
        })
        root.addOnLayoutChangeListener { _, l, t, r, bt, ol, ot, or, ob -> if (r - l != or - ol || bt - t != ob - ot) main.post(::fit) }
        setContentView(root)
        video.holder.addCallback(this)
    }

    override fun render() = Unit   // đổi cấu hình tTVKit không ảnh hưởng màn hình này

    override fun onNewIntent(i: Intent?) {
        super.onNewIntent(i)
        begin()
    }

    override fun surfaceCreated(h: SurfaceHolder) { surface = h.surface; begin() }
    override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) = Unit
    override fun surfaceDestroyed(h: SurfaceHolder) { surface = null; end() }

    private fun begin() {
        val s = surface ?: return
        end()
        val t = ShareState.target ?: return finish()
        ShareState.set("connecting")
        say(getString(R.string.share_connecting))
        lateinit var me: ShareSession
        // tin của phiên cũ tới muộn thì bỏ
        fun ui(f: () -> Unit) { main.post { if (session === me) f() } }
        me = ShareSession(t, deviceName(this), s,
            onInfo = { n -> ui { host = n; prefs(this).edit().putString("lastPc", t.host).apply() } },
            onSize = { w, h -> ui { size = Pair(w, h); fit() } },
            onNote = { n -> ui {
                when (n) {
                    "" -> { say(getString(R.string.share_from, host)); main.postDelayed(hide, 5000) }
                    "retry" -> say(getString(R.string.share_retry))
                    else -> say(n)
                }
            } },
            onEnd = { c -> ui {
                session = null
                if (c == "ended") { ShareState.set("idle"); finish() }
                else {
                    ShareState.set("error", c)
                    say(getString(message(c)) + "\n" + getString(R.string.share_back))
                    main.postDelayed(::finish, 20_000)
                }
            } })
        session = me
    }

    private fun end() {
        main.removeCallbacksAndMessages(null)
        val s = session ?: return
        session = null
        s.stop()
        if (ShareState.state != "error") ShareState.set("idle")
    }

    private val hide = Runnable { note.visibility = View.GONE }

    private fun say(t: String) {
        main.removeCallbacks(hide)
        note.text = t
        note.visibility = View.VISIBLE
    }

    /** Giữ đúng tỉ lệ hình của PC, phần thừa để đen. */
    private fun fit() {
        val p = video.parent as View
        if (p.width == 0 || p.height == 0) return
        val k = minOf(p.width / size.first.toFloat(), p.height / size.second.toFloat())
        val w = Math.round(size.first * k)
        val h = Math.round(size.second * k)
        if (video.layoutParams.width != w || video.layoutParams.height != h)
            video.layoutParams = FrameLayout.LayoutParams(w, h, Gravity.CENTER)
    }

    companion object {
        fun message(code: String) = when (code) {
            "code" -> R.string.share_e_code
            "blocked" -> R.string.share_e_blocked
            "identity" -> R.string.share_e_identity
            "decoder" -> R.string.share_e_decoder
            "lost" -> R.string.share_e_lost
            else -> R.string.share_e_connect
        }

        fun open(ctx: Context, t: ShareTarget) {
            ShareState.target = t
            ShareState.set("connecting")
            ctx.startActivity(Intent(ctx, ShareActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }

        fun prefs(ctx: Context) = ctx.getSharedPreferences("app", 0)!!

        /** Tên hiện trong danh sách người xem trên PC. */
        fun deviceName(ctx: Context): String {
            val n = runCatching { Settings.Global.getString(ctx.contentResolver, "device_name") }.getOrNull()
            return "TV " + (if (n.isNullOrBlank()) Build.MODEL else n).take(40)
        }
    }
}

/** Tự vào xem từ TV: chọn PC đang trình chiếu rồi nhập mã tham gia 6 số bằng remote. */
class JoinActivity : ServedActivity() {
    private lateinit var ui: Ui
    private var found: List<Presenter>? = null
    private var pick: Presenter? = null
    private var code = ""
    private var alive = false
    private var codeText: TextView? = null

    override fun onStart() {
        super.onStart()
        alive = true
        thread(name = "tdk-find", isDaemon = true) {
            while (alive) {
                val f = runCatching { Finder.find(ShareActivity.prefs(this).getString("lastPc", null)) }.getOrDefault(emptyList())
                runOnUiThread { if (alive && f != found) { found = f; if (pick == null) render() } }
                runCatching { Thread.sleep(2000) }
            }
        }
    }

    override fun onStop() {
        alive = false
        super.onStop()
    }

    override fun render() {
        ui = Ui(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0F172A.toInt())
            setPadding(ui.px(110), ui.px(70), ui.px(110), ui.px(40))
        }
        fun add(v: View, top: Int, w: Int = -2, h: Int = -2) = root.addView(v, LinearLayout.LayoutParams(w, h).apply { topMargin = ui.px(top) })
        add(ui.text(60, ui.head).apply { setText(R.string.join) }, 0)
        codeText = null
        val p = pick
        if (p == null) {
            add(ui.text(30, ui.body, 0xFFCBD5E1.toInt()).apply { setText(R.string.join_hint); setLineSpacing(0f, 1.2f) }, 16)
            val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val f = found
            if (f.isNullOrEmpty()) add(ui.text(32, ui.bold, 0xFFFBBF24.toInt()).apply {
                setText(if (f == null) R.string.join_finding else R.string.join_none)
                setLineSpacing(0f, 1.2f)
            }, 50)
            else for (x in f) list.addView(item(x.name + "   ·   " + x.id.chunked(3).joinToString(" ")) { pick = x; code = ""; render() },
                LinearLayout.LayoutParams(ui.px(1100), ui.px(90)).apply { bottomMargin = ui.px(18) })
            root.addView(ScrollView(this).apply { isFocusable = false; addView(list) },
                LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = ui.px(40) })
            setContentView(root)
            list.getChildAt(0)?.requestFocus()
            return
        }
        add(ui.text(30, ui.body, 0xFFCBD5E1.toInt()).apply { text = getString(R.string.join_code, p.name) }, 16)
        codeText = ui.text(84, ui.head, 0xFFFDE047.toInt())
        add(codeText!!, 40)
        val pad = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var first: View? = null
        for (line in listOf("123", "456", "789", "<0")) {
            val row = LinearLayout(this)
            for (ch in line) {
                val v = item(if (ch == '<') getString(R.string.del) else ch.toString()) { type(ch) }
                v.gravity = Gravity.CENTER
                if (first == null) first = v
                row.addView(v, LinearLayout.LayoutParams(ui.px(190), ui.px(110)).apply { marginEnd = ui.px(18) })
            }
            pad.addView(row, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = ui.px(18) })
        }
        add(pad, 40)
        setContentView(root)
        showCode()
        first?.requestFocus()
    }

    private fun item(label: String, act: () -> Unit) = ui.text(34, ui.bold).apply {
        text = label
        gravity = Gravity.CENTER_VERTICAL
        setPadding(ui.px(34), 0, ui.px(34), 0)
        background = focusable(ui, 16, 0xFF1E293B.toInt(), 0xFF2563EB.toInt())
        isFocusable = true
        setOnClickListener { act() }
    }

    private fun showCode() {
        codeText?.text = code.padEnd(6, '–').chunked(3).joinToString("  ") { it.toList().joinToString(" ") }
    }

    private fun type(c: Char) {
        val p = pick ?: return
        if (c == '<') code = code.dropLast(1) else if (code.length < 6) code += c
        showCode()
        if (code.length == 6) {
            ShareActivity.open(this, ShareTarget(p.host, p.port, code, p.fp))
            code = ""
        }
    }

    override fun onKeyDown(k: Int, e: KeyEvent?): Boolean {
        val d = if (k in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) k - KeyEvent.KEYCODE_0
        else if (k in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9) k - KeyEvent.KEYCODE_NUMPAD_0 else -1
        if (pick != null && d >= 0) { type('0' + d); return true }
        if (pick != null && k == KeyEvent.KEYCODE_DEL) { type('<'); return true }
        return super.onKeyDown(k, e)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (pick != null) { pick = null; render() } else @Suppress("DEPRECATION") super.onBackPressed()
    }
}
