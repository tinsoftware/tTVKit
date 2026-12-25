package net.tinsoftware.tdeskit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

/** Trình phát nhúng chính thức của YouTube, lặp lại một video. Điều khoản của YouTube không cho phủ gì lên trình phát – chữ phải nằm ngoài khung này. */
@SuppressLint("ViewConstructor", "SetJavaScriptEnabled")
class YoutubeView(ctx: Context, ui: Ui, id: String, sound: Boolean, en: Boolean, small: Boolean = false) : FrameLayout(ctx) {
    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private val note = ui.text(if (small) 20 else 34, ui.bold).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.2f); ui.px(if (small) 16 else 120).let { setPadding(it, 0, it, 0) } }

    init {
        setBackgroundColor(Color.BLACK)
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS   // remote vẫn điều khiển tTVKit
        fun say(vi: String, e: String) { note.text = if (en) e else vi; note.visibility = VISIBLE }
        // nhiều TV không có WebView: khởi tạo là lỗi ngay
        val w = runCatching { WebView(ctx) }.getOrNull()
        web = w
        if (w != null) {
            w.setBackgroundColor(Color.BLACK)
            w.settings.javaScriptEnabled = true
            w.settings.mediaPlaybackRequiresUserGesture = false
            w.settings.allowFileAccess = false
            w.settings.allowContentAccess = false
            w.isFocusable = false
            w.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = true
                override fun onRenderProcessGone(v: WebView, d: android.webkit.RenderProcessGoneDetail): Boolean {
                    removeView(v)
                    v.destroy()
                    web = null
                    say("Trình phát YouTube vừa bị TV đóng (thiếu bộ nhớ). Hãy dùng tệp video.", "The TV closed the YouTube player (low memory). Use a video file instead.")
                    return true
                }
            }
            w.webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                    val s = m.message()
                    if (s == "tdk:play") { main.removeCallbacksAndMessages(null); note.visibility = GONE }
                    if (s.startsWith("tdk:error")) {
                        main.removeCallbacksAndMessages(null)
                        if (s.endsWith("101") || s.endsWith("150")) say("Chủ kênh không cho phát video này ở ngoài YouTube. Hãy chọn video khác.", "The owner does not allow this video outside YouTube. Choose another one.")
                        else say("YouTube không phát được video này (${s.substringAfterLast(' ')}).", "YouTube cannot play this video (${s.substringAfterLast(' ')}).")
                    }
                    return true
                }
            }
            addView(w, LayoutParams(-1, -1))
            // TV vừa bật thường chưa có mạng: cứ một phút mở lại cho tới khi phát được
            fun open() {
                val p = web ?: return
                p.loadDataWithBaseURL(BASE, page(id, sound), "text/html", "utf-8", null)
                main.postDelayed({ say("Chưa phát được YouTube. Kiểm tra Internet của TV, hoặc dùng tệp video.", "YouTube is not playing yet. Check the TV's Internet, or use a video file.") }, 30_000)
                main.postDelayed(::open, 60_000)
            }
            say("Đang mở YouTube…", "Opening YouTube…")
            open()
        } else say("TV này không có trình duyệt nhúng nên không phát được YouTube. Hãy dùng tệp video.", "This TV has no built-in web player for YouTube. Use a video file instead.")
        addView(note, LayoutParams(-1, -1))
    }

    private fun page(id: String, sound: Boolean) = """<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width"><meta name="referrer" content="strict-origin-when-cross-origin">
<style>html,body,#p{margin:0;width:100%;height:100%;background:#000;overflow:hidden;border:0}</style></head><body><div id="p"></div>
<script>function onYouTubeIframeAPIReady(){new YT.Player('p',{width:'100%',height:'100%',videoId:'$id',
playerVars:{autoplay:1,mute:${if (sound) 0 else 1},controls:0,disablekb:1,fs:0,loop:1,playlist:'$id',playsinline:1,rel:0,iv_load_policy:3,origin:'$BASE'},
events:{onReady:function(e){e.target.playVideo()},onError:function(e){console.log('tdk:error '+e.data)},
onStateChange:function(e){if(e.data===1)console.log('tdk:play');if(e.data===0){e.target.seekTo(0);e.target.playVideo()}}}})}</script>
<script src="https://www.youtube.com/iframe_api"></script></body></html>"""

    fun stop() {
        main.removeCallbacksAndMessages(null)
        web?.let { removeView(it); it.destroy() }
        web = null
    }

    private companion object { const val BASE = "https://net.tinsoftware.tdeskit" }
}
