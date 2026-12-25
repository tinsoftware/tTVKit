package net.tinsoftware.tdeskit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import java.util.Calendar

/** Vẽ hình của [Decor] lên Canvas, co đều theo [k]. */
class DrawingPainter(private val face: Typeface, fat: Boolean = false, italic: Boolean = false) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFakeBoldText = fat; if (italic) textSkewX = Ui.SKEW }
    private val path = Path()

    fun draw(cv: Canvas, d: Drawing, k: Float) {
        for (s in d.shapes) {
            p.color = s.color
            if (s.text.isNotEmpty()) {
                val b = s.pts[0]
                p.typeface = face
                p.textAlign = Paint.Align.CENTER
                p.textSize = s.size * k
                val w = p.measureText(s.text)
                val max = (b[2] - b[0]) * k * (if (p.textSkewX == 0f) .9f else .8f)   // chữ nghiêng ngả thêm ra ngoài bề rộng của nó
                if (w > max) p.textSize *= max / w
                cv.drawText(s.text, (b[0] + b[2]) / 2f * k + p.textSkewX * p.textSize * .355f, (b[1] + b[5]) / 2f * k + p.textSize * .355f, p)
                continue
            }
            path.rewind()
            path.fillType = Path.FillType.EVEN_ODD
            for (a in s.pts) {
                path.moveTo(a[0] * k, a[1] * k)
                for (i in 2 until a.size step 2) path.lineTo(a[i] * k, a[i + 1] * k)
                path.close()
            }
            cv.drawPath(path, p)
        }
    }
}

/** Đồng hồ kim, LED, thẻ lật. */
@SuppressLint("ViewConstructor")
class ClockView(ctx: Context, private val ui: Ui, private val c: Config, var high: Int, private val maxW: Int) : View(ctx) {
    private val painter = ui.face(c.clockText, true).let { DrawingPainter(it.first, it.second, c.clockText.italic) }
    private val main = Color.parseColor(c.clockColor)
    private val accent = Color.parseColor(c.accent)
    private var key = -1
    private var d = make(0, 0, 0)

    private fun make(h: Int, m: Int, s: Int) = Decor.clock(c.clockStyle, h, m, s, c.clockSec, c.clock24, main, accent)

    fun update(t: Calendar) {
        val h = t.get(Calendar.HOUR_OF_DAY)
        val m = t.get(Calendar.MINUTE)
        val s = if (c.clockSec) t.get(Calendar.SECOND) else 0
        val k = h * 3600 + m * 60 + s
        if (k == key) return
        key = k
        d = make(h, m, s)
        invalidate()
    }

    fun fit() = Decor.fit(d, ui.px(high), ui.px(maxW))

    override fun onMeasure(w: Int, h: Int) {
        val f = fit()
        setMeasuredDimension(f.first, f.second)
    }

    override fun onDraw(cv: Canvas) = painter.draw(cv, d, width / d.w.toFloat())
}

/** Nền chuyển màu + họa tiết, vẽ sẵn thành ảnh một lần – chữ chạy bên trên không phải vẽ lại hàng trăm hình. */
object BackImage {
    private var key = ""
    private var bmp: Bitmap? = null

    @Synchronized fun cached(c: Config, w: Int, h: Int): Bitmap? = bmp.takeIf { key == id(c, w, h) }

    private fun id(c: Config, w: Int, h: Int) = "${c.bgStyle} ${c.color1} ${c.color2} ${c.accent} $w $h"

    fun make(c: Config, w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        // cùng hướng với tDesKit: màu đổi dọc theo đường chéo
        cv.drawPaint(Paint(Paint.DITHER_FLAG).apply {
            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.parseColor(c.color1), Color.parseColor(c.color2), Shader.TileMode.CLAMP)
        })
        DrawingPainter(Typeface.DEFAULT).draw(cv, Decor.back(c.bgStyle, Color.parseColor(c.accent)), w / 19200f)
        synchronized(this) { key = id(c, w, h); bmp = b }
        return b
    }
}
