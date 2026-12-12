package com.sara.assistant

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import java.lang.ref.WeakReference

/**
 * Character ki "harkat". Character ek hi tasveer hai, isliye asli haath/paon nahi hilte:
 * baith/khari/portrait poori tasveer ko neeche-upar-zoom karte hain, aur hello par ek banaya hua haath hilta hai.
 * (Asli haath-paon ke liye alag-alag hisson wala character chahiye.)
 */
object Pose {
    @Volatile private var base = "stand"
    @Volatile private var prev = "stand"
    @Volatile private var base0 = 0L
    @Volatile private var shot = ""
    @Volatile private var shot0 = 0L
    private var view: WeakReference<View>? = null
    private const val TRANS_MS = 650f
    private const val SHOT_MS = 2600f
    private val hand = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    fun attach(v: View) { view = WeakReference(v) }
    private fun poke() { view?.get()?.postInvalidateOnAnimation() }

    fun set(p: String): String {
        val k = p.trim().lowercase()
        when {
            k in setOf("sit", "baith", "baitho", "baithna", "seated") -> setBase("sit")
            k in setOf("stand", "khadi", "khari", "khadi ho", "standing") -> setBase("stand")
            k in setOf("portrait", "face", "closeup", "close-up") -> setBase("portrait")
            k in setOf("wave", "hello", "hi", "salam", "greet", "bye") -> startShot("wave")
            k in setOf("nod", "haan", "yes") -> startShot("nod")
            k in setOf("shake", "na", "no", "nahi") -> startShot("shake")
            k in setOf("jump", "kood", "khush") -> startShot("jump")
            k in setOf("bow", "jhuko", "salaam") -> startShot("bow")
            else -> return "pose samajh nahi aaya: $p (wave, sit, stand, portrait, nod, shake, jump, bow)"
        }
        poke()
        return "ho gaya: $k"
    }

    private fun setBase(b: String) { if (b != base) { prev = base; base = b; base0 = System.nanoTime() } }
    private fun startShot(s: String) { shot = s; shot0 = System.nanoTime() }

    /** Animation chal rahi ho to true (taaki view dobara bane). */
    fun active(): Boolean = shot.isNotEmpty() || (System.nanoTime() - base0) / 1e6f < TRANS_MS + 50f

    private fun vals(b: String): FloatArray = when (b) {
        "sit" -> floatArrayOf(1f, 0.13f, 0.88f)
        "portrait" -> floatArrayOf(1.45f, 0f, 1f)
        else -> floatArrayOf(1f, 0f, 1f)
    }

    /** onDraw mein character se pehle: save + transform. Baad mein end() zaroor bulao. */
    fun begin(c: Canvas, w: Float, h: Float, top: Float): Float {
        c.save()
        val e0 = ((System.nanoTime() - base0) / 1e6f / TRANS_MS).coerceIn(0f, 1f)
        val e = e0 * e0 * (3f - 2f * e0)
        val a = vals(prev); val b = vals(base)
        val sc = a[0] + (b[0] - a[0]) * e
        val dy = (a[1] + (b[1] - a[1]) * e) * h
        val sy = a[2] + (b[2] - a[2]) * e
        val py = if (base == "portrait" || prev == "portrait") top + h * 0.10f else h
        c.translate(0f, dy)
        c.scale(sc, sc * sy, w / 2f, py)
        var p = -1f
        if (shot.isNotEmpty()) {
            p = (System.nanoTime() - shot0) / 1e6f / SHOT_MS
            if (p >= 1f) { shot = ""; p = -1f }
        }
        if (p >= 0f) {
            val pi = Math.PI.toFloat()
            when (shot) {
                "nod" -> c.translate(0f, Math.sin(p * pi * 4.0).toFloat() * 0.014f * h)
                "shake" -> c.rotate(Math.sin(p * pi * 6.0).toFloat() * 4f, w / 2f, top + h * 0.25f)
                "jump" -> c.translate(0f, -Math.abs(Math.sin(p * pi * 2.0)).toFloat() * 0.06f * h)
                "bow" -> c.rotate(Math.sin(p * pi.toDouble()).toFloat() * 9f, w / 2f, h)
                "wave" -> c.rotate(Math.sin(p * pi * 5.0).toFloat() * 1.2f, w / 2f, h)
            }
        }
        return p
    }

    /** p = begin() ka wapas diya hua; wave ho to haath banao. */
    fun end(c: Canvas, w: Float, h: Float, p: Float) {
        if (p >= 0f && shot == "wave") drawHand(c, w, h, p)
        c.restore()
    }

    private fun drawHand(c: Canvas, w: Float, h: Float, p: Float) {
        val fade = minOf(p / 0.12f, (1f - p) / 0.12f, 1f).coerceIn(0f, 1f)
        val ang = -18f + Math.sin(p * Math.PI * 7.0).toFloat() * 28f
        val wx = w * 0.82f; val wy = h * 0.60f           // kalai
        val u = w * 0.05f
        hand.alpha = (255 * fade).toInt()
        hand.color = (hand.color and 0x00FFFFFF) or (hand.alpha shl 24)
        c.save()
        // bazu (neeche se kalai tak)
        hand.style = Paint.Style.STROKE; hand.strokeCap = Paint.Cap.ROUND; hand.strokeWidth = u * 1.5f
        hand.color = 0xFFE8B896.toInt(); hand.alpha = (255 * fade).toInt()
        c.drawLine(w * 0.93f, h * 0.86f, wx, wy, hand)
        c.rotate(ang, wx, wy)
        hand.style = Paint.Style.FILL
        hand.color = 0xFFF2C9A5.toInt(); hand.alpha = (255 * fade).toInt()
        rect.set(wx - u * 1.1f, wy - u * 2.1f, wx + u * 1.1f, wy)          // hatheli
        c.drawRoundRect(rect, u * 0.6f, u * 0.6f, hand)
        for (i in 0..3) {                                                      // ungliyan
            val fx = wx - u * 0.95f + i * u * 0.63f
            val len = if (i == 1 || i == 2) u * 1.7f else u * 1.4f
            rect.set(fx - u * 0.22f, wy - u * 2.1f - len, fx + u * 0.22f, wy - u * 1.7f)
            c.drawRoundRect(rect, u * 0.22f, u * 0.22f, hand)
        }
        rect.set(wx + u * 0.9f, wy - u * 1.6f, wx + u * 1.9f, wy - u * 1.1f)   // angoothha
        c.drawRoundRect(rect, u * 0.25f, u * 0.25f, hand)
        c.restore()
    }
}
