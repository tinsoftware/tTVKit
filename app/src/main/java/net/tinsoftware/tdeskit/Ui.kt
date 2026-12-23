package net.tinsoftware.tdeskit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.widget.ImageView
import android.widget.TextView
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.File
import kotlin.math.max

/** Kích thước tính theo khung 1920 × 1080, tự co theo màn hình thật (720p, 1080p, 4K). */
class Ui(val ctx: Context, set: String = "tech") {
    private val dm = ctx.resources.displayMetrics
    private val k = minOf(dm.widthPixels / 1920f, dm.heightPixels / 1080f)
    val head: Typeface = headOf(ctx, set)
    val body: Typeface = font(ctx, when (set) { "tech" -> "Exo2-Regular.ttf"; "round" -> "TDK-Round.ttf"; else -> "TDK-Modern.ttf" })
    val bold: Typeface = font(ctx, when (set) { "tech" -> "Exo2-Bold.ttf"; "round" -> "TDK-Round.ttf"; else -> "TDK-ModernBold.ttf" })

    fun px(v: Int) = Math.round(v * k)
    val width get() = dm.widthPixels
    val height get() = dm.heightPixels

    fun text(size: Int, face: Typeface = body, color: Int = Color.WHITE) = TextView(ctx).apply {
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size * k)
        typeface = face
        setTextColor(color)
        includeFontPadding = false
    }

    /** Tên công ty, một dòng hay nhiều dòng do chỗ gọi đặt. [cap]: cỡ lớn nhất (%) mà bố cục chứa được. */
    fun name(c: Config, size: Int, face: Typeface, color: Int, cap: Int = 200) =
        brand(size, minOf(c.nameSize, cap), c.nameOwn, c.nameFont, c.nameColor, face, color).apply { text = c.company }

    /** Câu giới thiệu – như [name]. */
    fun slogan(c: Config, size: Int, face: Typeface, color: Int, cap: Int = 200) =
        brand(size, minOf(c.sloganSize, cap), c.sloganOwn, c.sloganFont, c.sloganColor, face, color).apply { text = c.slogan }

    private fun brand(size: Int, pct: Int, own: Boolean, set: String, hex: String, face: Typeface, color: Int) =
        shadow(text(Math.round(size * pct / 100f), if (own) headOf(ctx, set) else face, if (own) Color.parseColor(hex) else color))

    fun shadow(t: TextView) = t.apply { setShadowLayer(px(10).toFloat(), 0f, px(2).toFloat(), 0x99000000.toInt()) }

    fun box(color: Int, radius: Int, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = px(radius).toFloat()
        if (stroke != 0) setStroke(max(2, px(4)), stroke)
    }

    fun qr(content: String, size: Int) = ImageView(ctx).apply {
        setImageBitmap(qrBitmap(content, px(size)))
        background = box(Color.WHITE, 16)
        val p = px(14)
        setPadding(p, p, p, p)
    }

    companion object {
        private val fonts = HashMap<String, Typeface>()
        private fun font(ctx: Context, name: String) =
            fonts.getOrPut(name) { runCatching { Typeface.createFromAsset(ctx.assets, "fonts/$name") }.getOrDefault(Typeface.DEFAULT) }

        /** Phông tiêu đề của một bộ. */
        private fun headOf(ctx: Context, set: String) = font(ctx, when (set) {
            "modern" -> "TDK-ModernBold.ttf"; "serif" -> "TDK-Serif.ttf"; "round" -> "TDK-Round.ttf"
            "hand" -> "TDK-Hand.ttf"; "poster" -> "TDK-Poster.ttf"; else -> "ChakraPetch-SemiBold.ttf"
        })

        fun qrBitmap(content: String, size: Int): Bitmap {
            val hints = mutableMapOf<EncodeHintType, Any>(
                EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            )
            // khai báo bảng mã (ECI) làm vài máy quét cũ không đọc được – chỉ thêm khi thật sự có dấu
            if (content.any { it.code > 126 }) hints[EncodeHintType.CHARACTER_SET] = "UTF-8"
            // Mỗi ô của mã là số điểm ảnh nguyên và ảnh không nhỏ hơn [size], không chừa lề: nơi vẽ thu về đúng khung.
            // Để thư viện tự canh thì mã dài (chuyển khoản) lọt thỏm giữa khung trắng.
            val m = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 1, 1, hints)
            val k = (size + m.width - 1) / m.width
            val n = m.width * k
            val px = IntArray(n * n) { if (m.get(it % n / k, it / n / k)) Color.BLACK else Color.WHITE }
            return Bitmap.createBitmap(px, n, n, Bitmap.Config.RGB_565)
        }

        /** Logo vừa khung [w]×[h], đã thêm nền, bo góc, làm mờ theo cấu hình (khớp `RasterLogo` của tDesKit PC). */
        fun logo(f: File, c: Config, w: Int, h: Int): Bitmap? {
            val b = decode(f, w, h) ?: return null
            if (c.logoRound == 0 && c.logoFade == 0 && !c.logoPlate) return b
            val pad = if (c.logoPlate) minOf(b.width, b.height) * 0.14f else 0f
            val k = minOf(w / (b.width + 2 * pad), h / (b.height + 2 * pad))
            val ow = maxOf(1, Math.round((b.width + 2 * pad) * k))
            val oh = maxOf(1, Math.round((b.height + 2 * pad) * k))
            val flat = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888)
            Canvas(flat).apply {
                if (c.logoPlate) drawColor(Color.WHITE)
                drawBitmap(b, null, RectF(pad * k, pad * k, ow - pad * k, oh - pad * k), Paint(Paint.FILTER_BITMAP_FLAG))
            }
            val out = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888)
            val r = minOf(ow, oh) * c.logoRound / 100f
            Canvas(out).drawRoundRect(RectF(0f, 0f, ow.toFloat(), oh.toFloat()), r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = BitmapShader(flat, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                alpha = 255 * (100 - c.logoFade) / 100
            })
            return out
        }

        /** Đọc ảnh đã thu nhỏ vừa đủ phủ khung – ảnh rất lớn không làm hết bộ nhớ TV. */
        fun decode(f: File, w: Int, h: Int): Bitmap? {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, o)
            if (o.outWidth <= 0) return null
            var s = 1
            while (o.outWidth / (s * 2) >= w && o.outHeight / (s * 2) >= h) s *= 2
            while (o.outWidth / s > 4096 || o.outHeight / s > 4096) s *= 2
            return runCatching { BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }) }.getOrNull()
        }
    }
}
