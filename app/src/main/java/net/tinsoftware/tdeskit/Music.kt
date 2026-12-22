package net.tinsoftware.tdeskit

import android.content.Context
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File

/** Nhạc nền lặp lại. Sửa màn hình là SaverView dựng lại, nên nhạc nằm ở đây để không bị phát lại từ đầu. Chỉ gọi trên luồng giao diện. */
object Music {
    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var list = emptyList<File>()
    private var key = ""
    private var index = 0
    private var fails = 0
    private var volume = 1f
    private var am: AudioManager? = null
    private val stopper = Runnable { close() }
    private val focus = AudioManager.OnAudioFocusChangeListener { f ->
        runCatching { if (f == AudioManager.AUDIOFOCUS_GAIN) player?.start() else if (f != AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) player?.pause() }
    }

    fun play(ctx: Context, files: List<File>, percent: Int) {
        main.removeCallbacks(stopper)
        if (files.isEmpty()) return close()
        volume = (percent / 100f).let { it * it }   // tai nghe theo thang log
        val k = files.joinToString("|") { "${it.name} ${it.length()} ${it.lastModified()}" }
        if (k == key) { runCatching { player?.setVolume(volume, volume) }; return }
        close()
        key = k
        list = files
        index = 0
        fails = 0
        am = ctx.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        @Suppress("DEPRECATION") am?.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        open()
    }

    /** Màn hình đóng: chờ một chút, vì có thể chỉ là đang dựng lại. */
    fun release() {
        main.removeCallbacks(stopper)
        main.postDelayed(stopper, 1200)
    }

    private fun open() {
        if (fails >= list.size) return
        val mp = MediaPlayer()
        player = mp
        val next = { ok: Boolean -> if (player === mp) { fails = if (ok) 0 else fails + 1; index = (index + 1) % list.size; mp.release(); player = null; open() } }
        try {
            mp.setDataSource(list[index].path)
            mp.setVolume(volume, volume)
            mp.isLooping = list.size == 1
            mp.setOnPreparedListener { fails = 0; it.start() }
            mp.setOnCompletionListener { next(true) }
            mp.setOnErrorListener { _, w, e -> Log.w("tDesKit", "music $w $e"); main.post { next(false) }; true }
            mp.prepareAsync()
        } catch (e: Exception) {
            Log.w("tDesKit", "music: $e")
            main.post { next(false) }
        }
    }

    private fun close() {
        key = ""
        list = emptyList()
        player?.let { mp -> player = null; runCatching { mp.release() } }
        @Suppress("DEPRECATION") am?.abandonAudioFocus(focus)
        am = null
    }
}
