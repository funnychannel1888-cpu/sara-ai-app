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
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val mic = Paint(Paint.ANTI_ALIAS_FLAG)
    private val spark = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val oval = RectF()
    private val mf = FloatArray(2)
    private var amp = 0f
    private val t0 = System.nanoTime()
    private var cx = 0f
    private var cy = 0f
    private var rr = 0f
    private var glow: RadialGradient? = null
    private var sphere: RadialGradient? = null
    private var rim: RadialGradient? = null
    private var disc: RadialGradient? = null
    private var sweep: SweepGradient? = null
    private val rnd = java.util.Random(7)
    private val stars = Array(46) { floatArrayOf(rnd.nextFloat() * 6.2832f, 0.55f + rnd.nextFloat() * 0.75f, 0.6f + rnd.nextFloat() * 1.6f, 0.05f + rnd.nextFloat() * 0.25f) }
    // globe par ghoomti hui roshni ke nuqte: [longitude, latitude, size, rang(0/1)]
    private val lights = Array(70) { floatArrayOf(rnd.nextFloat() * 6.2832f, (rnd.nextFloat() - 0.5f) * 2.5f, 0.5f + rnd.nextFloat() * 1.3f, rnd.nextInt(2).toFloat()) }
    // chamakte 4-nukta sitare: [angle, distance, speed]
    private val sparks = Array(5) { floatArrayOf(rnd.nextFloat() * 6.2832f, 0.95f + rnd.nextFloat() * 0.35f, 0.8f + rnd.nextFloat() * 0.9f) }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        cx = w / 2f; cy = h / 2f; rr = min(w, h) * 0.48f
        if (rr <= 0f) return
        val sr = rr * 0.62f
        glow = RadialGradient(cx, cy, rr * 1.25f, intArrayOf(0x00000000, 0x555B3CFF, 0x2222D3EE, 0x00000000), floatArrayOf(0f, 0.55f, 0.8f, 1f), Shader.TileMode.CLAMP)
        sphere = RadialGradient(cx - sr * 0.3f, cy - sr * 0.35f, sr * 1.35f,
            intArrayOf(0xFFBFE9FF.toInt(), 0xFF5B8CFF.toInt(), 0xFF4B2BD6.toInt(), 0xFF14104A.toInt()), floatArrayOf(0f, 0.32f, 0.72f, 1f), Shader.TileMode.CLAMP)
        rim = RadialGradient(cx, cy, sr, intArrayOf(0x00000000, 0x00000000, 0x5522D3EE, 0xCCAEE8FF.toInt()), floatArrayOf(0f, 0.68f, 0.92f, 1f), Shader.TileMode.CLAMP)
        disc = RadialGradient(cx, cy, rr * 1.15f, intArrayOf(0x00000000, 0x33000010, 0x4410083A, 0x00000000), floatArrayOf(0.55f, 0.75f, 0.92f, 1f), Shader.TileMode.CLAMP)
        sweep = SweepGradient(cx, cy, intArrayOf(0xFFF472B6.toInt(), 0xFFA855F7.toInt(), 0xFF22D3EE.toInt(), 0xFF60A5FA.toInt(), 0xFFF472B6.toInt()), null)
    }

    private fun orbit(c: Canvas, rx: Float, ry: Float, rot: Float, from: Float, sw: Float, wd: Float) {
        c.save()
        c.rotate(rot, cx, cy)
        oval.set(cx - rx, cy - ry, cx + rx, cy + ry)
        ring.shader = sweep
        for (k in 0..2) {
            ring.strokeWidth = wd * (3.4f - k * 1.2f)
            ring.alpha = if (k == 0) 40 else if (k == 1) 95 else 255
            c.drawArc(oval, from, sw, false, ring)
        }
        ring.shader = null
        c.restore()
    }

    override fun onDraw(c: Canvas) {
        if (rr <= 0f) return
        val t = (System.nanoTime() - t0) / 1e9f
        try { Brain.mouth(mf) } catch (_: Throwable) { mf[0] = 0f }
        amp += (mf[0].coerceIn(0f, 1f) - amp) * 0.25f
        val live = Brain.active
        val breathe = 1f + (if (live) 0.025f else 0.012f) * sin(t * (if (live) 2.6f else 1.3f)) + 0.06f * amp
        val sr = rr * 0.62f
        val wd = rr * 0.014f
        c.save()
        c.scale(breathe, breathe, cx, cy)
        p.shader = glow; c.drawCircle(cx, cy, rr * 1.25f, p); p.shader = null
        // neeche ka gehra elliptical disc (target picture jaisa)
        c.save(); c.scale(1f, 0.34f, cx, cy + rr * 0.55f)
        p.shader = disc; c.drawCircle(cx, cy + rr * 0.55f, rr * 1.15f, p); p.shader = null
        c.restore()
        // awaaz ki lehrein (ripple): live ho to bahar ki taraf phailti hain
        run {
            val lk = if (live) 1f else 0.45f
            line.strokeWidth = rr * 0.008f
            for (i in 0..1) {
                val ph = ((t * 0.55f + i * 0.5f) % 1f)
                line.color = ((((1f - ph) * (90f + 120f * amp) * lk).toInt().coerceIn(0, 255)) shl 24) or 0x0022D3EE
                c.drawCircle(cx, cy, sr * (1.02f + ph * 0.55f), line)
            }
        }
        val wob = 3f * sin(t * 0.8f)
        // orbit ka peechhla hissa
        orbit(c, rr * 1.0f, rr * 0.30f, -9f + wob, 180f, 180f, wd)
        orbit(c, rr * 0.9f, rr * 0.24f, 13f - wob, 180f, 180f, wd)
        orbit(c, rr * 1.1f, rr * 0.36f, 26f + wob, 180f, 180f, wd * 0.55f)
        // globe
        p.shader = sphere; c.drawCircle(cx, cy, sr, p); p.shader = null
        // globe ke andar ghoomti lakeerein (meridians) + fixed latitudes
        val rot = t * 0.35f
        for (k in 0..3) {
            val wf = abs(cos(rot + k * 0.7854f * 1f))
            line.strokeWidth = rr * 0.006f; line.color = ((30 + (wf * 70f).toInt()) shl 24) or 0x00FFFFFF
            oval.set(cx - sr * wf, cy - sr, cx + sr * wf, cy + sr); c.drawOval(oval, line)
        }
        line.strokeWidth = rr * 0.006f; line.color = 0x44FFFFFF
        for (f in floatArrayOf(0.38f, 0.72f)) {
            oval.set(cx - sr, cy - sr * f, cx + sr, cy + sr * f); c.drawOval(oval, line)
        }
        // roshni ke nuqte (shehron ki tarah) globe par ghoomte hain
        for (d in lights) {
            val lon = d[0] + rot
            val depth = cos(lon)
            if (depth <= 0.05f) continue
            val lat = d[1].coerceIn(-1.25f, 1.25f)
            val x = cx + sr * cos(lat) * sin(lon)
            val y = cy + sr * sin(lat) * 0.98f
            star.color = if (d[3] > 0.5f) 0xFF9BE7FF.toInt() else 0xFFE9B8FF.toInt()
            star.alpha = (depth * 210f).toInt().coerceIn(0, 255)
            c.drawCircle(x, y, d[2] * resources.displayMetrics.density * 0.55f, star)
        }
        // kinare ki roshni (rim light)
        p.shader = rim; c.drawCircle(cx, cy, sr, p); p.shader = null
        line.strokeWidth = rr * 0.012f; line.color = 0x88BFE9FF.toInt()
        oval.set(cx - sr, cy - sr, cx + sr, cy + sr); c.drawOval(oval, line)
        // orbit ka agla hissa
        orbit(c, rr * 1.0f, rr * 0.30f, -9f + wob, 0f, 180f, wd)
        orbit(c, rr * 0.9f, rr * 0.24f, 13f - wob, 0f, 180f, wd)
        orbit(c, rr * 1.1f, rr * 0.36f, 26f + wob, 0f, 180f, wd * 0.55f)
        // orbit par chalte roshan nuqte (satellites)
        val orbs = arrayOf(floatArrayOf(1.0f, 0.30f, -9f, 0.55f), floatArrayOf(0.9f, 0.24f, 13f, -0.7f), floatArrayOf(1.1f, 0.36f, 26f, 0.4f))
        for (o in orbs) {
            val a = t * o[3] * 2f + o[0] * 3f
            val ex = rr * o[0] * cos(a)
            val ey = rr * o[1] * sin(a)
            val rad = Math.toRadians((o[2] + wob).toDouble()).toFloat()
            val sx = cx + ex * cos(rad) - ey * sin(rad)
            val sy = cy + ex * sin(rad) + ey * cos(rad)
            star.color = 0xFF9BE7FF.toInt(); star.alpha = 80
            c.drawCircle(sx, sy, rr * 0.06f, star)
            star.color = 0xFFFFFFFF.toInt(); star.alpha = 255
            c.drawCircle(sx, sy, rr * 0.022f, star)
        }
        // mic
        val ms = sr * 0.62f * (1f + 0.08f * amp)
        mic.style = Paint.Style.FILL; mic.color = 0xFFEAF6FF.toInt()
        oval.set(cx - ms * 0.32f, cy - ms * 0.95f, cx + ms * 0.32f, cy + ms * 0.12f)
        c.drawRoundRect(oval, ms * 0.32f, ms * 0.32f, mic)
        mic.style = Paint.Style.STROKE; mic.strokeWidth = ms * 0.05f; mic.color = 0x8814104A.toInt()
        for (k in 0..2) { val y = cy - ms * 0.7f + k * ms * 0.2f; c.drawLine(cx - ms * 0.2f, y, cx + ms * 0.2f, y, mic) }
        mic.strokeWidth = ms * 0.09f; mic.strokeCap = Paint.Cap.ROUND; mic.color = 0xFFEAF6FF.toInt()
        oval.set(cx - ms * 0.55f, cy - ms * 0.62f, cx + ms * 0.55f, cy + ms * 0.32f)
        c.drawArc(oval, 0f, 180f, false, mic)
        c.drawLine(cx, cy + ms * 0.32f, cx, cy + ms * 0.62f, mic)
        c.drawLine(cx - ms * 0.3f, cy + ms * 0.62f, cx + ms * 0.3f, cy + ms * 0.62f, mic)
        c.restore()
        // sitare
        for (s in stars) {
            val a = s[0] + t * s[3]
            val d = rr * s[1] * 1.12f
            val tw = 0.35f + 0.65f * abs(sin(t * 1.4f + s[0] * 3f))
            star.color = 0xFFFFFFFF.toInt(); star.alpha = (tw * 200).toInt()
            c.drawCircle(cx + cos(a) * d, cy + sin(a) * d, s[2] * resources.displayMetrics.density * 0.6f, star)
        }
        // chamakte 4-nukta sitare (sparkle)
        for (s in sparks) {
            val a = s[0] + t * 0.05f
            val x = cx + cos(a) * rr * s[1] * 1.15f
            val y = cy + sin(a) * rr * s[1] * 0.8f
            val tw = 0.2f + 0.8f * abs(sin(t * s[2] + s[0] * 5f))
            val len = rr * 0.07f * (0.5f + tw)
            spark.strokeWidth = resources.displayMetrics.density * 1.1f
            spark.color = ((tw * 255f).toInt().coerceIn(0, 255) shl 24) or 0x00DDF4FF
            c.drawLine(x - len, y, x + len, y, spark)
            c.drawLine(x, y - len, x, y + len, spark)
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
            intArrayOf(0xFFFF3DDC.toInt(), 0xFFC026D3.toInt(), 0xFF8B5CF6.toInt(), 0xFF22D3EE.toInt(), 0xFF22D3EE.toInt(), 0xFF3B82F6.toInt(), 0xFF6366F1.toInt()),
            floatArrayOf(0f, 0.18f, 0.38f, 0.55f, 0.62f, 0.8f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val t = (System.nanoTime() - t0) / 1e9f
        try { Brain.mouth(mf) } catch (_: Throwable) { mf[0] = 0f }
        amp += (mf[0].coerceIn(0f, 1f) - amp) * 0.3f
        val live = Brain.active
        val n = 64
        val step = w / n
        p.shader = shader
        for (pass in 0..1) {
            p.strokeWidth = if (pass == 0) step * 0.85f else step * 0.38f
            p.alpha = if (pass == 0) 55 else 255
            for (i in 0 until n) {
                val x = (i + 0.5f) / n
                val dist = abs(x - 0.5f) * 2f                    // 0 beech mein, 1 kinare par
                if (dist < 0.13f) continue                         // beech mein mic button ki jagah
                val env = sin(PI.toFloat() * (1f - dist)).coerceAtLeast(0f) * 0.85f + 0.15f
                val w1 = sin(t * 5.2f + i * 0.55f)
                val w2 = sin(t * 2.7f + i * 0.21f)
                val w3 = sin(t * 8.1f + i * 1.37f)
                val motion = (0.5f + 0.5f * w1 * w2) * (0.8f + 0.2f * w3)
                val sp0 = sin(t * 1.9f + i * 0.83f)
                val spike = if (sp0 > 0f) sp0 * sp0 * sp0 * sp0 else 0f
                val level = if (live) 0.10f + 0.90f * (0.25f + 0.75f * amp) else 0.22f + 0.20f * motion + 0.30f * spike
                val hh = (h * 0.5f * env * level * (0.55f + 0.45f * motion)).coerceAtLeast(h * 0.02f)
                val px = i * step + step / 2f
                c.drawLine(px, h / 2f - hh, px, h / 2f + hh, p)
            }
        }
        p.alpha = 255
        p.shader = null
        postInvalidateDelayed(40)
    }
}

/** Chhota ghoomta hua dotted spinner (\"Agent idle\" ke saath). */
class SpinnerView(ctx: Context, private val color: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t0 = System.nanoTime()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val t = (System.nanoTime() - t0) / 1e9f
        val cx = w / 2f; val cy = h / 2f
        val r = min(w, h) / 2f * 0.78f
        val n = 10
        val head = (t * 1.4f) % 1f * n
        for (i in 0 until n) {
            val a = i * 2f * PI.toFloat() / n - PI.toFloat() / 2f
            var d = head - i
            if (d < 0f) d += n
            val k = (1f - d / n).coerceIn(0.12f, 1f)
            p.color = (color and 0x00FFFFFF) or ((k * 255f).toInt().coerceIn(0, 255) shl 24)
            c.drawCircle(cx + cos(a) * r, cy + sin(a) * r, min(w, h) * 0.07f * (0.6f + k), p)
        }
        postInvalidateDelayed(50)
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

/** Neon glass panel: gehra neela fill + upar halki sheen + rang-birangi (cyan -> neela -> magenta) chamakti border, glow andar hi rehta hai. */
class NeonBg(
    private val radius: Float,
    private val glow: Float,
    private val stroke: Float,
    private val colors: IntArray = intArrayOf(0xFF22D3EE.toInt(), 0xFF6D5CFF.toInt(), 0xFFD946EF.toInt()),
    private val fill0: Int = 0xF00B0A2C.toInt(),
    private val fill1: Int = 0xF0150E40.toInt(),
    private val animated: Boolean = false
) : android.graphics.drawable.Drawable() {
    private val cpath = Path()
    private val pm = PathMeasure()
    private val seg = Path()
    private val cp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val tick = Runnable { invalidateSelf() }
    private val phase0 = ((System.nanoTime() / 1000000L) % 7000L) / 7000f
    private val fp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ip = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rf = RectF()
    private val rin = RectF()

    override fun onBoundsChange(b: Rect) {
        val inset = glow * 0.8f + stroke
        rf.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset)
        val gap = stroke * 2.4f
        rin.set(rf.left + gap, rf.top + gap, rf.right - gap, rf.bottom - gap)
        if (animated && !rf.isEmpty) { cpath.reset(); cpath.addRoundRect(rf, radius, radius, Path.Direction.CW); pm.setPath(cpath, false) }
        fp.shader = LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(), fill0, fill1, Shader.TileMode.CLAMP)
        shp.shader = LinearGradient(0f, rf.top, 0f, rf.top + (rf.height() * 0.5f).coerceAtLeast(1f), 0x2EFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        val cols = if (colors.size >= 2) colors else intArrayOf(colors[0], colors[0])
        sp.shader = LinearGradient(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), cols, null, Shader.TileMode.CLAMP)
    }

    override fun draw(c: Canvas) {
        if (rf.isEmpty) return
        val fx = Store.b("glassfx", true)
        c.drawRoundRect(rf, radius, radius, fp)
        if (fx) c.drawRoundRect(rf, radius, radius, shp)
        val mult = floatArrayOf(4.2f, 2.8f, 1.6f)
        val al = intArrayOf(22, 52, 110)
        for (k in (if (fx) 0 else 2)..2) {
            sp.strokeWidth = stroke + glow * 0.4f * mult[k]
            sp.alpha = al[k]
            c.drawRoundRect(rf, radius, radius, sp)
        }
        sp.strokeWidth = stroke * 1.25f
        sp.alpha = 255
        c.drawRoundRect(rf, radius, radius, sp)
        // andar ki patli chamak (glass edge)
        if (!rin.isEmpty && radius > stroke * 2.4f) {
            ip.strokeWidth = (stroke * 0.5f).coerceAtLeast(1f)
            ip.color = 0x1FFFFFFF
            c.drawRoundRect(rin, radius - stroke * 2.4f, radius - stroke * 2.4f, ip)
        }
        // chalti hui roshni (comet) border ke gird
        if (animated && !rf.isEmpty) {
            val len = pm.length
            if (len > 0f) {
                val tt = ((System.nanoTime() / 1000000L) % 7000L) / 7000f
                val start = ((tt + phase0) % 1f) * len
                val clen = len * 0.16f
                val end = start + clen
                for (pass in 0..1) {
                    seg.reset()
                    if (end <= len) pm.getSegment(start, end, seg, true)
                    else { pm.getSegment(start, len, seg, true); pm.getSegment(0f, end - len, seg, true) }
                    cp.strokeWidth = if (pass == 0) stroke * 4f else stroke * 1.4f
                    cp.color = if (pass == 0) 0x4422D3EE else 0xFFBFF3FF.toInt()
                    c.drawPath(seg, cp)
                }
            }
            scheduleSelf(tick, android.os.SystemClock.uptimeMillis() + 45L)
        }
    }

    override fun setAlpha(a: Int) { }
    override fun setColorFilter(cf: ColorFilter?) { }
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Card ke neeche behti neeli/jamni lehren (animated). */
class WaveBgView(ctx: Context) : View(ctx) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val fp = Path()
    private val lp = Path()
    private val t0 = System.nanoTime()
    private val cols = intArrayOf(0xFF3B82F6.toInt(), 0xFF8B5CF6.toInt(), 0xFF22D3EE.toInt())
    private var sh: LinearGradient? = null

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        sh = LinearGradient(0f, 0f, w.toFloat(), 0f,
            intArrayOf(0xFFFF3DDC.toInt(), 0xFF8B5CF6.toInt(), 0xFF3B82F6.toInt(), 0xFF22D3EE.toInt()), null, Shader.TileMode.CLAMP)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val t = (System.nanoTime() - t0) / 1e9f
        val dens = resources.displayMetrics.density
        for (l in 0..2) {
            fp.reset(); lp.reset()
            val amp = h * (0.26f + 0.07f * l)
            val base = h * (0.60f - 0.05f * l)
            val ph = t * (0.9f + l * 0.35f) + l * 1.7f
            fp.moveTo(0f, h)
            var x = 0f
            var first = true
            while (x <= w + 6f) {
                val y = base + sin(x / w * 6.2832f * (1.3f + l * 0.4f) + ph) * amp * (0.6f + 0.4f * sin(x / w * 3f + t))
                fp.lineTo(x, y)
                if (first) { lp.moveTo(x, y); first = false } else lp.lineTo(x, y)
                x += 6f
            }
            fp.lineTo(w, h); fp.close()
            fill.color = (cols[l] and 0x00FFFFFF) or 0x26000000
            c.drawPath(fp, fill)
            line.shader = sh
            line.strokeWidth = dens * 4.5f; line.alpha = 55
            c.drawPath(lp, line)
            line.strokeWidth = dens * 1.6f; line.alpha = 235
            c.drawPath(lp, line)
            line.shader = null
        }
        postInvalidateDelayed(50)
    }
}


/** Orb ke peeche jhilmilate sitare aur tairte hue roshni ke zarre (animated). */
class StarFieldView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t0 = System.nanoTime()
    private val rnd = java.util.Random(11)
    // [x, y, size, speed, phase]
    private val pts = Array(60) { floatArrayOf(rnd.nextFloat(), rnd.nextFloat(), 0.5f + rnd.nextFloat() * 1.6f, 0.4f + rnd.nextFloat() * 1.8f, rnd.nextFloat() * 6.28f) }
    private val drift = Array(14) { floatArrayOf(rnd.nextFloat(), rnd.nextFloat(), 1f + rnd.nextFloat() * 2.2f, 0.01f + rnd.nextFloat() * 0.03f, rnd.nextFloat()) }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val t = (System.nanoTime() - t0) / 1e9f
        val d = resources.displayMetrics.density
        for (s in pts) {
            val tw = 0.2f + 0.8f * abs(sin(t * s[3] + s[4]))
            p.color = 0xFFFFFFFF.toInt()
            p.alpha = (tw * 190f).toInt().coerceIn(0, 255)
            c.drawCircle(s[0] * w, s[1] * h, s[2] * d * 0.55f, p)
        }
        for (s in drift) {
            val y = ((s[1] - t * s[3]) % 1f + 1f) % 1f
            val x = s[0] * w + sin(t * 0.6f + s[4] * 6.28f) * w * 0.02f
            p.color = if (s[4] > 0.5f) 0xFF9BE7FF.toInt() else 0xFFE9B8FF.toInt()
            p.alpha = 60
            c.drawCircle(x, y * h, s[2] * d * 2.2f, p)
            p.alpha = 200
            c.drawCircle(x, y * h, s[2] * d * 0.8f, p)
        }
        postInvalidateDelayed(45)
    }
}
