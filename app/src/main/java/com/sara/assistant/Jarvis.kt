package com.sara.assistant

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Naya "Mehar Jarvis AI" dashboard ke custom views (landscape, 16:9).
 *  - Frame169: andar ka sab kuch hamesha 16:9 (YouTube video jaisa) frame mein, screen ke beech mein
 *  - OrbView: ghoomta hua neural orb, awaaz ke saath saans leta hai (Brain.mouth se asli level)
 *  - WaveView: mic ke dono taraf rang-birangi waveform
 *  - BarView: chhota progress bar (task progress, API/RAM bars)
 */
class Frame169(ctx: Context) : FrameLayout(ctx) {
    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = MeasureSpec.getSize(wSpec)
        val h = MeasureSpec.getSize(hSpec)
        var tw = w
        var th = w * 9 / 16
        if (th > h) { th = h; tw = h * 16 / 9 }
        val cw = MeasureSpec.makeMeasureSpec(tw, MeasureSpec.EXACTLY)
        val ch = MeasureSpec.makeMeasureSpec(th, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(cw, ch)
        setMeasuredDimension(tw, th)
    }
}

class OrbView(ctx: Context, private val onTap: () -> Unit) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val star = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mf = FloatArray(2)
    private var amp = 0f
    private val t0 = System.nanoTime()
    private var cx = 0f
    private var cy = 0f
    private var rr = 0f
    private var glow: RadialGradient? = null
    private var core: RadialGradient? = null
    private var sweep: SweepGradient? = null
    private val rnd = java.util.Random(7)
    private val stars = Array(46) { floatArrayOf(rnd.nextFloat() * 6.2832f, 0.55f + rnd.nextFloat() * 0.75f, 0.6f + rnd.nextFloat() * 1.6f, 0.05f + rnd.nextFloat() * 0.25f) }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        cx = w / 2f; cy = h / 2f; rr = min(w, h) * 0.46f
        if (rr <= 0f) return
        glow = RadialGradient(cx, cy, rr * 1.3f, intArrayOf(0x00000000, 0x44A855F7, 0x2260A5FA, 0x00000000), floatArrayOf(0f, 0.62f, 0.82f, 1f), Shader.TileMode.CLAMP)
        core = RadialGradient(cx - rr * 0.12f, cy - rr * 0.16f, rr * 0.55f,
            intArrayOf(0xFFEDE0FF.toInt(), 0xFFB57BFF.toInt(), 0xFF6D28D9.toInt(), 0xFF2A0F66.toInt()), floatArrayOf(0f, 0.3f, 0.7f, 1f), Shader.TileMode.CLAMP)
        sweep = SweepGradient(cx, cy, intArrayOf(0xFF8B5CF6.toInt(), 0xFFE879F9.toInt(), 0xFF22D3EE.toInt(), 0xFF60A5FA.toInt(), 0xFF8B5CF6.toInt()), null)
    }

    override fun onDraw(c: Canvas) {
        if (rr <= 0f) return
        val t = (System.nanoTime() - t0) / 1e9f
        try { Brain.mouth(mf) } catch (_: Throwable) { mf[0] = 0f }
        val target = mf[0].coerceIn(0f, 1f)
        amp += (target - amp) * 0.25f
        val live = Brain.active
        val breathe = 1f + (if (live) 0.025f else 0.012f) * sin(t * (if (live) 2.6f else 1.3f)) + 0.07f * amp
        c.save()
        c.scale(breathe, breathe, cx, cy)
        // bahar ki glow
        p.shader = glow; c.drawCircle(cx, cy, rr * 1.3f, p); p.shader = null
        // ghoomte hue swirl rings
        ring.shader = sweep
        for (i in 0 until 6) {
            val rad = rr * (0.98f - i * 0.085f)
            val sq = 0.82f + 0.12f * sin(t * 0.7f + i)
            val spin = t * (14f + i * 9f) * (if (i % 2 == 0) 1f else -1f)
            c.save()
            c.rotate(spin + i * 37f, cx, cy)
            ring.strokeWidth = rr * (0.035f + 0.012f * (i % 3))
            ring.alpha = (150 + 18 * (5 - i)).coerceAtMost(255)
            c.drawArc(RectF(cx - rad, cy - rad * sq, cx + rad, cy + rad * sq), 0f, 250f + 22f * i, false, ring)
            c.restore()
        }
        ring.shader = null
        // andar ka gola
        val cr = rr * (0.50f + 0.03f * amp)
        p.shader = core; c.drawCircle(cx, cy, cr, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = rr * 0.02f; p.color = 0x99E9D5FF.toInt()
        c.drawCircle(cx, cy, cr, p); p.style = Paint.Style.FILL
        // andar ka chhota gola (spiral jaisa)
        p.color = 0x55FFFFFF; c.drawCircle(cx - cr * 0.28f, cy - cr * 0.32f, cr * 0.22f, p)
        c.restore()
        // sitare
        for (s in stars) {
            val a = s[0] + t * s[3]
            val d = rr * s[1] * 1.12f
            val tw = 0.35f + 0.65f * abs(sin(t * 1.4f + s[0] * 3f))
            star.color = 0xFFFFFFFF.toInt(); star.alpha = (tw * 200).toInt()
            c.drawCircle(cx + cos(a) * d, cy + sin(a) * d, s[2] * resources.displayMetrics.density * 0.6f, star)
        }
        postInvalidateDelayed(33)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP) { performClick(); onTap() }
        return true
    }
    override fun performClick(): Boolean { return super.performClick() }
}

class WaveView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val mf = FloatArray(2)
    private var amp = 0f
    private val t0 = System.nanoTime()
    private var shader: LinearGradient? = null

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        shader = LinearGradient(0f, 0f, w.toFloat(), 0f,
            intArrayOf(0xFFF472B6.toInt(), 0xFFFB7185.toInt(), 0xFF22D3EE.toInt(), 0xFF22D3EE.toInt(), 0xFF60A5FA.toInt(), 0xFFA78BFA.toInt()),
            floatArrayOf(0f, 0.2f, 0.42f, 0.58f, 0.78f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val t = (System.nanoTime() - t0) / 1e9f
        try { Brain.mouth(mf) } catch (_: Throwable) { mf[0] = 0f }
        amp += (mf[0].coerceIn(0f, 1f) - amp) * 0.3f
        val live = Brain.active
        val n = 56
        val step = w / n
        p.shader = shader
        p.strokeWidth = step * 0.42f
        for (i in 0 until n) {
            val x = (i + 0.5f) / n
            val dist = abs(x - 0.5f) * 2f                    // 0 beech mein, 1 kinare par
            if (dist < 0.13f) continue                         // beech mein mic button ki jagah
            val env = sin(PI.toFloat() * (1f - dist)).coerceAtLeast(0f) * 0.85f + 0.15f
            val w1 = sin(t * 5.2f + i * 0.55f)
            val w2 = sin(t * 2.7f + i * 0.21f)
            val motion = 0.5f + 0.5f * w1 * w2
            val level = if (live) 0.10f + 0.90f * (0.25f + 0.75f * amp) else 0.07f + 0.05f * motion
            val hh = (h * 0.5f * env * level * (0.55f + 0.45f * motion)).coerceAtLeast(h * 0.02f)
            val px = i * step + step / 2f
            c.drawLine(px, h / 2f - hh, px, h / 2f + hh, p)
        }
        p.shader = null
        postInvalidateDelayed(40)
    }
}

class BarView(ctx: Context, private val color: Int, private val trackColor: Int = 0x33FFFFFF) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    var frac = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    var indeterminate = false
        set(v) { field = v; invalidate() }
    private val t0 = System.nanoTime()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val r = h / 2f
        p.color = trackColor
        c.drawRoundRect(0f, 0f, w, h, r, r, p)
        p.color = color
        if (indeterminate) {
            val t = ((System.nanoTime() - t0) / 1e9f) % 1.6f / 1.6f
            val len = w * 0.35f
            val x = -len + (w + len) * t
            c.save(); c.clipRect(0f, 0f, w, h)
            c.drawRoundRect(x, 0f, x + len, h, r, r, p)
            c.restore()
            postInvalidateDelayed(40)
        } else if (frac > 0f) {
            c.drawRoundRect(0f, 0f, (w * frac).coerceAtLeast(h), h, r, r, p)
        }
    }
}

/** Dhadakta dil: pyaar mein gulabi, naraazgi mein narangi/laal (kaanpta hai), udaasi mein neela. */
class HeartView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val t0 = System.nanoTime()
    var heat = 0
    var warm = 5
    var sad = false

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val t = (System.nanoTime() - t0) / 1e9f
        val s = min(w, h) * 0.28f
        val speed = 2.2f + heat * 0.5f
        val pulse = 1f + (0.05f + 0.01f * heat) * sin(t * speed)
        val shake = if (heat >= 3) sin(t * 38f) * s * 0.025f * (heat / 10f + 0.4f) else 0f
        val cx = w / 2f + shake
        val cy = h / 2f
        val col = when {
            sad -> 0xFF60A5FA.toInt()
            heat >= 6 -> 0xFFEF4444.toInt()
            heat >= 3 -> 0xFFF97316.toInt()
            else -> 0xFFEC4899.toInt()
        }
        p.shader = RadialGradient(cx, cy, s * 2.4f, intArrayOf((col and 0x00FFFFFF) or 0x66000000, 0x00000000), floatArrayOf(0.2f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, s * 2.4f, p)
        c.save()
        c.scale(pulse, pulse, cx, cy)
        path.reset()
        path.moveTo(cx, cy + s * 0.95f)
        path.cubicTo(cx - s * 1.7f, cy - s * 0.05f, cx - s * 0.95f, cy - s * 1.3f, cx, cy - s * 0.45f)
        path.cubicTo(cx + s * 0.95f, cy - s * 1.3f, cx + s * 1.7f, cy - s * 0.05f, cx, cy + s * 0.95f)
        path.close()
        p.shader = LinearGradient(cx, cy - s, cx, cy + s, (col and 0x00FFFFFF) or (0xFF shl 24), 0xFF3B0A3A.toInt(), Shader.TileMode.CLAMP)
        c.drawPath(path, p)
        p.shader = null
        p.color = 0x55FFFFFF
        c.drawCircle(cx - s * 0.5f, cy - s * 0.35f, s * 0.13f, p)
        c.restore()
        postInvalidateDelayed(33)
    }
}
