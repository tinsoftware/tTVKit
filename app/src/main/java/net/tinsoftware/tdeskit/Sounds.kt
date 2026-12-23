package net.tinsoftware.tdeskit

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Tiếng tách khi quay, nhạc mừng, chuông gọi số – tự tổng hợp, không kèm tệp âm thanh của ai. */
object Sounds {
    private var pool: SoundPool? = null
    private val ids = HashMap<String, Int>()

    fun init(ctx: Context) {
        if (pool != null) return
        val p = SoundPool.Builder().setMaxStreams(6)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
        pool = p
        val dir = File(ctx.cacheDir, "snd").apply { mkdirs() }
        Thread {
            for (n in listOf("tick", "win", "ding", "end")) runCatching {
                val f = File(dir, "$n-1.wav")
                if (!f.exists()) f.writeBytes(wav(make(n)))
                val id = p.load(f.path, 1)
                Handler(Looper.getMainLooper()).post { ids[n] = id }
            }
        }.start()
    }

    fun play(n: String, v: Float = 1f) { ids[n]?.let { pool?.play(it, v, v, 1, 0, 1f) } }

    private const val RATE = 22050

    /** (tần số, bắt đầu, dài, độ lớn) */
    private fun make(n: String): ShortArray {
        val notes = when (n) {
            "tick" -> listOf(floatArrayOf(1900f, 0f, .03f, .5f), floatArrayOf(950f, 0f, .03f, .4f))
            "ding" -> listOf(floatArrayOf(659.3f, 0f, .9f, .5f), floatArrayOf(523.3f, .42f, 1.2f, .5f))
            "end" -> List(3) { floatArrayOf(880f, it * .35f, .5f, .6f) }
            else -> listOf(523.3f, 659.3f, 784f).mapIndexed { i, f -> floatArrayOf(f, i * .14f, .45f, .4f) } +
                listOf(523.3f, 659.3f, 784f, 1046.5f).map { floatArrayOf(it, .44f, 2f, .3f) }
        }
        val out = FloatArray(((notes.maxOf { it[1] + it[2] } + .05f) * RATE).toInt())
        for ((f, at, len, vol) in notes) {
            val s0 = (at * RATE).toInt()
            for (i in 0 until (len * RATE).toInt()) {
                val t = i / RATE.toFloat()
                val env = minOf(1f, t / .004f) * exp(-4.5f * t / len) * minOf(1f, (len - t) / .01f)
                val w = 2 * PI * f * t
                out[s0 + i] += (vol * env * (sin(w) + .35 * sin(2 * w) + .12 * sin(3 * w)) / 1.3).toFloat()
            }
        }
        return ShortArray(out.size) { (out[it].coerceIn(-1f, 1f) * 32000).toInt().toShort() }
    }

    private fun wav(s: ShortArray): ByteArray {
        val b = java.nio.ByteBuffer.allocate(44 + s.size * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + s.size * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(s.size * 2)
        s.forEach { b.putShort(it) }
        return b.array()
    }
}

/** Đọc số bằng giọng có sẵn trên TV. Nhiều TV không có giọng tiếng Việt: khi đó chỉ có tiếng chuông, và PC báo cho người dùng biết. */
object Voice {
    /** "" chưa biết · ok · nolang (thiếu giọng của ngôn ngữ đang dùng) · none (TV không có bộ đọc) */
    @Volatile var state = ""; private set
    private var tts: TextToSpeech? = null
    private var ready = false
    private var waiting: String? = null

    /** Gọi trên luồng giao diện. */
    fun init(ctx: Context, en: Boolean) {
        if (tts == null) {
            tts = TextToSpeech(ctx.applicationContext) { r ->
                ready = r == TextToSpeech.SUCCESS
                if (ready) lang(en) else state = "none"
                waiting?.let { waiting = null; say(it) }
            }
        } else if (ready) lang(en)
    }

    private fun lang(en: Boolean) {
        val r = runCatching { tts?.setLanguage(if (en) Locale.US else Locale("vi", "VN")) }.getOrNull() ?: TextToSpeech.LANG_NOT_SUPPORTED
        state = if (r >= TextToSpeech.LANG_AVAILABLE) "ok" else "nolang"
    }

    fun say(text: String) {
        // bộ đọc còn đang khởi động (lần gọi đầu): đọc ngay khi xong
        if (state.isEmpty()) { waiting = text; return }
        if (state != "ok") return
        tts?.setSpeechRate(.92f)
        // đọc hai lần cho người ở xa kịp nghe
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "a")
        tts?.playSilentUtterance(500, TextToSpeech.QUEUE_ADD, "b")
        tts?.speak(text, TextToSpeech.QUEUE_ADD, null, "c")
    }
}
