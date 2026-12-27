package net.tinsoftware.tdeskit

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.CopyOnWriteArraySet
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Live.init(this)
        Updater.clean(this)
        AutoShow.start(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: android.app.Activity, b: android.os.Bundle?) {}
            override fun onActivityStarted(a: android.app.Activity) { open++ }
            override fun onActivityResumed(a: android.app.Activity) {}
            override fun onActivityPaused(a: android.app.Activity) {}
            override fun onActivityStopped(a: android.app.Activity) { open-- }
            override fun onActivitySaveInstanceState(a: android.app.Activity, b: android.os.Bundle) {}
            override fun onActivityDestroyed(a: android.app.Activity) {}
        })
        Family.init(this)
    }

    companion object {
        private var open = 0
        /** Một màn hình của app này đang hiện. */
        val visible get() = open > 0
    }
}

/** Nơi giữ cấu hình, logo, ảnh / video nền (bộ nhớ riêng của app). Đổi gì thì báo màn hình đang mở vẽ lại. */
object Store {
    private lateinit var dir: File
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    @Volatile
    lateinit var config: Config
        private set

    /** Cấu hình đang phải hiện lúc này: [config] hoặc bản đổi theo lịch phát. */
    val shown: Config get() = config.let { Schedule.apply(it, Schedule.now(it, java.util.Calendar.getInstance())) }

    val media get() = File(dir, "media")
    val logo get() = File(dir, "logo.png")
    val music get() = File(dir, "music")

    /** Đã soạn hoặc nhận màn hình tTVKit ít nhất một lần. */
    val configured get() = File(dir, "config.json").exists()

    fun init(ctx: Context) {
        dir = File(ctx.filesDir, "brand").apply { mkdirs() }
        media.mkdirs()
        music.mkdirs()
        dir.listFiles { f -> f.name.startsWith("tmp-") }?.forEach { it.deleteRecursively() }
        config = Config.from(runCatching { JSONObject(File(dir, "config.json").readText()) }.getOrDefault(JSONObject()))
    }

    @Synchronized
    fun save(c: Config) {
        val tmp = tmpFile()
        tmp.writeText(c.toJson().toString(1))
        move(tmp, File(dir, "config.json"))
        config = c
        changed()
    }

    fun listen(l: () -> Unit) { listeners += l }
    fun unlisten(l: () -> Unit) { listeners -= l }
    fun changed() { main.post { listeners.forEach { it() } } }

    // Tình trạng app (cập nhật, mã PIN, ghép máy): chỉ bảng chọn cần vẽ lại. Báo chung với hồ sơ thì tTVKit dựng lại từ đầu, video đang chiếu bị quay về đầu.
    private val watchers = CopyOnWriteArraySet<() -> Unit>()
    fun watch(l: () -> Unit) { watchers += l }
    fun unwatch(l: () -> Unit) { watchers -= l }
    fun status() { main.post { watchers.forEach { it() } } }

    fun mediaFiles(): List<File> =
        media.listFiles { f -> kind(f.name) != null }?.sortedBy { it.name.lowercase() } ?: emptyList()

    fun kind(name: String): String? = when (name.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg", "png", "webp" -> "image"
        "mp4", "webm", "mkv", "mov", "m4v" -> "video"
        else -> null
    }

    fun songs(): List<File> = music.listFiles { f -> isSong(f.name) }?.sortedBy { it.name.lowercase() } ?: emptyList()

    private fun isSong(name: String) = name.substringAfterLast('.', "").lowercase() in listOf("mp3", "m4a", "aac", "ogg", "opus", "flac", "wav")

    /** Tên tệp an toàn (không đường dẫn, không ký tự lạ); null nếu không phải ảnh / video. */
    fun safeName(name: String, song: Boolean = false): String? {
        val base = name.substringAfterLast('/').substringAfterLast('\\')
        val clean = base.replace(Regex("[^\\p{L}\\p{N}._ -]"), "_").trimStart('.', ' ').takeLast(100)
        return if ((if (song) !isSong(clean) else kind(clean) == null) || clean.substringBeforeLast('.').isBlank()) null else clean
    }

    fun tmpFile() = File(dir, "tmp-" + UUID.randomUUID())

    fun move(from: File, to: File) {
        if (!from.renameTo(to)) {
            to.delete()
            check(from.renameTo(to)) { "rename" }
        }
    }

    fun usable() = dir.usableSpace

    /** Hồ sơ .zip: config.json + logo.png + media/. Không kèm địa chỉ đồng bộ của riêng TV này. */
    fun export(out: OutputStream) {
        val z = ZipOutputStream(out.buffered(65536))
        z.setLevel(0)   // ảnh, video, nhạc đã nén sẵn. Không đổi mức giữa chừng: zlib của Android ghi ra tệp hỏng
        z.putNextEntry(ZipEntry("config.json"))
        z.write(config.toJson().apply { remove("syncUrl"); put("songs", songs().size) }.toString(1).toByteArray())
        z.closeEntry()
        fun add(f: File, name: String) {
            z.putNextEntry(ZipEntry(name))
            f.inputStream().use { it.copyTo(z, 65536) }
            z.closeEntry()
        }
        if (logo.exists()) add(logo, "logo.png")
        if (config.occasion.isNotEmpty() && before.exists()) add(before, "before.json")
        mediaFiles().forEach { add(it, "media/" + it.name) }
        songs().forEach { add(it, "music/" + it.name) }
        z.finish()
        z.flush()
    }

    /** Nhập hồ sơ: giải nén đủ vào thư mục tạm rồi mới thay – hồ sơ hỏng thì giữ nguyên bản đang dùng. Chỉ khóa lúc thay, không khóa lúc chờ mạng. */
    fun import(input: InputStream) {
        val tmp = tmpFile().apply { mkdirs() }
        try {
            val tm = File(tmp, "media").apply { mkdirs() }
            val ts = File(tmp, "music").apply { mkdirs() }
            var cfg: JSONObject? = null
            var total = 0L
            fun copy(zin: InputStream, to: File) = to.outputStream().use { o ->
                val buf = ByteArray(65536)
                while (true) {
                    val n = zin.read(buf)
                    if (n < 0) break
                    total += n
                    require(total <= MAX_PROFILE && usable() > MIN_FREE) { "too large" }
                    o.write(buf, 0, n)
                }
            }
            ZipInputStream(input).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (e.isDirectory) continue
                    when {
                        e.name == "config.json" -> {
                            val f = File(tmp, "c")
                            copy(z, f)
                            require(f.length() < 1_000_000) { "config" }
                            cfg = JSONObject(f.readText())
                        }
                        e.name == "before.json" -> copy(z, File(tmp, "before.json"))
                        e.name == "logo.png" -> copy(z, File(tmp, "logo.png"))
                        e.name.startsWith("media/") -> safeName(e.name)?.let { copy(z, File(tm, it)) }
                        e.name.startsWith("music/") -> safeName(e.name, true)?.let { copy(z, File(ts, it)) }
                    }
                }
            }
            swap(requireNotNull(cfg) { "config.json" }, tmp, tm, ts)
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Synchronized
    private fun swap(c: JSONObject, tmp: File, tm: File, ts: File) {
        c.put("syncUrl", config.syncUrl)
        // hồ sơ soạn trên PC chưa lấy danh sách app: giữ các app đã chọn trên TV này
        if (!c.has("homeApps")) c.put("homeApps", org.json.JSONArray(config.homeApps))
        logo.delete()
        File(tmp, "logo.png").let { if (it.exists()) move(it, logo) }
        media.deleteRecursively()
        move(tm, media)
        // hồ sơ của tDesKit bản chưa biết nhạc (không ghi số bài): giữ nhạc đang có trên TV
        if (ts.list().isNullOrEmpty() && !c.has("songs")) { if (!c.has("music")) c.put("music", config.music).put("musicVol", config.musicVol) }
        else { music.deleteRecursively(); move(ts, music) }
        before.delete()
        // màn hình trước khi dùng mẫu dịp lễ, để bỏ mẫu trên TV vẫn về đúng
        File(tmp, "before.json").let { f -> if (f.length() in 1..100_000 && runCatching { JSONObject(f.readText()) }.isSuccess) move(f, before) }
        own = null   // hồ sơ mới: bản tự chỉnh cũ không còn đúng
        save(Config.from(c))
    }

    /** Cách bày người dùng tự chỉnh, để bấm trái / phải trên remote quay về được sau khi xem các bố cục mẫu. */
    var own: Preset?
        get() = runCatching { Preset.own(Config.from(JSONObject(File(logo.parentFile, "own.json").readText()))) }.getOrNull()
        set(v) { runCatching { File(logo.parentFile, "own.json").let { if (v == null) it.delete() else it.writeText(v.toJson().toString()) } } }

    private val before get() = File(logo.parentFile, "before.json")

    /** Dùng / bỏ ([id] rỗng) mẫu dịp lễ. Màn hình trước đó được nhớ, đổi qua lại giữa các mẫu vẫn nhớ đúng bản gốc. */
    @Synchronized
    fun occasion(id: String) {
        val o = Occasion.ALL.find { it.id == id }
        if (o != null) {
            if (config.occasion.isEmpty()) before.writeText(Occasion.keep(config).toString())
            save(o.apply(config))
        } else if (config.occasion.isNotEmpty()) {
            save(Occasion.off(config, runCatching { JSONObject(before.readText()) }.getOrNull()))
            before.delete()
        }
    }

    const val MAX_PROFILE = 2_000_000_000L
    const val MIN_FREE = 200_000_000L
}
