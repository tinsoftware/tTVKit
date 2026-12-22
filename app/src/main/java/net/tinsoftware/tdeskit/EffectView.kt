package net.tinsoftware.tdeskit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Hiệu ứng động của mẫu dịp lễ, nằm giữa nền và chữ. Khoảng 30 hình / giây, số hạt có hạn để TV yếu vẫn mượt. */
@SuppressLint("ViewConstructor")
class EffectView(ctx: Context, private val kind: String) : View(ctx) {
    private class P(var x: Float, var y: Float, var vx: Float, var vy: Float, var size: Float, var rot: Float, var spin: Float, var color: Int, var phase: Float)
    private class Burst(var x: Float, var y: Float, val top: Float, val color: Int, val parts: List<FloatArray>) { var age = -1f }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rnd = Random(SystemClock.uptimeMillis())
    private val items = ArrayList<P>()
    private val bursts = ArrayList<Burst>()
    private var last = 0L
    private var wait = 0f
    private var alive = true
    private val colors = when (kind) {
        "petals" -> intArrayOf(0xFFF9A8D4.toInt(), 0xFFFBCFE8.toInt(), 0xFFFDE047.toInt(), 0xFFFACC15.toInt())
        "hearts" -> intArrayOf(0xFFFB7185.toInt(), 0xFFF9A8D4.toInt(), 0xFFFDA4AF.toInt(), 0xFFFFFFFF.toInt())
        "snow" -> intArrayOf(0xFFFFFFFF.toInt(), 0xFFE0F2FE.toInt())
        else -> intArrayOf(0xFFFB7185.toInt(), 0xFFFDE047.toInt(), 0xFF4ADE80.toInt(), 0xFF38BDF8.toInt(), 0xFFC4B5FD.toInt(), 0xFFFDBA74.toInt())
    }

    private fun r(a: Float, b: Float) = a + rnd.nextFloat() * (b - a)

    /** Tọa độ theo khung 1920 × 1080. */
    private fun make(first: Boolean): P {
        val c = colors[rnd.nextInt(colors.size)]
        val up = kind == "balloons" || kind == "hearts"
        val y = if (first) r(0f, 1080f) else if (up) 1080f + r(80f, 400f) else r(-200f, -30f)
        val size = when (kind) { "balloons" -> r(46f, 84f); "hearts" -> r(12f, 34f); "snow" -> r(3f, 9f); "confetti" -> r(9f, 17f); else -> r(12f, 24f) }
        val v = when (kind) { "balloons" -> -r(45f, 95f); "hearts" -> -r(40f, 100f); "snow" -> size * 9f + 20f; "confetti" -> r(110f, 210f); else -> r(55f, 115f) }
        return P(r(-60f, 1980f), y, r(-14f, 14f), v, size, r(0f, 360f), r(-90f, 90f), c, r(0f, 6.28f))
    }

    override fun onDraw(cv: Canvas) {
        if (!alive || width == 0) return
        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 0.03f else ((now - last) / 1000f).coerceAtMost(.08f)
        last = now
        cv.save()
        cv.scale(width / 1920f, height / 1080f)
        if (kind == "fireworks") fireworks(cv, dt) else fall(cv, dt)
        cv.restore()
        postInvalidateDelayed(33)
    }

    private fun fall(cv: Canvas, dt: Float) {
        if (items.isEmpty()) repeat(when (kind) { "balloons" -> 14; "hearts" -> 34; "petals" -> 44; "snow" -> 110; else -> 80 }) { items += make(true) }
        for (i in items.indices) {
            var o = items[i]
            o.phase += dt * 1.6f
            o.x += (o.vx + sin(o.phase) * (if (kind == "balloons") 14f else 34f)) * dt
            o.y += o.vy * dt
            o.rot += o.spin * dt
            if (o.vy > 0 && o.y > 1120f || o.vy < 0 && o.y < -260f) { o = make(false); items[i] = o }
            p.style = Paint.Style.FILL
            p.color = o.color
            cv.save()
            cv.translate(o.x, o.y)
            when (kind) {
                "snow" -> { p.alpha = 210; cv.drawCircle(0f, 0f, o.size, p) }
                "confetti" -> { p.alpha = 235; cv.rotate(o.rot); cv.scale(1f, cos(o.phase * 2.2f)); cv.drawRect(-o.size, -o.size * .55f, o.size, o.size * .55f, p) }
                "petals" -> { p.alpha = 220; cv.rotate(o.rot); cv.scale(o.size, o.size * (.55f + .4f * cos(o.phase))); cv.drawPath(PETAL, p) }
                "hearts" -> { p.alpha = 190; cv.rotate(sin(o.phase) * 14f); cv.scale(o.size, o.size); cv.drawPath(HEART, p) }
                "balloons" -> balloon(cv, o)
            }
            cv.restore()
        }
    }

    private fun balloon(cv: Canvas, o: P) {
        val s = o.size
        cv.rotate(sin(o.phase) * 4f)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.5f
        p.color = 0x99FFFFFF.toInt()
        path.reset()
        path.moveTo(0f, s * 1.3f)
        path.cubicTo(s * .3f, s * 1.8f, -s * .3f, s * 2.3f, s * .1f, s * 2.9f)
        cv.drawPath(path, p)
        p.style = Paint.Style.FILL
        p.color = o.color
        p.alpha = 165
        cv.scale(s, s)
        cv.drawPath(BALLOON, p)
        p.color = 0x66FFFFFF
        cv.rotate(28f)
        cv.drawOval(-.5f, -.72f, -.22f, -.18f, p)
    }

    private fun fireworks(cv: Canvas, dt: Float) {
        wait -= dt
        if (wait <= 0 && bursts.size < 5) {
            wait = r(.35f, 1.3f)
            val n = 46
            val pow = r(230f, 400f)
            bursts += Burst(r(180f, 1740f), 1090f, r(130f, 520f), colors[rnd.nextInt(colors.size)],
                List(n) { i -> val a = 2 * PI * i / n + r(-.05f, .05f); val k = pow * (if (i % 2 == 0) r(.85f, 1f) else r(.45f, .7f)); floatArrayOf((cos(a) * k).toFloat(), (sin(a) * k).toFloat()) })
        }
        val it = bursts.iterator()
        while (it.hasNext()) {
            val b = it.next()
            if (b.age < 0) {
                b.y -= 820f * dt
                p.style = Paint.Style.STROKE
                p.strokeCap = Paint.Cap.ROUND
                p.strokeWidth = 5f
                p.color = 0xCCFFF7D6.toInt()
                cv.drawLine(b.x, b.y, b.x, b.y + 46f, p)
                if (b.y <= b.top) b.age = 0f
                continue
            }
            b.age += dt
            val t = b.age / LIFE
            if (t >= 1f) { it.remove(); continue }
            val a = ((1f - t * t) * 255).toInt()
            if (b.age < .16f) { p.style = Paint.Style.FILL; p.color = Color.argb(130 - (b.age * 800).toInt(), 255, 255, 255); cv.drawCircle(b.x, b.y, 40f + b.age * 500f, p) }
            // hạt bay chậm dần rồi rơi, kéo theo vệt ngắn
            val d = 1f - Math.exp(-2.4 * b.age).toFloat()
            val e = 1f - Math.exp(-2.4 * (b.age - .09f).coerceAtLeast(0f)).toFloat()
            val g = 62f * b.age * b.age
            val g0 = 62f * (b.age - .09f).coerceAtLeast(0f).let { v -> v * v }
            p.style = Paint.Style.STROKE
            p.strokeCap = Paint.Cap.ROUND
            p.strokeWidth = 5.5f * (1f - t * .6f)
            p.color = b.color
            p.alpha = a
            for ((i, q) in b.parts.withIndex()) {
                if (t > .55f && (i + (b.age * 18).toInt()) % 3 == 0) continue   // lấp lánh lúc tàn
                cv.drawLine(b.x + q[0] * e, b.y + q[1] * e + g0, b.x + q[0] * d, b.y + q[1] * d + g, p)
            }
        }
    }

    fun stop() { alive = false }

    private companion object {
        const val LIFE = 2.3f
        val PETAL = Path().apply { moveTo(0f, -1f); cubicTo(.9f, -.6f, .75f, .6f, 0f, 1f); cubicTo(-.75f, .6f, -.9f, -.6f, 0f, -1f); close() }
        val HEART = Path().apply { moveTo(0f, .9f); cubicTo(-1.6f, -.2f, -.8f, -1.25f, 0f, -.45f); cubicTo(.8f, -1.25f, 1.6f, -.2f, 0f, .9f); close() }
        val BALLOON = Path().apply {
            moveTo(0f, 1.18f); cubicTo(-.55f, .95f, -.95f, .3f, -.95f, -.2f); cubicTo(-.95f, -.78f, -.52f, -1.15f, 0f, -1.15f)
            cubicTo(.52f, -1.15f, .95f, -.78f, .95f, -.2f); cubicTo(.95f, .3f, .55f, .95f, 0f, 1.18f); close()
            moveTo(-.14f, 1.34f); lineTo(.14f, 1.34f); lineTo(0f, 1.12f); close()
        }
    }
}
