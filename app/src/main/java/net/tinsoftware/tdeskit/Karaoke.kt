package net.tinsoftware.tdeskit

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView

/**
 * Hát karaoke: mở Phòng hát của tKaraokeList ở chế độ TV. Trang tự mở phòng và hiện mã QR để điện thoại quét chọn bài,
 * tự lo phím mũi tên / OK; app lo nút Back (hàm tvBack của trang), phím phát nhạc và báo lỗi khi không mở được.
 */
class KaraokeActivity : ServedActivity() {
    override val status get() = false
    private lateinit var ui: Ui
    private lateinit var root: FrameLayout
    private lateinit var note: TextView
    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    /** Đang hiện lời báo lỗi: OK để thử lại, Back để thoát. */
    private var failed = false

    companion object {
        /** Đang hát thì màn hình tTVKit không tự chen lên. */
        @Volatile
        var visible = false
            private set

        /** Trang chính được phép mở trong app; mọi địa chỉ khác bị chặn. */
        fun allowed(url: Uri): Boolean {
            val home = Uri.parse(BuildConfig.KARAOKE_URL)
            return url.scheme == home.scheme && url.host == home.host && url.port == home.port
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ui = Ui(this)
        root = FrameLayout(this).apply { setBackgroundColor(0xFF0F172A.toInt()) }
        note = ui.text(38, ui.bold).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.3f); ui.px(260).let { setPadding(it, 0, it, 0) } }
        root.addView(note, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        open()
    }

    override fun render() = Unit   // đổi cấu hình tTVKit không ảnh hưởng màn hình này

    override fun onResume() {
        super.onResume()
        visible = true
    }

    override fun onPause() {
        visible = false
        super.onPause()
    }

    /** Rời màn hình thì tắt hẳn tiếng; mở lại, trang tự vào lại phòng cũ (còn giữ trong một giờ). */
    override fun onStop() {
        close()
        super.onStop()
        finish()
    }

    private fun open() {
        close()
        failed = false
        say(R.string.kara_opening)
        // khởi tạo WebView lần đầu mất vài giây trên TV yếu: để dòng chữ kịp vẽ lên trước
        main.postDelayed(::load, 150)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun load() {
        // nhiều TV không có WebView: khởi tạo là lỗi ngay
        val w = runCatching { WebView(this) }.getOrNull() ?: return fail(R.string.kara_no_web)
        web = w
        w.visibility = View.INVISIBLE   // giữ dòng "Đang mở…" tới khi trang sẵn sàng
        w.setBackgroundColor(Color.BLACK)
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            // cỡ chữ hệ thống phóng to sẽ làm vỡ khung phòng hát
            textZoom = 100
            userAgentString = "$userAgentString tDesKitTV/${BuildConfig.VERSION_NAME}"
        }
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.isForMainFrame && !allowed(r.url)

            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                if (r.isForMainFrame) fail(R.string.kara_net)
            }

            override fun onReceivedHttpError(v: WebView, r: WebResourceRequest, e: WebResourceResponse) {
                if (r.isForMainFrame) fail(R.string.kara_net)
            }

            override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean {
                fail(R.string.kara_memory)
                return true
            }
        }
        root.addView(w, FrameLayout.LayoutParams(-1, -1))
        w.requestFocus()
        w.loadUrl(BuildConfig.KARAOKE_URL)
        ready(w, 0)
    }

    /** Trang chạy được thì có hàm tvBack; TV quá chậm hoặc WebView quá cũ thì mãi không có. */
    private fun ready(w: WebView, tries: Int) {
        main.postDelayed({
            if (web === w && !failed) w.evaluateJavascript("typeof window.tvBack") {
                if (web !== w || failed) return@evaluateJavascript
                if (it == "\"function\"") {
                    note.visibility = View.GONE
                    w.visibility = View.VISIBLE
                    w.requestFocus()
                } else if (tries < 60) ready(w, tries + 1) else fail(R.string.kara_old)
            }
        }, 1000)
    }

    private fun say(text: Int) {
        note.setText(text)
        note.visibility = View.VISIBLE
    }

    private fun fail(text: Int) {
        failed = true
        close()
        note.text = getString(text) + "\n\n" + getString(R.string.kara_again)
        note.visibility = View.VISIBLE
    }

    private fun close() {
        main.removeCallbacksAndMessages(null)
        web?.let { web = null; root.removeView(it); it.destroy() }
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val js = when (e.keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> "kr-pause"
            KeyEvent.KEYCODE_MEDIA_NEXT -> "kr-next"
            else -> null
        }
        val w = web
        if (js != null && w != null) {
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) w.evaluateJavascript("document.getElementById('$js')?.click()", null)
            return true
        }
        if (failed && (e.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || e.keyCode == KeyEvent.KEYCODE_ENTER)) {
            if (e.action == KeyEvent.ACTION_UP) open()
            return true
        }
        return super.dispatchKeyEvent(e)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val w = web
        if (w == null || w.visibility != View.VISIBLE) return finish()
        w.evaluateJavascript("window.tvBack()") { if (web === w && it != "true") ask() }
    }

    private fun ask() {
        AlertDialog.Builder(this).setTitle(R.string.kara_exit).setMessage(R.string.kara_exit_hint)
            .setPositiveButton(R.string.kara_leave) { _, _ -> finish() }
            .setNegativeButton(R.string.kara_stay, null).show()
    }
}
