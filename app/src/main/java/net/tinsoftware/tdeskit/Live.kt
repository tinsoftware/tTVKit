package net.tinsoftware.tdeskit

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.util.Calendar
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Sự kiện đang diễn ra: vòng quay, lời chúc của khách, gọi số, đếm giờ, tỉ số. Điều khiển từ PC, điện thoại hoặc remote.
 * Nằm riêng, không thuộc hồ sơ màn hình: xuất hồ sơ sang TV khác không kéo theo danh sách người trúng hay ảnh của khách.
 */
object Live {
    class Win(val name: String, val prize: String, val at: Long)
    class Msg(val id: Int, val name: String, val text: String, val photo: Boolean, val at: Long, val from: String, var ok: Boolean)
    class Join(val name: String, val from: String)
    class Bad(val code: Int, msg: String) : Exception(msg)

    /** "" = màn hình tTVKit bình thường */
    val MODES = listOf("", "wheel", "wall", "queue", "timer", "score")
    const val MAX_NAMES = 5000
    /** nhiều hơn thì chữ trên vòng quá nhỏ: đổi sang kiểu cuộn tên */
    const val WHEEL_MAX = 40
    private const val MAX_MSG = 500

    private val rnd = SecureRandom()
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private var dir: File? = null

    @Volatile var mode = ""; private set

    // vòng quay
    var title = ""; private set
    var prize = ""; private set
    /** true = quay số trong khoảng [from]…[to] */
    var numbers = false; private set
    var items = emptyList<String>(); private set
    /** Đổi khi danh sách tên đổi, để PC và điện thoại biết mà tải lại – số tên có thể vẫn như cũ. */
    val itemsRev get() = "${items.size}-${Integer.toHexString(items.hashCode())}"
    var from = 1; private set
    var to = 100; private set
    var remove = true; private set
    var sound = true; private set
    var join = false; private set
    val joined = ArrayList<Join>()
    private val wins = ArrayList<Win>()

    /** Lượt quay gần nhất. Kết quả đã chọn xong trước khi vòng chạy; hình chỉ dừng đúng chỗ đó. */
    var spinId = 0; private set
    var spinList = emptyList<String>(); private set
    var spinIndex = 0; private set
    var spinName = ""; private set
    private var spinStart = 0L
    private var spinEnd = 0L

    // khách gửi
    var open = false; private set
    var auto = false; private set
    var wallTitle = ""; private set
    var key = ""; private set
    private val msgs = ArrayList<Msg>()
    private var nextId = 1
    /** lời vừa duyệt: hiện ngay lượt kế tiếp */
    var fresh = 0; private set
    private val lastSend = HashMap<String, Long>()

    // gọi số
    var prefix = ""; private set
    var number = 0; private set
    var digits = 0; private set
    var counter = ""; private set
    var voice = true; private set
    var callId = 0; private set
    var queueOn = false; private set
    val calls = ArrayList<Pair<String, String>>()

    // đếm giờ
    var timerOn = false; private set
    var timerName = ""; private set
    private var timerEnd = 0L
    private var timerLeft = 0
    /** số giây đã đặt lúc đầu – đặt lại thì về đây */
    private var timerFull = 0
    var timerRun = false; private set
    /** bấm giờ đếm lên từ 0: bên trong vẫn là "còn lại", chỉ là số âm */
    var timerUp = false; private set

    // tỉ số
    var scoreOn = false; private set
    var a = 0; private set
    var b = 0; private set
    var teamA = ""; private set
    var teamB = ""; private set

    /** Đồng hồ chạy đều, không nhảy khi TV tự chỉnh lại giờ sau lúc bật máy (thay được khi kiểm thử). */
    internal var clock: () -> Long = android.os.SystemClock::elapsedRealtime
    internal var post: (() -> Unit) -> Unit = { f -> main.post(f) }
    private val main by lazy { Handler(Looper.getMainLooper()) }

    fun init(ctx: Context) = init(File(ctx.filesDir, "live"))

    @Synchronized
    fun init(d: File) {
        dir = d
        File(d, "photos").mkdirs()
        runCatching { read(JSONObject(File(d, "state.json").readText())) }
        if (key.isEmpty()) key = newKey()
        // ảnh không còn lời chúc nào giữ (mất điện giữa chừng)
        File(d, "photos").listFiles()?.forEach { f -> if (msgs.none { it.photo && photo(it.id) == f }) f.delete() }
    }

    fun listen(f: () -> Unit) { listeners += f }
    fun unlisten(f: () -> Unit) { listeners -= f }
    private fun changed() {
        save()
        post { listeners.forEach { it() } }
    }

    private fun newKey() = ByteArray(6).also(rnd::nextBytes).joinToString("") { "%02x".format(it) }
    fun photo(id: Int) = File(dir, "photos/$id.jpg")

    val spinning get() = clock() < spinEnd
    /** phần nghìn giây đã quay, và cả lượt quay dài bao lâu */
    val spinAge get() = clock() - spinStart
    val spinLong get() = spinEnd - spinStart
    /** Người trúng, mới nhất trước. Lượt đang quay chưa được lộ. */
    val winners: List<Win> @Synchronized get() = wins.dropLast(if (spinning) 1 else 0).reversed()
    /** Lời chúc chờ duyệt, gửi trước đứng trước. */
    val waiting: List<Msg> @Synchronized get() = msgs.filter { !it.ok }
    val shown: List<Msg> @Synchronized get() = msgs.filter { it.ok }

    /** Ai còn trong vòng quay lúc này. */
    @Synchronized
    fun pool(): List<String> {
        val won = wins.groupingBy { it.name }.eachCount().toMutableMap()
        val all = if (numbers) (from..to).map { it.toString().padStart(to.toString().length, '0') } else items + joined.map { it.name }
        if (!remove) return all
        // trùng tên thì mỗi lần trúng chỉ bỏ một người
        return all.filter { n -> val k = won[n] ?: 0; if (k > 0) won[n] = k - 1; k == 0 }
    }

    @Synchronized
    fun spin() {
        if (spinning) return
        val l = pool()
        if (l.isEmpty()) throw Bad(409, "empty")
        spinIndex = rnd.nextInt(l.size)
        spinList = l
        spinName = l[spinIndex]
        spinId++
        spinStart = clock()
        spinEnd = spinStart + if (numbers) 2600L + 900L * spinName.length else 7200L
        wins += Win(spinName, prize, System.currentTimeMillis())
        mode = "wheel"
        changed()
    }

    /** Góc vòng quay dừng lại (kim ở 0°): giữa phần của người trúng, lệch chút cho tự nhiên nhưng không quá 10° để tên vẫn dễ đọc. */
    fun wheelStop(index: Int, n: Int, id: Int): Float {
        val seg = 360f / n
        val off = (((id * 37) % 60 - 30) / 100f * seg).coerceIn(-10f, 10f)
        return 360f * 7 - (index + .5f) * seg - off
    }

    /** Chữ ở góc này (độ) có bị lộn ngược không. */
    fun wheelFlip(deg: Float) = Math.cos(Math.toRadians(deg.toDouble())) < -1e-4

    fun timerLeft(): Int? = if (!timerOn) null else if (timerRun) Math.floorDiv(timerEnd - clock() + 999, 1000L).toInt() else timerLeft

    fun label() = prefix + number.toString().padStart(digits, '0')

    /** Địa chỉ trang cho khách, rỗng khi chưa mở nhận hoặc TV không có mạng. */
    fun guestUrl() = if (!open) "" else WebServer.url()?.let { "$it/g?k=$key" } ?: ""

    fun extra(t: Calendar): Widgets.Extra {
        val r = Net.rates
        return Widgets.Extra(r?.vnd ?: emptyMap(), r?.date ?: "", timerLeft()?.let { if (timerUp) -it else it }, timerName, if (scoreOn) intArrayOf(a, b) else null, teamA, teamB,
            guestUrl(), if (queueOn) label() else "", counter, (t.timeInMillis / 15000 % 1000000).toInt(), timerUp)
    }

    private fun clean(v: String, max: Int) = v.replace(Regex("[\\p{Cntrl}&&[^\\n]]"), " ").trim().take(max)
    private fun JSONObject.str(k: String, old: String, max: Int) = if (has(k)) clean(optString(k), max).replace('\n', ' ') else old

    /** Lệnh từ PC, điện thoại đã ghép. */
    @Synchronized
    fun act(j: JSONObject) {
        when (j.optString("op")) {
            "show" -> mode = j.optString("mode").takeIf { it in MODES } ?: throw Bad(400, "mode")
            "wheel" -> {
                title = j.str("title", title, 80)
                prize = j.str("prize", prize, 80)
                if (j.has("numbers")) numbers = j.optBoolean("numbers")
                j.optJSONArray("items")?.let { l -> items = (0 until l.length()).map { clean(l.optString(it), 60).replace('\n', ' ') }.filter { it.isNotEmpty() }.take(MAX_NAMES) }
                if (j.has("from") || j.has("to")) {
                    val x = j.optInt("from", from).coerceIn(0, 999_999)
                    val y = j.optInt("to", to).coerceIn(0, 999_999)
                    from = minOf(x, y)
                    to = minOf(maxOf(x, y), from + 99_999)
                }
                if (j.has("remove")) remove = j.optBoolean("remove")
                if (j.has("sound")) sound = j.optBoolean("sound")
                if (j.has("join")) { join = j.optBoolean("join"); if (join) open = true }
            }
            "spin" -> return spin()
            "unwin" -> if (!spinning) j.optInt("i", 0).let { i -> if (i in wins.indices) wins.removeAt(wins.size - 1 - i) }
            "winsClear" -> if (!spinning) wins.clear()
            "joinDel" -> joined.removeAll { it.name == j.optString("name") }
            "joinClear" -> joined.clear()
            "guest" -> {
                if (j.has("open")) { open = j.optBoolean("open"); if (!open) join = false }
                if (j.has("auto")) auto = j.optBoolean("auto")
                wallTitle = j.str("title", wallTitle, 80)
            }
            "guestKey" -> key = newKey()
            "guestOk" -> msgs.find { it.id == j.optInt("id") }?.let { it.ok = j.optBoolean("ok", true); if (it.ok) fresh = it.id }
            "guestDel" -> msgs.find { it.id == j.optInt("id") }?.let { msgs -= it; photo(it.id).delete() }
            "guestClear" -> { msgs.forEach { photo(it.id).delete() }; msgs.clear() }
            "call" -> {
                prefix = j.str("prefix", prefix, 3)
                counter = j.str("counter", counter, 12)
                digits = j.optInt("digits", digits).coerceIn(0, 5)
                if (j.has("voice")) voice = j.optBoolean("voice")
                number = when {
                    j.has("number") -> j.optInt("number", number)
                    j.has("step") -> number + j.optInt("step")
                    else -> number   // gọi lại
                }.coerceIn(0, 99_999)
                queueOn = true
                callId++
                calls.removeAll { it.first == label() }
                calls.add(0, label() to counter)
                while (calls.size > 6) calls.removeAt(calls.size - 1)
            }
            "queueOff" -> { queueOn = false; calls.clear(); number = 0; if (mode == "queue") mode = "" }
            "timer" -> {
                timerName = j.str("name", timerName, 60)
                if (j.optBoolean("up")) { timerUp = true; timerLeft = 0; timerOn = true; go(true) }
                if (j.has("sec")) { timerUp = false; timerLeft = j.optInt("sec").coerceIn(1, 86_400); timerFull = timerLeft; timerOn = true; go(true) }
                if (j.has("add") && timerOn && !timerUp) { val r = timerRun; hold(); timerLeft = (timerLeft + j.optInt("add")).coerceIn(-86_400, 86_400); go(r) }
                if (j.has("run") && timerOn) { if (j.optBoolean("run")) { if (!timerRun) go(true) } else hold() }
                if (j.optBoolean("off")) { timerOn = false; timerRun = false; if (mode == "timer") mode = "" }
            }
            "score" -> {
                teamA = j.str("teamA", teamA, 24)
                teamB = j.str("teamB", teamB, 24)
                a = (j.optInt("a", a) + j.optInt("addA")).coerceIn(0, 999)
                b = (j.optInt("b", b) + j.optInt("addB")).coerceIn(0, 999)
                scoreOn = j.optBoolean("on", true)
                if (!scoreOn && mode == "score") mode = ""
            }
            // làm lại từ đầu sự kiện đang chiếu; "mode" phải khớp để không xóa nhầm khi vừa đổi màn hình
            "reset" -> {
                if (j.optString("mode") != mode || !canReset()) return
                when (mode) {
                    "wheel" -> wins.clear()
                    "queue" -> { queueOn = false; calls.clear(); number = 0 }
                    "timer" -> { timerRun = false; timerLeft = if (timerUp) 0 else timerFull }
                    "score" -> { a = 0; b = 0 }
                }
            }
            else -> throw Bad(400, "op")
        }
        changed()
    }

    private fun cmd(vararg kv: Pair<String, Any>) = act(JSONObject().apply { kv.forEach { (k, v) -> put(k, v) } })

    /** Mở một sự kiện ngay trên TV, không cần PC: chuẩn bị sẵn để dùng được liền. */
    @Synchronized
    fun openHere(m: String) {
        if (m == "timer" && !timerOn) cmd("op" to "timer", "sec" to PRESETS[0] * 60, "run" to false)
        if (m == "wall" && !open) cmd("op" to "guest", "open" to true)
        cmd("op" to "show", "mode" to m)
    }

    /** Có sự kiện đang chạy (kể cả khi chỉ hiện trong widget). */
    val busy get() = mode.isNotEmpty() || queueOn || timerRun

    /** Sự kiện đang chiếu có gì để đặt lại không. */
    @Synchronized
    fun canReset() = when (mode) {
        "wheel" -> !spinning && wins.isNotEmpty()
        "queue" -> queueOn
        "timer" -> timerOn && (timerRun || timerLeft != if (timerUp) 0 else timerFull)
        "score" -> a != 0 || b != 0
        else -> false
    }

    /** Số phút chọn nhanh bằng trái / phải. */
    val PRESETS = listOf(5, 10, 15, 30)

    /**
     * Phím remote ở màn hình gọi số, đếm giờ, tỉ số: "ok", "left", "right", "up", "down". [team] là đội đang chọn.
     * Trả về false nếu phím không có tác dụng lúc này – màn hình sẽ nhắc lại cách dùng.
     */
    @Synchronized
    fun remote(k: String, team: Int = 0): Boolean {
        when (mode) {
            "queue" -> when (k) {
                "ok", "right" -> cmd("op" to "call", "step" to 1)
                "left" -> if (number > 1) cmd("op" to "call", "step" to -1) else return false
                "down" -> if (queueOn) cmd("op" to "call") else return false
                else -> return false
            }
            "timer" -> {
                val left = timerLeft() ?: 0
                when (k) {
                    "ok" -> if (!timerOn || !timerUp && left <= 0) cmd("op" to "timer", "sec" to PRESETS[0] * 60) else cmd("op" to "timer", "run" to !timerRun)
                    "up", "down" -> {
                        val add = if (k == "up") 60 else -60
                        if (!timerOn || timerUp || left + add <= 0) return false
                        cmd("op" to "timer", "add" to add)
                    }
                    "left", "right" -> {
                        if (timerRun && (timerUp || left > 0)) return false   // đang chạy: không để lỡ tay xóa giờ
                        val n = if (k == "right") PRESETS.firstOrNull { it * 60 > left } ?: PRESETS.first() else PRESETS.lastOrNull { it * 60 < left } ?: PRESETS.last()
                        cmd("op" to "timer", "sec" to n * 60, "run" to false)
                    }
                    else -> return false
                }
            }
            "score" -> when (k) {
                "up", "down" -> cmd("op" to "score", (if (team == 0) "addA" else "addB") to if (k == "up") 1 else -1)
                else -> return false
            }
            else -> return false
        }
        return true
    }

    private fun go(run: Boolean) { timerRun = run; if (run) timerEnd = clock() + timerLeft * 1000L }
    private fun hold() { if (timerRun) { timerLeft = timerLeft() ?: 0; timerRun = false } }

    /** Kiểm mã trước khi nhận ảnh, để người không có mã không bắt TV đọc vài MB vào bộ nhớ. */
    fun knows(k: String) = open && java.security.MessageDigest.isEqual(k.toByteArray(), key.toByteArray())

    private fun door(k: String, ip: String, gap: Long) {
        if (!knows(k)) throw Bad(403, "closed")
        val t = clock()
        if (t - (lastSend[ip] ?: -gap) < gap) throw Bad(429, "slow")
        if (lastSend.size > 2000) lastSend.clear()
        lastSend[ip] = t
    }

    /** Khách gửi lời chúc; [image] ghi ảnh đã kiểm tra vào tệp được đưa, trả false nếu không có ảnh. */
    @Synchronized
    fun send(k: String, ip: String, name: String, text: String, image: (File) -> Boolean) {
        door(k, ip, 4000)
        if (msgs.size >= MAX_MSG || msgs.count { !it.ok && it.from == ip } >= 10) throw Bad(429, "full")
        val id = nextId++
        val pic = try { image(photo(id)) } catch (e: Exception) { photo(id).delete(); throw e }
        val t = clean(text, 200)
        if (t.isEmpty() && !pic) throw Bad(400, "empty")
        msgs += Msg(id, clean(name, 40).replace('\n', ' '), t, pic, System.currentTimeMillis(), ip, auto)
        if (auto) fresh = id
        changed()
    }

    /** Khách ghi tên vào vòng quay: mỗi máy một tên, ghi lại là đổi tên. */
    @Synchronized
    fun join(k: String, ip: String, name: String) {
        if (!join) throw Bad(403, "closed")
        door(k, ip, 1500)
        val n = clean(name, 60).replace('\n', ' ')
        if (n.isEmpty()) throw Bad(400, "empty")
        val i = joined.indexOfFirst { it.from == ip }
        // đã trúng rồi thì không đổi tên để vào lại được
        if (i >= 0 && wins.any { it.name == joined[i].name }) throw Bad(409, "won")
        if (i >= 0) joined[i] = Join(n, ip) else if (joined.size < MAX_NAMES) joined += Join(n, ip) else throw Bad(429, "full")
        changed()
    }

    private fun arr(l: List<Any>) = JSONArray(l)

    /** Trạng thái cho PC và điện thoại. */
    @Synchronized
    fun state(): JSONObject = JSONObject()
        .put("mode", mode).put("title", title).put("prize", prize).put("numbers", numbers).put("count", items.size).put("itemsRev", itemsRev).put("from", from).put("to", to)
        .put("remove", remove).put("sound", sound).put("join", join).put("joined", arr(joined.map { it.name })).put("left", pool().size + if (spinning && remove) 1 else 0)
        .put("spinning", spinning).put("spinId", spinId).put("winners", arr(winners.map { JSONObject().put("name", it.name).put("prize", it.prize).put("at", it.at) }))
        .put("open", open).put("auto", auto).put("wallTitle", wallTitle).put("url", guestUrl())
        .put("msgs", arr(msgs.reversed().map { JSONObject().put("id", it.id).put("name", it.name).put("text", it.text).put("photo", it.photo).put("at", it.at).put("ok", it.ok) }))
        .put("queueOn", queueOn).put("label", label()).put("prefix", prefix).put("number", number).put("digits", digits).put("counter", counter).put("voice", voice)
        .put("voiceState", Voice.state)
        .put("timerOn", timerOn).put("timerRun", timerRun).put("timerUp", timerUp).put("timerLeft", timerLeft() ?: 0).put("timerName", timerName)
        .put("scoreOn", scoreOn).put("a", a).put("b", b).put("teamA", teamA).put("teamB", teamB)

    private fun save() {
        val d = dir ?: return
        val j = state().put("items", arr(items)).put("key", key).put("nextId", nextId)
            .put("winners", arr(wins.map { JSONObject().put("name", it.name).put("prize", it.prize).put("at", it.at) }))
            .put("joined", arr(joined.map { JSONObject().put("name", it.name).put("from", it.from) }))
            .put("msgs", arr(msgs.map { JSONObject().put("id", it.id).put("name", it.name).put("text", it.text).put("photo", it.photo).put("at", it.at).put("from", it.from).put("ok", it.ok) }))
        runCatching {
            val tmp = File(d, "state.tmp")
            tmp.writeText(j.toString())
            if (!tmp.renameTo(File(d, "state.json"))) tmp.copyTo(File(d, "state.json"), true)
        }
    }

    private fun <T> JSONObject.list(k: String, f: (JSONObject) -> T): List<T> = optJSONArray(k)?.let { l -> (0 until l.length()).mapNotNull { l.optJSONObject(it) }.map(f) } ?: emptyList()

    /** Mở lại app: giữ danh sách, người trúng, lời chúc, tỉ số. Đếm giờ và gọi số thì bắt đầu lại. */
    private fun read(j: JSONObject) {
        title = j.optString("title"); prize = j.optString("prize"); numbers = j.optBoolean("numbers")
        items = j.optJSONArray("items")?.let { l -> (0 until l.length()).map { l.optString(it) } } ?: emptyList()
        from = j.optInt("from", 1); to = j.optInt("to", 100); remove = j.optBoolean("remove", true); sound = j.optBoolean("sound", true); join = j.optBoolean("join")
        joined.clear(); joined += j.list("joined") { Join(it.optString("name"), it.optString("from")) }
        wins.clear(); wins += j.list("winners") { Win(it.optString("name"), it.optString("prize"), it.optLong("at")) }
        open = j.optBoolean("open"); auto = j.optBoolean("auto"); wallTitle = j.optString("wallTitle"); key = j.optString("key"); nextId = j.optInt("nextId", 1)
        msgs.clear(); msgs += j.list("msgs") { Msg(it.optInt("id"), it.optString("name"), it.optString("text"), it.optBoolean("photo"), it.optLong("at"), it.optString("from"), it.optBoolean("ok")) }
        prefix = j.optString("prefix"); digits = j.optInt("digits"); counter = j.optString("counter"); voice = j.optBoolean("voice", true); number = j.optInt("number")
        scoreOn = j.optBoolean("scoreOn"); a = j.optInt("a"); b = j.optInt("b"); teamA = j.optString("teamA"); teamB = j.optString("teamB")
    }

    /** Câu đọc khi gọi số. Số đọc theo giá trị (015 → "mười lăm"), chữ cái đọc rời. */
    fun callText(en: Boolean): String {
        val p = prefix.toList().joinToString(" ")
        val c = counter.trim()
        return if (en) "Number $p $number" + (if (c.isEmpty()) "" else ", please go to counter $c")
        else "Mời số $p $number" + (if (c.isEmpty()) "" else " đến quầy $c")
    }
}
