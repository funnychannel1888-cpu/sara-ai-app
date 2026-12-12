package com.sara.assistant

import android.content.Context
import android.graphics.*
import android.view.View
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Character bilkul seedhi khadi rehti hai. Sirf aankhen jhapakti hain aur awaaz ke saath hont hilte hain. */
object AnimModes { val all = listOf("Particles", "Nebula", "Orbit", "Aurora", "Starfield", "Fireflies", "Waves", "Rain") }

class CharView(ctx: Context) : View(ctx) {
    init { Pose.attach(this) }
    var topPx = 0f
    private val src: Bitmap = base(resources)
    private val glow: Bitmap? = glowBm
    private val glowOff: IntArray = glowO ?: IntArray(2)
    private var custom: Bitmap? = null
    private var cc = Chars.C()
    private var seenVer = -1
    private val RW = 941f
    private val RH = 1672f

    companion object {
        private var baseBm: Bitmap? = null
        private var glowBm: Bitmap? = null
        private var glowO: IntArray? = null

        @Synchronized private fun base(res: android.content.res.Resources): Bitmap {
            baseBm?.let { return it }
            val b = BitmapFactory.decodeResource(res, R.drawable.char_full)
            baseBm = b
            try {
                val off = IntArray(2)
                glowBm = b.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(28f, BlurMaskFilter.Blur.NORMAL) }, off)
                glowO = off
            } catch (_: Throwable) { glowBm = null }
            return b
        }
    }

    private fun refresh() {
        if (seenVer == Chars.ver) return
        seenVer = Chars.ver
        custom = try { Chars.activeBitmap(context) } catch (_: Throwable) { null }
        cc = Chars.cfg()
    }

    private val dst = RectF()
    private val wavePath = Path()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val glowP = Paint(Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val spot = Paint()
    private val shade = Paint()
    private val auroraPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val auroraAltPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t0 = System.nanoTime()
    private val mf = FloatArray(2)
    private var open = 0f
    private var wide = 0f
    private var nextBlink = 2f
    private var blinkT0 = -1f
    private val skin = 0xFFFDC0B2.toInt()

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        spot.shader = RadialGradient(w / 2f, topPx + h * 0.35f, w * 0.8f, 0x777C3AED, 0x00000000, Shader.TileMode.CLAMP)
        shade.shader = LinearGradient(0f, h * 0.70f, 0f, h.toFloat(), 0x00070714, 0xEE070714.toInt(), Shader.TileMode.CLAMP)
        auroraPaint.shader = RadialGradient(w / 2f, topPx + h * 0.30f, w * 0.72f,
            intArrayOf(0x667C3AED, 0x334C1D95, 0x0022D3EE), floatArrayOf(0f, 0.58f, 1f), Shader.TileMode.CLAMP)
        auroraAltPaint.shader = RadialGradient(w / 2f - w * 0.23f, topPx + h * 0.36f, w * 0.48f,
            intArrayOf(0x445D5FEF, 0x0022D3EE), null, Shader.TileMode.CLAMP)
    }

    private fun sm(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    override fun onDraw(c: Canvas) {
        val t = (System.nanoTime() - t0) / 1e9f
        val w = width.toFloat()
        val h = height.toFloat()
        val d = resources.displayMetrics.density
        drawBack(c, t, w, h, d)
        c.drawRect(0f, 0f, w, h, spot)

        refresh()
        val cu = custom
        if (cu != null) {
            val s = maxOf(w / cu.width, (h - topPx) / cu.height) * cc.zoom
            val dw = cu.width * s
            val dh = cu.height * s
            val left = (w - dw) / 2f + cc.ox * w
            val top = topPx + cc.oy * h
            val pp = Pose.begin(c, w, h, topPx)
            c.drawBitmap(cu, null, dst.apply { set(left, top, left + dw, top + dh) }, paint)
            // custom character kabhi nahi hilta; sirf (agar user ne on kiya ho) hont awaaz ke saath
            if (cc.mouth) drawMouth(c, left, top, dw, dh, cc.mx, cc.my, cc.ms)
            Pose.end(c, w, h, pp)
            c.drawRect(0f, h * 0.70f, w, h, shade)
            if (Pose.active() || Store.b("anim", true) || (cc.mouth && Brain.active && Store.b("lip", true))) postInvalidateOnAnimation()
            return
        }

        val s = maxOf(w / RW, (h - topPx) / RH)
        val left = (w - RW * s) / 2f
        val top = topPx

        val pp = Pose.begin(c, w, h, topPx)
        // 3D glow (kinaron par roshni)
        glow?.let { g ->
            val k = RW / src.width * s
            val dst = RectF(left + glowOff[0] * k, top + glowOff[1] * k, left + (glowOff[0] + g.width) * k, top + (glowOff[1] + g.height) * k)
            glowP.color = 0xDD8B5CF6.toInt()
            c.drawBitmap(g, null, dst, glowP)
        }
        c.drawBitmap(src, null, RectF(left, top, left + RW * s, top + RH * s), paint)

        // palak jhapakna
        if (Store.b("blink", true)) {
            if (blinkT0 < 0f && t > nextBlink) blinkT0 = t
            var p = 0f
            if (blinkT0 >= 0f) {
                val e = (t - blinkT0) / 0.22f
                if (e >= 1f) { blinkT0 = -1f; nextBlink = t + 2.2f + (Math.random() * 3.5f).toFloat() }
                else p = 1f - abs(2f * e - 1f)
            }
            if (p > 0.05f) {
                eye(c, 398f, 270f, 36f, 20f, p, s, left, top)
                eye(c, 542f, 270f, 38f, 19f, p, s, left, top)
            }
        }

        // Mouth overlay follows the actual mouth location in the source portrait.
        drawMouth(c, left, top, RW * s, RH * s, 0.503f, 0.217f, 0.018f)
        Pose.end(c, w, h, pp)

        c.drawRect(0f, h * 0.70f, w, h, shade)
        if (Pose.active() || Store.b("anim", true) || Store.b("blink", true) || (Brain.active && Store.b("lip", true))) postInvalidateOnAnimation()
    }

    /** Awaaz ke zor se hont: (mx,my) hont ka markaz image ka hissa, ms chaurai ka hissa. */
    private fun drawMouth(c: Canvas, left: Float, top: Float, drawW: Float, drawH: Float, mx: Float, my: Float, ms: Float) {
        Brain.mouth(mf)
        val enabled = Store.b("lip", true)
        val amplitude = mf[0].coerceIn(0f, 1f)
        val targetOpen = if (enabled) sm(0.035f, 0.38f, amplitude) else 0f
        val targetWide = if (enabled) sm(0.035f, 0.22f, mf[1].coerceIn(0f, 1f)) else 0f
        open += (targetOpen - open) * if (targetOpen > open) 0.58f else 0.32f
        wide += (targetWide - wide) * 0.36f
        if (enabled && open > 0.045f) {
            val x = left + drawW * mx
            val y = top + drawH * my
            val rx = drawW * ms * (1f + 0.5f * wide)
            val ry = rx * (0.18f + 0.71f * open)
            val mouth = RectF(x - rx, y - ry * 0.45f, x + rx, y + ry * 0.65f)
            fill.color = 0xFF7D263A.toInt()
            c.drawRoundRect(mouth, ry, ry, fill)
            if (open > 0.38f && wide > 0.32f) {
                fill.color = 0xFFEEDBDD.toInt()
                c.drawRoundRect(RectF(x - rx * 0.55f, y - ry * 0.34f, x + rx * 0.55f, y + ry * 0.02f), ry * 0.25f, ry * 0.25f, fill)
            }
            line.color = 0xFFE0707F.toInt()
            line.strokeWidth = (drawW * 0.0018f).coerceAtLeast(1f)
            c.drawRoundRect(mouth, ry, ry, line)
        }
    }

    private fun eye(c: Canvas, cx: Float, cy: Float, rx: Float, ry: Float, p: Float, s: Float, left: Float, top: Float, skinColor: Int = skin) {
        val x = left + cx * s
        val y = top + cy * s
        val a = rx * s
        val b = ry * s
        val tp = y - b
        val bt = tp + 2f * b * p
        fill.color = skinColor
        c.drawRoundRect(RectF(x - a, tp, x + a, bt), b, b, fill)
        if (p > 0.5f) {
            line.color = 0xFF3B1F2B.toInt(); line.strokeWidth = 3.2f * s
            val path = Path()
            path.moveTo(x - a * 0.95f, bt - b * 0.3f)
            path.quadTo(x, bt + b * 0.3f, x + a * 0.95f, bt - b * 0.3f)
            c.drawPath(path, line)
        }
    }

    private fun drawBack(c: Canvas, t: Float, w: Float, h: Float, d: Float) {
        if (!Store.b("anim", true)) return
        val cx = w / 2f
        val cy = topPx + h * 0.30f
        val r = w * 0.36f
        val mode = Store.s("animMode", "Particles")
        when (mode) {
            "Nebula" -> {
                val pulse = 0.78f + 0.22f * kotlin.math.sin((t * 0.62f).toDouble()).toFloat()
                line.color = (0x337C3AEDL or ((pulse * 65f).toLong() shl 24)).toInt()
                line.strokeWidth = 10f * d
                c.drawCircle(cx, cy, r * (0.82f + 0.035f * pulse), line)
                line.color = 0x887C3AED.toInt()
                line.strokeWidth = 2f * d
                c.drawCircle(cx, cy, r * 0.72f, line)
                for (i in 0 until 34) {
                    val phase = t * (0.18f + (i % 5) * 0.035f) + i * 1.71f
                    val orbit = r * (0.38f + ((i * 17) % 58) / 100f)
                    val x = cx + cos(phase.toDouble()).toFloat() * orbit
                    val y = cy + sin((phase * 0.82f + i).toDouble()).toFloat() * orbit * 0.72f
                    val twinkle = 0.28f + 0.72f * (0.5f + 0.5f * kotlin.math.sin((t * (1.2f + i * 0.025f) + i).toDouble()).toFloat())
                    fill.color = (0x00FFFFFF or ((twinkle * 210f).toInt() shl 24))
                    c.drawCircle(x, y, (0.8f + (i % 3) * 0.55f) * d, fill)
                }
                val glowRadius = r * (0.23f + 0.025f * pulse)
                fill.color = 0x187C3AED
                c.drawCircle(cx, cy, glowRadius, fill)
            }
            "Orbit" -> {
                line.color = 0x227C3AED
                line.strokeWidth = 11f * d
                c.drawCircle(cx, cy, r * 0.92f, line)
                line.color = 0x887C3AED.toInt()
                line.strokeWidth = 2.5f * d
                c.drawCircle(cx, cy, r * 0.92f, line)
                line.color = 0xCCB58BFF.toInt()
                line.strokeWidth = 2f * d
                c.drawCircle(cx, cy, r * 0.70f, line)
                for (i in 0 until 3) {
                    val a = t * (0.55f + i * 0.16f) + i * 2.1f
                    val orbit = r * (0.70f + i * 0.11f)
                    fill.color = if (i % 2 == 0) 0xFFE9D5FF.toInt() else 0xFF67E8F9.toInt()
                    c.drawCircle(cx + cos(a.toDouble()).toFloat() * orbit, cy + sin(a.toDouble()).toFloat() * orbit, (2.2f + i * 0.5f) * d, fill)
                }
            }
            "Fireflies" -> {
                for (i in 0 until 22) {
                    val x = w * (0.5f + 0.46f * sin((t * 0.17f + i * 1.3f).toDouble()).toFloat())
                    val y = topPx + h * (0.12f + 0.62f * (0.5f + 0.5f * sin((t * 0.11f + i * 2.1f).toDouble()).toFloat()))
                    val tw = 0.25f + 0.75f * (0.5f + 0.5f * sin((t * (0.9f + (i % 5) * 0.2f) + i).toDouble()).toFloat())
                    fill.color = 0x00FDE68A or ((tw * 90f).toInt() shl 24)
                    c.drawCircle(x, y, 7f * d * tw, fill)
                    fill.color = 0x00FEF3C7 or ((tw * 230f).toInt() shl 24)
                    c.drawCircle(x, y, 1.8f * d, fill)
                }
            }
            "Waves" -> {
                for (k in 0 until 3) {
                    wavePath.reset()
                    val base = h * (0.60f + 0.07f * k)
                    var x = 0f
                    while (x <= w + 12f) {
                        val y = base + sin((x / w * 6.28f * (1f + k * 0.4f) + t * (0.8f + k * 0.3f)).toDouble()).toFloat() * 14f * d
                        if (x == 0f) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
                        x += 12f
                    }
                    line.color = (0x55 - k * 0x12 shl 24) or 0x8B5CF6
                    line.strokeWidth = (2.4f - k * 0.4f) * d
                    c.drawPath(wavePath, line)
                }
            }
            "Rain" -> {
                line.color = 0x558B5CF6
                line.strokeWidth = 1.4f * d
                for (i in 0 until 36) {
                    val x = ((i * 53) % 100) / 100f * w
                    val sp = 120f + (i % 7) * 40f
                    val y = (t * sp * d + i * 97f * d) % (h * 0.86f)
                    c.drawLine(x, y, x - 3f * d, y + 14f * d, line)
                }
            }
            "Aurora" -> {
                val pulse = 0.82f + 0.18f * kotlin.math.sin((t * 0.45f).toDouble()).toFloat()
                auroraPaint.alpha = (150 * pulse).toInt().coerceIn(0, 170)
                auroraAltPaint.alpha = (105 * pulse).toInt().coerceIn(0, 120)
                c.drawRect(0f, 0f, w, h * 0.78f, auroraPaint)
                c.drawRect(0f, 0f, w, h * 0.78f, auroraAltPaint)
            }
            "Starfield" -> {
                for (i in 0 until 28) {
                    val x = ((i * 73) % 101) / 100f * w
                    val baseY = ((i * 47) % 89) / 100f * h
                    val y = (baseY + t * (5f + (i % 5) * 3f) * d) % (h * 0.82f)
                    val blink = 0.35f + 0.65f * (0.5f + 0.5f * kotlin.math.sin((t * (1.1f + i * 0.07f) + i).toDouble()).toFloat())
                    fill.color = (0x00FFFFFF or ((blink * 220).toInt() shl 24))
                    c.drawCircle(x, y, (0.8f + (i % 3) * 0.6f) * d, fill)
                }
                line.color = 0x447C3AED
                line.strokeWidth = 2f * d
                c.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), 190f, 160f, false, line)
            }
            else -> {
                line.color = 0x337C3AED
                line.strokeWidth = 12f * d
                c.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), 180f, 180f, false, line)
                line.color = 0xAA8B5CF6.toInt()
                line.strokeWidth = 3f * d
                c.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), 180f, 180f, false, line)
                fill.color = 0xAAB07CFF.toInt()
                for (i in 0 until 12) {
                    val px = ((i * 97) % 100) / 100f * w
                    val py = h - ((t * (18f + i * 4f) * d + i * 130f * d) % h)
                    c.drawCircle(px, py, (1.2f + (i % 3)) * d, fill)
                }
            }
        }
    }
}
