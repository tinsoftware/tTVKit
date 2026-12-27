package net.tinsoftware.tdeskit

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/** Giờ xem TV do bố mẹ đặt. Phút 0 = không giới hạn / không nhắc / không tự tắt. */
data class FamilyRules(
    val workMin: Int = 120,
    val restMin: Int = 120,
    val bed: Boolean = true,
    val bedFrom: String = "21:30",
    val bedTo: String = "06:30",
    val breakEvery: Int = 30,
    /** Chữ riêng trên màn khóa, trống = câu có sẵn. */
    val lockText: String = "",
    /** Mỗi dòng một việc nhà: "Rửa bát | 15". */
    val chores: String = "",
    /** Số lần con được xin thêm mỗi ngày. */
    val asks: Int = 3,
    /** Khóa được bấy nhiêu phút thì tắt màn hình (cần quyền). */
    val offAfter: Int = 5,
    /** Vào Cài đặt của TV phải có mã của bố mẹ. */
    val guard: Boolean = true,
    /** App không tính giờ. */
    val free: List<String> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject().put("workMin", workMin).put("restMin", restMin).put("bed", bed).put("bedFrom", bedFrom).put("bedTo", bedTo)
        .put("breakEvery", breakEvery).put("lockText", lockText).put("chores", chores).put("asks", asks).put("offAfter", offAfter)
        .put("guard", guard).put("free", JSONArray(free))

    /** Việc nhà → số phút thưởng. */
    fun choreList(): List<Pair<String, Int>> = chores.lines().mapNotNull { l ->
        val name = l.substringBeforeLast('|').trim().take(60)
        if (name.isEmpty()) null else name to ((if ('|' in l) Regex("\\d+").find(l.substringAfterLast('|'))?.value?.toIntOrNull() else null) ?: 15).coerceIn(1, 180)
    }.take(8)

    companion object {
        private val TIME = Regex("([01]?\\d|2[0-3]):[0-5]\\d")

        fun from(j: JSONObject): FamilyRules {
            val d = FamilyRules()
            fun time(k: String, v: String) = j.optString(k, v).trim().let { if (TIME.matches(it)) it.padStart(5, '0') else v }
            return FamilyRules(
                j.optInt("workMin", d.workMin).coerceIn(0, 1440), j.optInt("restMin", d.restMin).coerceIn(0, 1440),
                j.optBoolean("bed", d.bed), time("bedFrom", d.bedFrom), time("bedTo", d.bedTo),
                j.optInt("breakEvery", d.breakEvery).coerceIn(0, 240), j.optString("lockText").trim().take(160), j.optString("chores").take(1000),
                j.optInt("asks", d.asks).coerceIn(0, 20), j.optInt("offAfter", d.offAfter).coerceIn(0, 120), j.optBoolean("guard", d.guard),
                (j.optJSONArray("free") ?: JSONArray()).let { a -> (0 until a.length()).map { a.optString(it) } }.filter { it.isNotBlank() }.distinct().take(100))
        }

        fun minutes(t: String) = t.substringBefore(':').toInt() * 60 + t.substringAfter(':').toInt()
    }
}

/** Con xin thêm giờ. [state]: wait | yes | no */
data class Ask(val text: String, val min: Int, val at: Long, val state: String)

/**
 * Đếm giờ xem và quyết định lúc nào khóa. Không đụng Android để kiểm thử được: chỗ gọi đưa vào giờ hiện tại, thời gian vừa trôi qua và có đang xem không.
 */
class FamilyClock(var rules: FamilyRules = FamilyRules()) {
    /** Ngày đang tính, dạng 20261227. */
    var day = 0; private set
    var usedMs = 0L; private set
    var bonus = 0; private set
    var streakMs = 0L; private set
    /** Giờ ngủ được mở tới lúc này. */
    var bedOpen = 0L; private set
    var parentUntil = 0L; private set
    /** Bố mẹ bấm khóa ngay. */
    var manual = false; private set
    var asked = 0; private set
    var ask: Ask? = null; private set
    private var idleMs = 0L
    private var last = Long.MAX_VALUE

    fun limit(now: Long): Int = if (cal(now).get(Calendar.DAY_OF_WEEK).let { it == Calendar.SATURDAY || it == Calendar.SUNDAY }) rules.restMin else rules.workMin

    /** TV vừa bật có thể chưa có giờ đúng (1970): khi đó không xét ngày và giờ ngủ. */
    private fun sane(now: Long) = now > SANE

    /** Sang ngày mới thì đếm lại từ đầu. Đồng hồ bị lùi thì giữ nguyên số đã xem. */
    fun roll(now: Long) {
        if (!sane(now)) return
        val d = key(cal(now))
        if (d > day) {
            usedMs = 0
            bonus = 0
            asked = 0
            ask = null
            last = Long.MAX_VALUE
        }
        // lùi một hai ngày rồi chỉnh lại không được tính là ngày mới; lùi xa hơn là đồng hồ từng bị sai
        if (d > day || cal(now).apply { add(Calendar.DAY_OF_MONTH, 2) }.let { key(it) } < day) day = d
    }

    private fun key(c: Calendar) = c.get(Calendar.YEAR) * 10000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH)

    /** Mili giây còn lại theo hạn mức; MAX = không giới hạn. */
    private fun limitLeft(now: Long): Long = limit(now).let { if (it == 0) Long.MAX_VALUE else (it + bonus) * 60_000L - usedMs }

    /** Đang trong giờ ngủ, và giờ ngủ này kết thúc / giờ ngủ tới bắt đầu lúc nào. */
    private fun inBed(now: Long): Boolean {
        if (!rules.bed || !sane(now)) return false
        val a = FamilyRules.minutes(rules.bedFrom)
        val b = FamilyRules.minutes(rules.bedTo)
        val m = cal(now).let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
        return if (a == b) false else if (a < b) m in a until b else m >= a || m < b
    }

    private fun next(now: Long, t: String): Long {
        val c = cal(now)
        c.set(Calendar.HOUR_OF_DAY, FamilyRules.minutes(t) / 60)
        c.set(Calendar.MINUTE, FamilyRules.minutes(t) % 60)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        if (c.timeInMillis <= now) c.add(Calendar.DAY_OF_MONTH, 1)
        return c.timeInMillis
    }

    private fun bedLeft(now: Long): Long = when {
        !rules.bed || !sane(now) || rules.bedFrom == rules.bedTo -> Long.MAX_VALUE
        inBed(now) -> maxOf(0, bedOpen - now)
        else -> next(now, rules.bedFrom) - now
    }

    fun parent(now: Long) = now < parentUntil

    /** Mili giây còn được xem (cái nào tới trước: hết hạn mức hay tới giờ ngủ); MAX = không giới hạn. */
    fun left(now: Long): Long = minOf(limitLeft(now), bedLeft(now)).coerceAtLeast(0)

    /** Vì sao phải khóa: "" (không khóa) | manual | bed | time */
    fun reason(now: Long): String = when {
        manual -> "manual"
        parent(now) -> ""
        bedLeft(now) == 0L -> "bed"
        limitLeft(now) <= 0 -> "time"
        else -> ""
    }

    /** Trôi qua [dt] mili giây. Trả về việc cần nhắc: "warn10", "warn2", "break". */
    fun tick(now: Long, dt: Long, watching: Boolean): List<String> {
        roll(now)
        if (parent(now) || reason(now).isNotEmpty()) { streakMs = 0; last = left(now); return emptyList() }
        if (!watching) {
            idleMs += dt
            if (idleMs >= REST) streakMs = 0
            return emptyList()
        }
        idleMs = 0
        val before = streakMs
        usedMs += dt
        streakMs += dt
        val out = ArrayList<String>()
        val l = left(now)
        if (l in 1..WARN2 && last > WARN2 && last != Long.MAX_VALUE) out += "warn2"
        else if (l in 1..WARN10 && last > WARN10 && last != Long.MAX_VALUE) out += "warn10"
        last = l
        val every = rules.breakEvery * 60_000L
        // sắp hết giờ thì khỏi nhắc nghỉ mắt
        if (every > 0 && before / every != streakMs / every && l > WARN2) out += "break"
        return out
    }

    /** Cho thêm [min] phút tính từ bây giờ, kể cả đang khóa. */
    fun grant(now: Long, min: Int) {
        roll(now)
        val m = min.coerceIn(1, 600)
        manual = false
        val bed = bedLeft(now) == 0L || inBed(now)
        if (bed) bedOpen = maxOf(bedOpen, now) + m * 60_000L
        val lim = limit(now)
        if (lim > 0) {
            val l = limitLeft(now)
            // số phút cho thêm phải dùng được thật, dù trước đó đã xem quá hạn mức
            if (!bed || l < m * 60_000L) bonus += m + if (l < 0) ((-l + 59_999) / 60_000).toInt() else 0
        }
        last = Long.MAX_VALUE
    }

    fun parentMode(now: Long, min: Int) {
        parentUntil = if (min <= 0) 0 else now + min.coerceAtMost(1440) * 60_000L
        if (min > 0) manual = false
        last = Long.MAX_VALUE
    }

    fun lock() { manual = true; parentUntil = 0; ask = null }
    fun unlock() { manual = false }

    /** Vừa bật hoặc vừa đổi giờ ngủ lúc đang trong giờ ngủ: bắt đầu từ lần ngủ sau, không khóa ngay trước mặt người đang chỉnh. */
    fun skipBed(now: Long) { if (inBed(now)) bedOpen = next(now, rules.bedTo) }

    fun reset() { usedMs = 0; bonus = 0; asked = 0; ask = null; streakMs = 0; manual = false; last = Long.MAX_VALUE }

    fun canAsk() = asked < rules.asks && ask?.state != "wait"

    fun askFor(now: Long, text: String, min: Int): Boolean {
        if (!canAsk()) return false
        asked++
        ask = Ask(text, min, now, "wait")
        return true
    }

    fun answer(now: Long, yes: Boolean) {
        val a = ask ?: return
        if (a.state != "wait") return
        ask = a.copy(state = if (yes) "yes" else "no")
        if (yes) grant(now, a.min)
    }

    fun toJson(): JSONObject = JSONObject().put("day", day).put("used", usedMs).put("bonus", bonus).put("bedOpen", bedOpen).put("parent", parentUntil)
        .put("manual", manual).put("asked", asked).apply { ask?.let { put("ask", JSONObject().put("text", it.text).put("min", it.min).put("at", it.at).put("state", it.state)) } }

    fun load(j: JSONObject) {
        day = j.optInt("day")
        usedMs = j.optLong("used").coerceIn(0, 86_400_000)
        bonus = j.optInt("bonus").coerceIn(0, 6000)
        bedOpen = j.optLong("bedOpen")
        parentUntil = j.optLong("parent")
        manual = j.optBoolean("manual")
        asked = j.optInt("asked")
        ask = j.optJSONObject("ask")?.let { Ask(it.optString("text"), it.optInt("min", 15), it.optLong("at"), it.optString("state")) }
    }

    private fun cal(t: Long): Calendar = Calendar.getInstance().apply { timeInMillis = t }

    companion object {
        const val WARN10 = 600_000L
        const val WARN2 = 120_000L
        /** Nghỉ đủ 5 phút thì tính lại lượt nhắc nghỉ mắt. */
        const val REST = 300_000L
        private const val SANE = 1_704_067_200_000L   // 01/01/2024
    }
}
