package net.tinsoftware.tdeskit

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Cập nhật app trên TV, ba đường cùng dùng một bước cài:
 *  1. tự động: khi app mở hoặc chạy nền, 4 giờ hỏi bản mới một lần, tải sẵn; TV cho cài không cần hỏi thì cài rồi tự mở lại,
 *     không thì màn hình chính của app hỏi cài;
 *  2. PC gửi tệp APK sang (PUT /api/update);
 *  3. bấm "Kiểm tra cập nhật" trên TV (hoặc PC gọi POST /api/update).
 * Android chỉ nhận bản ký cùng khóa với bản đang chạy, nên không ai thay được app bằng bản lạ.
 */
object Updater {
    data class Release(val version: String, val code: Int, val url: String, val size: Long, val sha256: String)

    class Fail(val code: String) : Exception(code)

    /** idle | checking | downloading | installing | confirm (TV đang hỏi) | error */
    @Volatile var state = "idle"; private set
    @Volatile var error = ""; private set
    @Volatile var percent = 0; private set
    /** Bản mới hơn đã tìm thấy. */
    @Volatile var latest: Release? = null; private set

    private val pool = Executors.newSingleThreadExecutor { r -> Thread(r, "tdk-update").apply { isDaemon = true } }
    private const val DAY = 20 * 3600_000L
    const val MAX_APK = 200_000_000L

    fun set(s: String, e: String = "") {
        state = s
        error = e
        Store.status()
    }

    private fun ready(ctx: Context) = File(ctx.cacheDir, "update.apk")
    private fun prefs(ctx: Context) = ShareActivity.prefs(ctx)
    val busy get() = state == "checking" || state == "downloading" || state == "installing"

    @Suppress("DEPRECATION")
    private fun codeOf(p: PackageInfo): Long = if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else p.versionCode.toLong()

    fun autoOn(ctx: Context) = prefs(ctx).getBoolean("autoUpdate", true)
    fun setAuto(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean("autoUpdate", on).apply(); Store.status() }

    /** TV cho app tự thay bản mới không hỏi, và app tự mở lại được sau đó (cai-dat.bat cấp sẵn hai quyền này). */
    fun silent(ctx: Context) = Build.VERSION.SDK_INT >= 31 && ctx.packageManager.canRequestPackageInstalls() && Settings.canDrawOverlays(ctx)

    /** Còn thiếu gì để tự cài: "" đủ · old TV dưới Android 12 · install · overlay */
    fun need(ctx: Context) = when {
        Build.VERSION.SDK_INT < 31 -> "old"
        !ctx.packageManager.canRequestPackageInstalls() -> "install"
        !Settings.canDrawOverlays(ctx) -> "overlay"
        else -> ""
    }

    /** Đang có người dùng: tự cài lúc này thì mất số đang gọi, đồng hồ đang chạy, bài đang hát. */
    private val inUse get() = ShareState.busy || KaraokeActivity.visible || Live.busy

    private var okAt = 0L       // lần hỏi được gần nhất; chỉ nhớ trong lúc app chạy nên vừa mở app là hỏi ngay
    private var tryAt = 0L
    @Volatile private var readyCode = 0
    @Volatile private var auto = false
    private val answered = HashSet<Int>()

    /** Hỏi được rồi thì 4 giờ sau hỏi lại; chưa hỏi được (TV vừa bật, chưa có mạng) thì 5 phút sau thử lại. */
    fun due(now: Long, ok: Long, tried: Long) = (ok == 0L || now - ok >= 4 * 3600_000L) && (tried == 0L || now - tried >= 5 * 60_000L)

    /** Bản mới đã tải xong mà TV này phải có người bấm mới cài: màn hình chính hỏi một lần cho mỗi bản. */
    fun waiting(ctx: Context): Release? = latest?.takeIf { state == "idle" && it.code == readyCode && it.code !in answered && autoOn(ctx) && !silent(ctx) }
    fun answer(r: Release) { answered += r.code }

    /** Gọi định kỳ khi app đang mở hoặc đang chạy nền; tự bỏ qua nếu chưa tới hạn hay đang bận. */
    fun tick(ctx: Context) {
        val app = ctx.applicationContext
        if (busy || state == "confirm" || !autoOn(app)) return
        val now = SystemClock.elapsedRealtime()
        val r = latest
        // đã tải sẵn: cài ngay khi rảnh, không đợi lượt hỏi sau
        if (r != null && r.code == readyCode && mayInstall(app, r)) {
            set("installing")
            return pool.execute { quiet(app) { install(app, ready(app), r.code) } }
        }
        if (!due(now, okAt, tryAt)) return
        tryAt = now
        pool.execute {
            quiet(app) {
                val n = check()
                okAt = SystemClock.elapsedRealtime()
                if (n != null) {
                    download(app, n)
                    readyCode = n.code
                }
                set("idle")
            }
        }
    }

    /** Việc ngầm: lỗi thì không làm phiền, lần sau thử lại. */
    private fun quiet(ctx: Context, f: () -> Unit) = try { f() } catch (e: Exception) {
        Log.i("tDesKit", "update: $e")
        okAt = 0
        set("idle")
    }

    /** Không chen vào lúc đang chiếu, hát, có sự kiện hay đang khóa TV; mỗi bản chỉ tự cài một lần mỗi ngày, hỏng thì thôi. */
    private fun mayInstall(ctx: Context, r: Release): Boolean {
        if (!silent(ctx) || inUse || Family.timeOn && Family.clock.reason(System.currentTimeMillis()).isNotEmpty()) return false
        val p = prefs(ctx)
        return p.getInt("updateCode", 0) != r.code || System.currentTimeMillis() - p.getLong("updateAt", 0) !in 0 until DAY
    }

    /** Người dùng (hoặc PC) yêu cầu: hỏi bản mới, tải về, cài. */
    fun now(ctx: Context) {
        val app = ctx.applicationContext
        if (busy) return
        set("checking")
        pool.execute {
            guard {
                val r = check()
                if (r == null) set("error", "latest")
                else {
                    download(app, r)
                    install(app, ready(app))
                }
            }
        }
    }

    /** Cài tệp PC vừa gửi sang. Kiểm tệp ngay (báo lỗi cho PC), cài ở luồng nền. */
    fun fromPc(ctx: Context, tmp: File) {
        val app = ctx.applicationContext
        if (busy) throw Fail("busy")
        verify(app, tmp)
        Store.move(tmp, ready(app))
        set("installing")
        pool.execute { guard { install(app, ready(app)) } }
    }

    private fun guard(f: () -> Unit) = try {
        f()
    } catch (e: Fail) {
        set("error", e.code)
    } catch (e: Exception) {
        Log.w("tDesKit", "update", e)
        set("error", if (state == "installing") "install" else "net")
    }

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 60_000
        c.setRequestProperty("User-Agent", "tDesKit-TV/${BuildConfig.VERSION_NAME}")
        if (c.responseCode != 200) {
            c.disconnect()
            throw Fail(if (c.responseCode == 404) "none" else "net")
        }
        return c
    }

    private fun check(): Release? {
        val c = open(BuildConfig.UPDATE_URL)
        val r = try {
            parse(c.inputStream.readAtMost(200_000).toString(Charsets.UTF_8))
        } finally {
            c.disconnect()
        }
        latest = r.takeIf { it.code > BuildConfig.VERSION_CODE }
        return latest
    }

    private fun InputStream.readAtMost(max: Int): ByteArray {
        val o = java.io.ByteArrayOutputStream()
        val b = ByteArray(8192)
        while (true) {
            val n = read(b)
            if (n < 0) return o.toByteArray()
            o.write(b, 0, n)
            if (o.size() > max) throw Fail("net")
        }
    }

    fun parse(text: String): Release {
        val j = JSONObject(text)
        val a = j.getJSONArray("assets").getJSONObject(0)
        val r = Release(j.getString("version"), j.getInt("code"), a.getString("url"), a.getLong("size"), a.getString("sha256").lowercase())
        require(r.sha256.length == 64 && r.size in 1..MAX_APK) { "manifest" }
        return r
    }

    private fun sha256(f: File): String {
        val d = MessageDigest.getInstance("SHA-256")
        val b = ByteArray(65536)
        f.inputStream().use { while (true) { val n = it.read(b); if (n < 0) break; d.update(b, 0, n) } }
        return Crypt.hex(d.digest())
    }

    private fun download(ctx: Context, r: Release) {
        val to = ready(ctx)
        if (to.length() == r.size && sha256(to) == r.sha256) return
        if (ctx.cacheDir.usableSpace < r.size * 3) throw Fail("disk")
        percent = 0
        set("downloading")
        val tmp = File(ctx.cacheDir, "update.tmp")
        val c = open(r.url)
        try {
            var got = 0L
            c.inputStream.use { i ->
                tmp.outputStream().use { o ->
                    val b = ByteArray(65536)
                    while (true) {
                        val n = i.read(b)
                        if (n < 0) break
                        got += n
                        if (got > r.size) throw Fail("file")
                        o.write(b, 0, n)
                        val p = (got * 100 / r.size).toInt()
                        if (p / 10 != percent / 10) { percent = p; Store.status() } else percent = p
                    }
                }
            }
            if (got != r.size || sha256(tmp) != r.sha256) throw Fail("file")
            verify(ctx, tmp)
            Store.move(tmp, to)
        } finally {
            c.disconnect()
            tmp.delete()
        }
    }

    /** Đúng app này, mới hơn, cùng khóa ký – để báo lý do rõ ràng; Android vẫn tự kiểm lại khi cài. */
    @Suppress("DEPRECATION")
    private fun verify(ctx: Context, f: File) {
        val pm = ctx.packageManager
        val a = pm.getPackageArchiveInfo(f.path, PackageManager.GET_SIGNATURES) ?: throw Fail("file")
        if (a.packageName != ctx.packageName) throw Fail("app")
        if (codeOf(a) <= BuildConfig.VERSION_CODE) throw Fail("old")
        val me = pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNATURES).signatures
        val his = a.signatures
        if (me != null && !his.isNullOrEmpty() && me.toSet() != his.toSet()) throw Fail("key")
    }

    /** [autoCode] khác 0: app tự cài, không phải người dùng bấm. */
    private fun install(ctx: Context, f: File, autoCode: Int = 0) {
        set("installing")
        auto = autoCode != 0
        if (auto) prefs(ctx).edit().putInt("updateCode", autoCode).putLong("updateAt", System.currentTimeMillis()).commit()
        // mở lại đúng màn hình đang chiếu sau khi thay bản
        prefs(ctx).edit().putBoolean("reopen", WebServer.active).commit()
        val pi = ctx.packageManager.packageInstaller
        pi.mySessions.forEach { runCatching { pi.abandonSession(it.sessionId) } }
        val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        p.setAppPackageName(ctx.packageName)
        p.setSize(f.length())
        if (Build.VERSION.SDK_INT >= 31) p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = pi.createSession(p)
        pi.openSession(id).use { s ->
            s.openWrite("app", 0, f.length()).use { o ->
                f.inputStream().use { it.copyTo(o, 65536) }
                s.fsync(o)
            }
            val i = Intent(ctx, UpdateReceiver::class.java).setAction(UpdateReceiver.RESULT)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            s.commit(PendingIntent.getBroadcast(ctx, id, i, flags).intentSender)
        }
    }

    /** TV vẫn đòi hỏi dù đã đủ quyền: chỉ hiện hộp hỏi khi app đang mở, không nhảy ra giữa lúc xem phim. */
    fun mayAsk() = !auto || WebServer.active

    fun message(code: String) = when (code) {
        "latest" -> R.string.up_latest
        "none" -> R.string.up_none
        "net" -> R.string.up_net
        "disk" -> R.string.up_disk
        "file" -> R.string.up_file
        "app", "key" -> R.string.up_key
        "old" -> R.string.up_old
        "cancelled" -> R.string.up_cancelled
        "blocked" -> R.string.up_blocked
        else -> R.string.up_install
    }

    /** App hiện lại trên cùng tức là hộp hỏi của TV đã đóng (bấm Quay lại ở đó thì Android không báo kết quả). */
    fun shown() { if (state == "confirm") set("idle") }

    /** Dọn tệp đã cài xong. */
    fun clean(ctx: Context) {
        val f = ready(ctx)
        if (!f.exists()) return
        pool.execute {
            val a = ctx.packageManager.getPackageArchiveInfo(f.path, 0)
            if (a == null || codeOf(a) <= BuildConfig.VERSION_CODE) f.delete()
        }
    }
}

/** Kết quả cài đặt, và mở lại app sau khi đã thay bản mới. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        if (i.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val p = ShareActivity.prefs(ctx)
            if (p.getBoolean("reopen", false)) {
                p.edit().remove("reopen").apply()
                // Android 10+ chỉ cho mở khi app có quyền hiện trên app khác; không có thì người dùng tự mở
                runCatching {
                    ctx.startActivity(Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            return
        }
        if (i.action != RESULT) return
        when (val st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val ask = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (!Updater.mayAsk()) return Updater.set("idle")
                Updater.set("confirm")
                if (runCatching { ctx.startActivity(ask!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure) Updater.set("error", "install")
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.set("idle")
            else -> {
                Log.w("tDesKit", "install $st ${i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                Updater.set("error", when (st) {
                    PackageInstaller.STATUS_FAILURE_ABORTED -> "cancelled"
                    PackageInstaller.STATUS_FAILURE_BLOCKED -> "blocked"
                    PackageInstaller.STATUS_FAILURE_CONFLICT -> "key"
                    PackageInstaller.STATUS_FAILURE_STORAGE -> "disk"
                    else -> "install"
                })
            }
        }
    }

    companion object { const val RESULT = "net.tinsoftware.tdeskit.INSTALL_RESULT" }
}
