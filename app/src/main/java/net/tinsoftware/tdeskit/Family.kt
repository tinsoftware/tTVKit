package net.tinsoftware.tdeskit

import android.app.AppOpsManager
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * "Gia đình": nhắn lên TV và giờ xem TV. Tắt sẵn. Bật phần nào thì [FamilyService] sống nền để hiện đè lên app đang xem.
 * Có hai lớp khóa: khóa ghép (như phần tùy chỉnh) để nhắn; mã của bố mẹ, riêng với mã PIN đang hiện trên TV, để đổi giờ xem.
 */
object Family {
    class Bad(val code: Int, msg: String) : Exception(msg)

    /** [state]: wait | show | seen (con bấm OK) | done (hết giờ) | closed | old (TV tắt quá lâu) */
    class Msg(val id: Int, val from: String, val text: String, val photo: Boolean, val sec: Int, val important: Boolean, val after: String, val at: Long, var state: String)

    private const val KEEP = 20
    private const val OLD = 12 * 3600_000L
    private lateinit var app: Context
    private lateinit var dir: File
    private val rnd = SecureRandom()
    private val main by lazy { Handler(Looper.getMainLooper()) }

    val clock = FamilyClock()
    private val msgs = ArrayList<Msg>()
    private var nextId = 1
    private var wrong = 0
    private var blockedTill = 0L

    @Volatile var msgOn = false; private set
    @Volatile var timeOn = false; private set
    /** Vào được Cài đặt của TV tới lúc này. */
    @Volatile var openTill = 0L
    @Volatile var testTill = 0L; private set
    /** App đang mở trên TV, do dịch vụ ghi. */
    @Volatile var nowApp = ""
    @Volatile var watching = false

    fun init(ctx: Context) {
        app = ctx.applicationContext
        dir = File(app.filesDir, "family").apply { mkdirs() }
        val p = prefs()
        msgOn = p.getBoolean("famMsg", false)
        timeOn = p.getBoolean("famTime", false)
        read("rules.json")?.let { clock.rules = FamilyRules.from(it) }
        read("state.json")?.let(clock::load)
        read("msgs.json")?.let { j ->
            nextId = j.optInt("next", 1)
            val a = j.optJSONArray("list") ?: JSONArray()
            for (i in 0 until a.length()) a.getJSONObject(i).let {
                msgs += Msg(it.getInt("id"), it.optString("from"), it.optString("text"), it.optBoolean("photo"), it.optInt("sec", 30), it.optBoolean("important"),
                    it.optString("after"), it.optLong("at"), it.optString("state").let { s -> if (s == "show") "wait" else s })
            }
        }
        Remote.init(app, dir)
        Power.init(app)
        start()
    }

    /** Cần chạy nền. */
    val active get() = msgOn || timeOn || Remote.on || Power.active

    private fun prefs() = ShareActivity.prefs(app)
    private fun read(n: String) = runCatching { JSONObject(File(dir, n).readText()) }.getOrNull()
    private fun write(n: String, j: JSONObject) = runCatching {
        val t = File(dir, "$n.tmp")
        t.writeText(j.toString())
        Store.move(t, File(dir, n))
    }.onFailure { Log.w("tDesKit", "family: $it") }

    fun start() {
        if (!active) return
        val i = Intent(app, FamilyService::class.java)
        runCatching { if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(i) else app.startService(i) }.onFailure { Log.w("tDesKit", "family: $it") }
    }

    /** Báo cho dịch vụ và bảng chọn vẽ lại. */
    fun changed() {
        main.post { FamilyService.live?.sync() }
        Store.status()
        Remote.changed()
    }

    // ── quyền ──

    fun overlay() = Settings.canDrawOverlays(app)

    private var usageAt = 0L
    private var usageSeen = false

    /**
     * Biết app nào đang mở. Có hãng ghi "Được phép" trong Cài đặt mà để chế độ "mặc định", quyền nằm ở chỗ khác; nên TV không trả lời
     * rõ là cho phép thì thử đọc thật: đọc được là có quyền. App này vừa mở nên có quyền thì luôn có ít nhất một dòng.
     */
    @Synchronized
    fun usage(): Boolean {
        val mode = usageMode()
        if (mode == AppOpsManager.MODE_ALLOWED) return true
        if (mode == AppOpsManager.MODE_DEFAULT && app.checkCallingOrSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED) return true
        val t = SystemClock.elapsedRealtime()
        if (usageAt == 0L || t - usageAt > 3000) {
            usageAt = t
            usageSeen = runCatching {
                val now = System.currentTimeMillis()
                (app.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager).queryEvents(now - 6 * 3600_000, now)?.hasNextEvent() == true
            }.getOrDefault(false)
        }
        return usageSeen
    }

    /** Chế độ TV báo, để hiện khi cần dò lỗi: 0 cho phép, 1 bỏ qua, 2 chặn, 3 mặc định. */
    fun usageMode(): Int = runCatching {
        @Suppress("DEPRECATION")
        (app.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager).checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.packageName)
    }.getOrDefault(-1)

    val adminName get() = ComponentName(app, FamilyAdmin::class.java)
    private fun dpm() = app.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
    fun admin() = runCatching { dpm()?.isAdminActive(adminName) == true }.getOrDefault(false)

    fun screenOff(): Boolean = runCatching { if (!admin()) return false; dpm()!!.lockNow(); true }.getOrElse { Log.w("tDesKit", "screen off: $it"); false }

    // ── mã của bố mẹ ──

    val pinSet get() = prefs().getString("famPin", null) != null

    private fun hash(salt: String, pin: String) = Crypt.hex(MessageDigest.getInstance("SHA-256").digest("$salt:$pin".toByteArray()))
    private fun random() = Crypt.hex(ByteArray(24).also(rnd::nextBytes))

    /** Đúng mã thì trả về khóa cho thiết bị của bố mẹ. Sai 5 lần thì nghỉ 5 phút, tính chung cả trên TV. */
    @Synchronized
    fun login(pin: String): String {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now < blockedTill) throw Bad(429, "wait")
        val p = prefs().getString("famPin", null) ?: throw Bad(409, "nopin")
        if (hash(p.substringBefore(':'), pin) != p.substringAfter(':')) {
            if (++wrong >= 5) { wrong = 0; blockedTill = now + 300_000 }
            throw Bad(403, "famPin")
        }
        wrong = 0
        return prefs().getString("famKey", null) ?: newKey()
    }

    private fun newKey() = random().also { prefs().edit().putString("famKey", it).apply() }

    /** Đổi mã thì thiết bị khác phải nhập lại mã mới. */
    @Synchronized
    fun setPin(pin: String): String {
        if (!Regex("\\d{4}").matches(pin)) throw Bad(400, "pin")
        val salt = random().take(16)
        prefs().edit().putString("famPin", salt + ":" + hash(salt, pin)).apply()
        wrong = 0
        blockedTill = 0
        changed()
        return newKey()
    }

    /** Chưa đặt mã thì ai đã ghép với TV cũng chỉnh được. */
    fun knows(key: String?): Boolean {
        if (!pinSet) return true
        val k = prefs().getString("famKey", null) ?: return false
        return key != null && MessageDigest.isEqual(k.toByteArray(), key.toByteArray())
    }

    /** Quên mã: chỉ lệnh ADB từ máy tính (TV đã cho phép gỡ lỗi) gọi tới – xem [PairReceiver]. */
    @Synchronized
    fun forgetPin() {
        prefs().edit().remove("famPin").remove("famKey").apply()
        clock.unlock()
        blockedTill = 0
        openTill = System.currentTimeMillis() + OPEN
        save()
        changed()
    }

    // ── bật tắt, luật ──

    @Synchronized
    fun setMsg(on: Boolean) {
        msgOn = on
        prefs().edit().putBoolean("famMsg", on).apply()
        if (on) start()
        changed()
    }

    @Synchronized
    fun setTime(on: Boolean) {
        if (on && !timeOn) clock.skipBed(System.currentTimeMillis())
        timeOn = on
        prefs().edit().putBoolean("famTime", on).apply()
        if (on) start() else { clock.unlock(); testTill = 0 }
        save()
        changed()
    }

    /** Trả lại mọi quyền: gỡ được app như bình thường. */
    fun off() {
        setTime(false)
        setMsg(false)
        if (Remote.on) Remote.set(false)
        Power.sleep(0)
        Power.setPlan(Power.plan.copy(on = false))
        runCatching { if (admin()) dpm()?.removeActiveAdmin(adminName) }
        Store.status()
    }

    @Synchronized
    fun setRules(r: FamilyRules) {
        val old = clock.rules
        clock.rules = r
        if (r.bed != old.bed || r.bedFrom != old.bedFrom || r.bedTo != old.bedTo) clock.skipBed(System.currentTimeMillis())
        write("rules.json", r.toJson())
        save()
        changed()
    }

    fun save() { synchronized(this) { write("state.json", clock.toJson()) } }

    /** Khóa được không: phải có mã (nếu không thì chẳng ai mở được) và quyền hiện đè. */
    fun canLock() = pinSet && overlay()

    /** Lý do đang khóa màn hình, "" = không. */
    @Synchronized
    fun lockReason(now: Long): String = when {
        !timeOn || !canLock() -> ""
        now < testTill -> "test"
        else -> clock.reason(now)
    }

    @Synchronized
    fun tick(now: Long, dt: Long): List<String> = clock.tick(now, dt, watching)

    @Synchronized
    fun askFor(text: String, min: Int) = clock.askFor(System.currentTimeMillis(), text, min).also { save(); changed(); if (it) Remote.asked(text, min) }

    /** Bố mẹ chọn trên TV hoặc từ xa, sau khi đã qua mã. */
    @Synchronized
    fun act(j: JSONObject): JSONObject {
        val now = System.currentTimeMillis()
        val r = JSONObject().put("ok", true)
        when (j.optString("op")) {
            "pin" -> r.put("key", setPin(j.optString("pin")))
            "time" -> setTime(j.optBoolean("on"))
            "rules" -> setRules(FamilyRules.from(clock.rules.toJson().apply { j.getJSONObject("rules").let { n -> n.keys().forEach { k -> put(k, n.get(k)) } } }))
            "grant" -> { testTill = 0; clock.grant(now, j.optInt("min", 15)) }
            "parent" -> { testTill = 0; clock.parentMode(now, j.optInt("min", 120)) }
            "lock" -> { if (!pinSet) throw Bad(409, "nopin"); if (!overlay()) throw Bad(409, "overlay"); if (!timeOn) throw Bad(409, "timeoff"); clock.lock() }
            "unlock" -> { testTill = 0; clock.unlock(); clock.reason(now).let { if (it.isNotEmpty()) clock.grant(now, 15) } }
            "answer" -> clock.answer(now, j.optBoolean("yes"))
            "reset" -> clock.reset()
            "test" -> { if (!pinSet) throw Bad(409, "nopin"); if (!overlay()) throw Bad(409, "overlay"); if (!timeOn) throw Bad(409, "timeoff"); testTill = now + TEST }
            "screen", "sleep", "plan" -> Power.act(j)
            "off" -> off()
            else -> throw Bad(400, "op")
        }
        save()
        changed()
        return r
    }

    /** Con bấm "Đóng" ở màn khóa thử, hoặc hết hai phút. */
    fun endTest() { testTill = 0; changed() }

    // ── tin nhắn ──

    fun photo(id: Int) = File(dir, "$id.jpg")

    @Synchronized
    fun add(from: String, text: String, sec: Int, important: Boolean, after: String, photo: (File) -> Boolean): Int {
        if (!msgOn) throw Bad(409, "msgoff")
        if (!overlay()) throw Bad(409, "overlay")
        val id = nextId++
        val has = photo(photo(id))
        val t = text.trim().take(300)
        if (t.isEmpty() && !has) throw Bad(400, "empty")
        msgs += Msg(id, from.trim().take(40), t, has, sec.coerceIn(5, 600), important, after.takeIf { it == "home" || it == "off" } ?: "", System.currentTimeMillis(), "wait")
        while (msgs.size > KEEP) drop(msgs[0])
        saveMsgs()
        changed()
        return id
    }

    private fun drop(m: Msg) { msgs.remove(m); photo(m.id).delete() }

    @Synchronized
    fun waiting(): Msg? {
        val now = System.currentTimeMillis()
        msgs.forEach { if (it.state == "wait" && now - it.at > OLD) it.state = "old" }
        return msgs.firstOrNull { it.state == "wait" }
    }

    @Synchronized
    fun mark(id: Int, state: String) {
        val m = msgs.find { it.id == id } ?: return
        if (m.state == "wait" || m.state == "show") { m.state = state; saveMsgs(); Store.status(); Remote.changed() }
    }

    @Synchronized
    fun closed(id: Int) = msgs.find { it.id == id }?.state != "show"

    @Synchronized
    fun msgOp(op: String, id: Int) {
        when (op) {
            "close" -> mark(id, "closed")
            "del" -> msgs.find { it.id == id }?.let(::drop)
            "clear" -> msgs.toList().forEach(::drop)
        }
        saveMsgs()
        changed()
    }

    private fun saveMsgs() = write("msgs.json", JSONObject().put("next", nextId).put("list", JSONArray(msgs.map(::json))))

    private fun json(m: Msg) = JSONObject().put("id", m.id).put("from", m.from).put("text", m.text).put("photo", m.photo).put("sec", m.sec)
        .put("important", m.important).put("after", m.after).put("at", m.at).put("state", m.state)

    // ── lệnh từ PC, điện thoại: trong nhà (WebServer) và từ xa (Remote) ──

    fun message(q: (String) -> String, body: ByteArray, key: String?, dev: String? = null): JSONObject {
        add(q("from"), q("text"), q("sec").toIntOrNull() ?: 30, q("important") == "1", q("after")) { f -> body.isNotEmpty() && runCatching { WebServer.picture(body, f) }.getOrElse { e -> throw if (e is WebServer.Http) Bad(e.code, e.message ?: "") else e } }
        return state(key, dev)
    }

    /** [dev] khác null: điện thoại đang nói từ xa. */
    fun post(j: JSONObject, head: String?, dev: String? = null): JSONObject {
        var key = head
        val extra = JSONObject()
        when (val op = j.optString("op")) {
            "login" -> { key = login(j.optString("pin")); extra.put("key", key) }
            "msg" -> setMsg(j.optBoolean("on"))
            "close", "del", "clear" -> msgOp(op, j.optInt("id"))
            else -> {
                if (!knows(key)) throw Bad(403, "family")
                when (op) {
                    // bật từ xa chỉ làm được ở trong nhà
                    "remote" -> { if (dev != null) throw Bad(403, "remote"); Remote.set(j.optBoolean("on")); if (active) start(); changed() }
                    "invite" -> extra.put("link", Remote.invite())
                    "devDel" -> Remote.forget(j.optString("id"))
                    "push" -> Remote.setPush(dev ?: throw Bad(403, "dev"), j)
                    else -> act(j).optString("key").let { if (it.isNotEmpty()) { key = it; extra.put("key", it) } }
                }
            }
        }
        return state(key, dev).apply { extra.keys().forEach { put(it, extra.get(it)) } }
    }

    // ── trạng thái cho PC, điện thoại ──

    @Synchronized
    fun state(key: String?, dev: String? = null): JSONObject {
        val now = System.currentTimeMillis()
        val ok = knows(key)
        val j = JSONObject().put("msgOn", msgOn).put("timeOn", timeOn).put("pinSet", pinSet).put("ok", ok)
            .put("overlay", overlay()).put("usage", usage()).put("admin", admin()).put("now", now)
            .put("msgs", JSONArray(msgs.reversed().map(::json)))
        if (!ok) return j
        clock.roll(now)
        val left = clock.left(now)
        j.put("rules", clock.rules.toJson()).put("used", clock.usedMs / 1000).put("limit", clock.limit(now)).put("bonus", clock.bonus)
            .put("left", if (left == Long.MAX_VALUE) -1 else left / 1000).put("reason", if (timeOn) clock.reason(now) else "").put("locked", lockReason(now).isNotEmpty())
            .put("parent", if (clock.parent(now)) (clock.parentUntil - now) / 1000 else 0).put("app", nowApp).put("watching", watching)
            .put("apps", JSONArray(Apps.list(app).filter { !it.pkg.endsWith(".settings") }.map { JSONObject().put("pkg", it.pkg).put("label", it.label) }))
        j.put("remote", Remote.state(dev)).put("power", Power.state())
        clock.ask?.let { j.put("ask", JSONObject().put("text", it.text).put("min", it.min).put("at", it.at).put("state", it.state)) }
        return j
    }

    const val TEST = 120_000L
    /** Nhập đúng mã rồi thì trong 10 phút không hỏi lại khi vào Cài đặt của TV. */
    const val OPEN = 600_000L
}

/** Quyền quản trị thiết bị, chỉ để tắt màn hình; đang có quyền thì TV không cho gỡ app. */
class FamilyAdmin : DeviceAdminReceiver()
