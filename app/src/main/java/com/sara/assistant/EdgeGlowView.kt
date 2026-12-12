package com.sara.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import kotlin.math.sin

/** Screen ke kinaron par chamak: SARA sun rahi ho ya bol rahi ho to dhimi/tez roshni. */
class EdgeGlowView(ctx: Context) : View(ctx) {
    private val p = Paint()
    private val mf = FloatArray(2)
    private var amp = 0f
    private val t0 = System.nanoTime()
    private val d = resources.displayMetrics.density

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        if (!Brain.active) { amp = 0f; postInvalidateDelayed(300); return }
        val t = (System.nanoTime() - t0) / 1e9f
        Brain.mouth(mf)
        val target = if (Brain.ready) (0.25f + (mf[0] * 3f).coerceIn(0f, 0.75f)) else 0.1f
        amp += (target - amp) * 0.15f
        val pulse = 0.75f + 0.25f * sin(t * 2.2f)
        val a = (amp * pulse * 200f).toInt().coerceIn(0, 230)
        val col = (a shl 24) or 0x00A855F7
        val none = 0x00A855F7
        val e = (14f + amp * 26f) * d
        p.shader = LinearGradient(0f, 0f, e, 0f, col, none, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, e, h, p)
        p.shader = LinearGradient(w, 0f, w - e, 0f, col, none, Shader.TileMode.CLAMP); c.drawRect(w - e, 0f, w, h, p)
        p.shader = LinearGradient(0f, 0f, 0f, e, col, none, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w, e, p)
        p.shader = LinearGradient(0f, h, 0f, h - e, col, none, Shader.TileMode.CLAMP); c.drawRect(0f, h - e, w, h, p)
        p.shader = null
        postInvalidateOnAnimation()
    }
}
