package net.tinsoftware.tdeskit

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/** Một dòng lịch bật / tắt TV. [days]: 1 = thứ Hai … 7 = Chủ nhật. */
data class PowerRule(val on: Boolean, val at: String, val days: String) {
    fun toJson(): JSONObject = JSONObject().put("on", on).put("at", at).put("days", days)
}

data class PowerPlan(val on: Boolean = false, /** Bật lên thì mở luôn màn hình tTVKit. */ val show: Boolean = true, val list: List<PowerRule> = emptyList()) {
    val active get() = on && list.isNotEmpty()

    fun toJson(): JSONObject = JSONObject().put("on", on).put("show", show).put("list", JSONArray(list.map { it.toJson() }))

    /** Lần tới sau [from], null = không có. */
    fun next(from: Long): Pair<Long, PowerRule>? {
        var best: Pair<Long, PowerRule>? = null
        for (r in list) for (d in 0..7) {
            val c = Calendar.getInstance().apply {
                timeInMillis = from
                add(Calendar.DAY_OF_MONTH, d)
                val m = FamilyRules.minutes(r.at)
                set(Calendar.HOUR_OF_DAY, m / 60); set(Calendar.MINUTE, m % 60); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            if (c.timeInMillis <= from || '1' + (c.get(Calendar.DAY_OF_WEEK) + 5) % 7 !in r.days) continue
            if (best == null || c.timeInMillis < best.first) best = c.timeInMillis to r
            break
        }
        return best
    }

    companion object {
        const val MAX = 12

        fun from(j: JSONObject): PowerPlan {
            val a = j.optJSONArray("list") ?: JSONArray()
            val l = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { Regex("([01]\\d|2[0-3]):[0-5]\\d").matches(it.optString("at")) }.map { r ->
                PowerRule(r.optBoolean("on"), r.optString("at"), ('1'..'7').filter { it in r.optString("days") }.joinToString("").ifEmpty { "1234567" })
            }
            return PowerPlan(j.optBoolean("on"), j.optBoolean("show", true), l.distinct().sortedBy { it.at }.take(MAX))
        }
    }
}

/**
 * Bật, tắt màn hình TV: ngay, sau một lúc, hoặc theo lịch.
 * Giờ hẹn giao cho hệ thống giữ (báo thức) nên TV đang ngủ hay app đã đóng vẫn chạy, nếu TV còn cho app thức dậy.
 */
@SuppressLint("StaticFieldLeak")   // applicationContext
object Power {
    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    @Volatile var plan = PowerPlan()
        private set
    /** Giờ tắt của lần hẹn một lần, 0 = không. */
    @Volatile var sleepAt = 0L
        private set
    /** Sắp tắt lúc này (đồng hồ chạy từ khi mở máy), 0 = không. */
    @Volatile var offAt = 0L
        private set

    const val WARN = 60_000L
    private const val LATE_OFF = 120_000L
    private const val LATE_ON = 1800_000L

    private fun prefs() = ShareActivity.prefs(app)
    /** Vừa tắt từ điện thoại: vẫn nghe mạng tới khi TV sáng lại, để còn bật được từ điện thoại. */
    @Volatile private var hold = false
    val active get() = plan.active || sleepAt > 0 || hold

    fun init(ctx: Context) {
        app = ctx.applicationContext
        val p = prefs()
        plan = runCatching { PowerPlan.from(JSONObject(p.getString("pwPlan", "{}")!!)) }.getOrDefault(PowerPlan())
        sleepAt = p.getLong("pwSleep", 0).takeIf { it > System.currentTimeMillis() } ?: 0
        arm()
    }

    fun awake() = (app.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive

    // ── đặt giờ ──

    @Synchronized
    fun setPlan(p: PowerPlan) {
        plan = p
        prefs().edit().putString("pwPlan", p.toJson().toString()).apply()
        arm()
    }

    @Synchronized
    fun sleep(min: Int) {
        sleepAt = if (min <= 0) 0 else System.currentTimeMillis() + min.coerceIn(2, 720) * 60_000L
        prefs().edit().putLong("pwSleep", sleepAt).apply()
        offAt = 0
        arm()
    }

    private fun intent(at: Long, act: String): PendingIntent = PendingIntent.getBroadcast(app, 0,
        Intent(app, PowerReceiver::class.java).setAction(ACT).putExtra("at", at).putExtra("act", act), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Hẹn hệ thống gọi dậy cho việc gần nhất; tắt thì gọi sớm một phút để còn nhắc. */
    @Synchronized
    fun arm() {
        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val now = System.currentTimeMillis()
        val next = plan.takeIf { it.active }?.next(maxOf(now, prefs().getLong("pwDone", 0).takeIf { it < now + 2 * WARN } ?: 0))
        val due = when {
            sleepAt > 0 && (next == null || sleepAt <= next.first) -> sleepAt to "sleep"
            next != null -> next.first to if (next.second.on) "on" else "off"
            else -> { am.cancel(intent(0, "")); return }
        }
        val at = maxOf(now + 200, if (due.second == "on") due.first else due.first - WARN)
        val pi = intent(due.first, due.second)
        runCatching {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAlarmClock(AlarmManager.AlarmClockInfo(at, PendingIntent.getActivity(app, 1, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)), pi)
        }.onFailure { Log.w("tDesKit", "alarm: $it"); runCatching { am.set(AlarmManager.RTC_WAKEUP, at, pi) } }
    }

    // ── tới giờ ──

    /** Trả về số mili giây cần giữ app thức để xem TV có sáng lên thật không. */
    @Synchronized
    fun due(at: Long, act: String): Long {
        val now = System.currentTimeMillis()
        // app vừa được dựng lại có thể hẹn trùng lần đang chạy (so đúng bằng: đồng hồ TV có khi bị chỉnh lùi)
        if (act == "sleep" && at != sleepAt || act != "sleep" && (!plan.active || at == prefs().getLong("pwDone", 0))) return 0
        if (act == "sleep") sleep(0) else prefs().edit().putLong("pwDone", at).apply()
        arm()
        val late = now - at
        if (act != "on") {
            // TV vừa bật lại sau giờ hẹn: đó là người ta muốn xem, không tắt nữa
            if (!awake() || late > LATE_OFF) return 0
            offAt = SystemClock.elapsedRealtime() + (at - now).coerceIn(30_000, WARN)
            Family.start()
            Family.changed()
            return 0
        }
        val was = awake() && FamilyService.live?.dreaming != true
        if (!was && late <= LATE_ON) { wake(); lit(8, plan.show) }
        main.postDelayed({ note(at, now, awake()); Family.changed() }, 8000)
        return 9000
    }

    private fun note(due: Long, at: Long, ok: Boolean) =
        prefs().edit().putString("pwLast", JSONObject().put("due", due).put("at", at).put("ok", ok).toString()).apply()

    /** Chờ TV sáng hẳn rồi mới mở tTVKit (mở sớm thì che mất màn hình đánh thức); lâu quá thì đánh thức thêm lần nữa. */
    private fun lit(n: Int, show: Boolean): Unit = if (awake()) { if (show) open(); Unit } else {
        if (n == 4) wake()
        if (n > 0) main.postDelayed({ lit(n - 1, show) }, 900)
        Unit
    }

    private fun open() = runCatching {
        if (!PreviewActivity.visible) app.startActivity(Intent(app, PreviewActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }.onFailure { Log.w("tDesKit", "power: $it") }

    /** Người xem bấm OK: bỏ lần tắt này. */
    fun keep() { offAt = 0; Family.changed() }

    fun screenOn() { hold = false }

    /** TV tắt rồi thì lần hẹn tắt một lần cũng xong. */
    fun screenOff() { offAt = 0; if (sleepAt > 0) sleep(0) }

    /** Tắt màn hình; TV chưa cho thì dừng app đang xem, về màn hình chính. */
    fun off() { offAt = 0; if (!Family.screenOff()) FamilyService.live?.home() }

    @Suppress("DEPRECATION")
    fun wake() {
        runCatching {
            (app.getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE, "tDesKit:msg").acquire(3000)
        }.onFailure { Log.w("tDesKit", "wake: $it") }
        // có TV không nghe khóa sáng màn hình: mở một màn hình trong suốt để bật
        main.postDelayed({
            if (!awake()) runCatching {
                app.startActivity(Intent(app, WakeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
            }.onFailure { Log.w("tDesKit", "wake: $it") }
        }, 600)
    }

    // ── lệnh từ điện thoại ──

    fun act(j: JSONObject) {
        when (j.optString("op")) {
            "screen" -> if (j.optBoolean("on")) wake() else {
                if (!Family.admin()) throw Family.Bad(409, "admin")
                hold = true
                main.postDelayed(::off, 500)   // để câu trả lời kịp về điện thoại
            }
            "sleep" -> sleep(j.optInt("min"))
            "plan" -> setPlan(PowerPlan.from(plan.toJson().apply { j.getJSONObject("plan").let { n -> n.keys().forEach { put(it, n.get(it)) } } }))
        }
        Family.start()
    }

    fun state(): JSONObject {
        val now = System.currentTimeMillis()
        val j = JSONObject().put("awake", awake()).put("sleep", if (sleepAt > now) (sleepAt - now) / 1000 else 0).put("plan", plan.toJson())
        if (plan.active) plan.next(now)?.let { j.put("next", JSONObject().put("at", it.first).put("on", it.second.on)) }
        prefs().getString("pwLast", null)?.let { j.put("last", JSONObject(it)) }
        return j
    }

    const val ACT = "net.tinsoftware.tdeskit.POWER"
}

/** Trong suốt, chỉ để bật màn hình rồi tự đóng. */
class WakeActivity : android.app.Activity() {
    override fun onCreate(b: android.os.Bundle?) {
        super.onCreate(b)
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        if (Build.VERSION.SDK_INT >= 27) { setTurnScreenOn(true); setShowWhenLocked(true) }
        Handler(Looper.getMainLooper()).postDelayed(::finish, 2500)
    }
}

class PowerReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        // đổi giờ, đổi múi giờ (TV hay chỉnh giờ sau khi có mạng): tính lại lần tới
        if (i.action != Power.ACT) { if (i.action == Intent.ACTION_TIME_CHANGED || i.action == Intent.ACTION_TIMEZONE_CHANGED) Power.arm(); return }
        val hold = Power.due(i.getLongExtra("at", 0), i.getStringExtra("act") ?: "")
        if (hold > 0) { val p = goAsync(); Handler(Looper.getMainLooper()).postDelayed({ p.finish() }, hold) }
    }
}
