package net.tinsoftware.tdeskit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.max

/** Nền chuyển màu hoặc trình chiếu ảnh / video. [big] = bố cục video: không làm tối, có thể mở tiếng, video khác tỉ lệ thì giữ đủ khung. */
@SuppressLint("ViewConstructor")
class BackgroundView(ctx: Context, private val c: Config, files: List<File>, private val big: Boolean = false,
    /** ô video của widget: nền đen, không lớp phủ. */ private val clip: Boolean = false, private val sound: Boolean = big && c.videoSound) : FrameLayout(ctx) {
    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newSingleThreadExecutor()
    private val ui = Ui(ctx)
    private var list = if (c.shuffle) files.shuffled() else files
    private var index = -1
    private var fails = 0
    private var current: View? = null
    private var player: MediaPlayer? = null
    private var surface: SurfaceTexture? = null
    private var alive = true

    init {
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor(c.color1), Color.parseColor(c.color2)),
        )
        if (clip) setBackgroundColor(Color.BLACK)
        if (c.bgMode != "media" && !big) list = emptyList()
        if (list.isEmpty() && c.bgStyle != "plain") pattern()
        val dim = View(ctx)
        if (list.isNotEmpty() && !clip) {
            // lớp phủ tối để chữ luôn đọc được trên ảnh sáng: đều cả khung + đậm hơn ở mép trên / dưới
            val a = if (big) 0 else c.dim * 255 / 100
            val edge = (a + 90).coerceAtMost(225) shl 24
            dim.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, if (big) intArrayOf(0, 0, 0, 0xCC000000.toInt()) else intArrayOf(edge, a shl 24, edge))
        }
        addView(dim, LayoutParams(-1, -1))
        if (list.isNotEmpty()) next()
    }

    private fun pattern() {
        val w = minOf(ui.width, 1920)
        val h = Math.round(ui.height * (w / ui.width.toFloat()))
        fun put(b: android.graphics.Bitmap) = ImageView(context).also {
            it.scaleType = ImageView.ScaleType.FIT_XY
            it.setImageBitmap(b)
            addView(it, 0, LayoutParams(-1, -1))
        }
        BackImage.cached(c, w, h)?.let { put(it); return }
        pool.execute {
            val b = runCatching { BackImage.make(c, w, h) }.getOrNull() ?: return@execute
            main.post { if (alive) put(b).apply { alpha = 0f; animate().alpha(1f).setDuration(500).start() } }
        }
    }

    private fun next() {
        if (!alive || list.isEmpty()) return
        if (fails >= list.size) {
            // tệp nào cũng lỗi: nghỉ rồi thử lại (bộ giải mã có thể đang bị app khác giữ), không bỏ hẳn
            fails = 0
            main.postDelayed(::next, 60_000)
            return
        }
        index = (index + 1) % list.size
        val f = list[index]
        if (Store.kind(f.name) == "video") video(f) else image(f)
    }

    private fun failed() {
        fails++
        main.postDelayed(::next, 300)
    }

    private fun image(f: File) {
        pool.execute {
            val bmp = Ui.decode(f, ui.width, ui.height)
            main.post {
                if (!alive) return@post
                if (bmp == null) return@post failed()
                fails = 0
                val v = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setImageBitmap(bmp)
                }
                show(v)
                if (c.motion) zoom(v, 1.09f)
                if (list.size > 1) main.postDelayed(::next, c.slideSec * 1000L)
            }
        }
    }

    /** Phóng chậm; chỉ có một ảnh thì phóng ra rồi thu vào mãi, không đứng yên sau lượt đầu. */
    private fun zoom(v: View, to: Float) {
        v.animate().scaleX(to).scaleY(to).setInterpolator(LinearInterpolator()).setDuration(c.slideSec * 1000L + FADE)
            .withEndAction { if (alive && list.size == 1) zoom(v, if (to > 1f) 1f else 1.09f) }.start()
    }

    private fun video(f: File) {
        val tv = TextureView(context)
        var done = false
        fun finish(ok: Boolean) {
            if (done || !alive) return
            done = true
            if (ok) return next()
            // chưa lên hình lần nào thì gỡ lớp này, không để chồng dần sau mỗi vòng phát
            if (tv !== current) main.post { removeView(tv) }
            failed()
        }
        tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                release()
                val mp = MediaPlayer()
                player = mp
                surface = st
                try {
                    mp.setDataSource(f.path)
                    mp.setSurface(Surface(st))
                    (if (sound) 1f else 0f).let { v -> mp.setVolume(v, v) }
                    mp.isLooping = list.size == 1
                    mp.setOnVideoSizeChangedListener { _, vw, vh -> crop(tv, vw, vh) }
                    mp.setOnPreparedListener {
                        fails = 0
                        it.start()
                        fadeOthers(tv)
                    }
                    mp.setOnCompletionListener { finish(true) }
                    mp.setOnErrorListener { _, _, _ -> finish(false); true }
                    mp.prepareAsync()
                } catch (e: Exception) {
                    finish(false)
                }
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                runCatching { player?.let { crop(tv, it.videoWidth, it.videoHeight) } }
            }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                release(st)
                return false   // tự giải phóng sau khi trình phát đã đóng
            }
        }
        // TextureView chỉ có khung hình khi đã gắn vào cây; để trong suốt tới lúc phát được
        tv.alpha = 0f
        addView(tv, childCount - 1, LayoutParams(-1, -1))
    }

    private fun crop(v: TextureView, vw: Int, vh: Int) {
        if (vw <= 0 || vh <= 0 || v.width <= 0) return
        val r = vw / vh.toFloat() / (v.width / v.height.toFloat())
        val full = big && (r < .8f || r > 1.25f)
        val s = if (full) minOf(v.width / vw.toFloat(), v.height / vh.toFloat()) else max(v.width / vw.toFloat(), v.height / vh.toFloat())
        v.setTransform(Matrix().apply {
            setScale(vw * s / v.width, vh * s / v.height, v.width / 2f, v.height / 2f)
        })
    }

    private fun show(v: View) {
        v.alpha = 0f
        addView(v, childCount - 1, LayoutParams(-1, -1))
        fadeOthers(v)
    }

    private fun fadeOthers(v: View) {
        val old = current
        current = v
        // không dùng v.animate(): bộ đó còn giữ việc phóng ảnh, đặt chung thì lệnh sau đè lệnh trước
        android.animation.ObjectAnimator.ofFloat(v, View.ALPHA, 1f).setDuration(FADE).start()
        main.postDelayed({ old?.let { it.animate().cancel(); removeView(it) } }, FADE)
    }

    /** Đóng trình phát có thể mất vài giây trên TV yếu – làm ở luồng nền để không khựng giao diện. */
    private fun release(st: SurfaceTexture? = null) {
        val mp = if (st == null || st === surface) player.also { player = null } else null
        mp?.setOnCompletionListener(null)
        mp?.setOnErrorListener(null)
        mp?.setOnPreparedListener(null)
        if (mp == null && st == null) return
        closer.execute {
            runCatching { mp?.release() }
            runCatching { st?.release() }
        }
    }

    fun stop() {
        alive = false
        main.removeCallbacksAndMessages(null)
        for (i in 0 until childCount) getChildAt(i).animate().cancel()
        release()
        pool.shutdownNow()
    }

    private companion object {
        const val FADE = 1200L
        val closer = Executors.newSingleThreadExecutor { r -> Thread(r, "tTVKit-close").apply { isDaemon = true } }
    }
}
