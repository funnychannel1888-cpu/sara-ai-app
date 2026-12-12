package com.sara.assistant

import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/** Neon line icons (24x24 grid) - koi font/emoji ki zaroorat nahi. */
class IconView(ctx: Context, private val name: String, private val col: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

    override fun onDraw(c: Canvas) {
        val s = minOf(width, height) / 24f
        c.save()
        c.translate((width - 24f * s) / 2f, (height - 24f * s) / 2f)
        c.scale(s, s)
        p.style = Paint.Style.STROKE
        p.color = (col and 0x00FFFFFF) or 0x44000000
        p.strokeWidth = 3.8f
        glyph(c)
        p.style = Paint.Style.STROKE
        p.color = col
        p.strokeWidth = 1.8f
        glyph(c)
        c.restore()
    }

    private fun ln(c: Canvas, a: Float, b: Float, x: Float, y: Float) = c.drawLine(a, b, x, y, p)
    private fun ring(c: Canvas, x: Float, y: Float, r: Float) = c.drawCircle(x, y, r, p)
    private fun box(c: Canvas, l: Float, t: Float, r: Float, b: Float, rad: Float) = c.drawRoundRect(RectF(l, t, r, b), rad, rad, p)
    private fun arc(c: Canvas, l: Float, t: Float, r: Float, b: Float, st: Float, sw: Float) = c.drawArc(RectF(l, t, r, b), st, sw, false, p)
    private fun dot(c: Canvas, x: Float, y: Float, r: Float) { p.style = Paint.Style.FILL; c.drawCircle(x, y, r, p); p.style = Paint.Style.STROKE }
    private fun poly(c: Canvas, vararg v: Float) {
        val path = Path()
        path.moveTo(v[0], v[1])
        var i = 2
        while (i < v.size) { path.lineTo(v[i], v[i + 1]); i += 2 }
        path.close()
        c.drawPath(path, p)
    }
    private fun pl(c: Canvas, vararg v: Float) {
        val path = Path()
        path.moveTo(v[0], v[1])
        var i = 2
        while (i < v.size) { path.lineTo(v[i], v[i + 1]); i += 2 }
        c.drawPath(path, p)
    }

    private fun glyph(c: Canvas) {
        when (name) {
            "camera" -> { box(c, 3f, 7f, 21f, 19f, 3f); box(c, 8f, 4f, 13f, 8f, 1f); ring(c, 12f, 13f, 3.5f) }
            "image" -> { box(c, 3f, 4f, 21f, 20f, 2f); ring(c, 8f, 9f, 1.5f); pl(c, 4f, 17f, 9f, 12f, 13f, 16f, 16f, 12f, 20f, 17f) }
            "gear" -> {
                ring(c, 12f, 12f, 3.2f); ring(c, 12f, 12f, 7f)
                for (k in 0 until 8) {
                    val a = Math.toRadians(k * 45.0)
                    ln(c, 12f + 7f * cos(a).toFloat(), 12f + 7f * sin(a).toFloat(), 12f + 9.8f * cos(a).toFloat(), 12f + 9.8f * sin(a).toFloat())
                }
            }
            "compass" -> { ring(c, 12f, 12f, 9f); poly(c, 15.5f, 8.5f, 13f, 13f, 8.5f, 15.5f, 11f, 11f) }
            "grid" -> { box(c, 4f, 4f, 10.5f, 10.5f, 2f); box(c, 13.5f, 4f, 20f, 10.5f, 2f); box(c, 4f, 13.5f, 10.5f, 20f, 2f); box(c, 13.5f, 13.5f, 20f, 20f, 2f) }
            "monitor" -> { box(c, 3f, 4f, 21f, 16f, 2f); ln(c, 8f, 20f, 16f, 20f); ln(c, 12f, 16f, 12f, 20f) }
            "brain" -> {
                ring(c, 8.8f, 10.5f, 4.6f); ring(c, 15.2f, 10.5f, 4.6f)
                ln(c, 12f, 6.5f, 12f, 18f); arc(c, 7f, 12f, 17f, 20f, 0f, 180f)
                arc(c, 5.5f, 8f, 10f, 13f, 200f, 200f)
            }
            "mic" -> { box(c, 9f, 3f, 15f, 13f, 3f); arc(c, 6f, 6f, 18f, 18f, 0f, 180f); ln(c, 12f, 18f, 12f, 21f); ln(c, 9f, 21f, 15f, 21f) }
            "chat" -> { box(c, 3f, 4f, 21f, 16f, 4f); pl(c, 8f, 16f, 7f, 20f, 12f, 16f); dot(c, 8.5f, 10f, 1f); dot(c, 12f, 10f, 1f); dot(c, 15.5f, 10f, 1f) }
            "wave" -> {
                val h = floatArrayOf(4f, 9f, 15f, 9f, 4f)
                for (i in 0 until 5) { val x = 4f + i * 4f; ln(c, x, 12f - h[i] / 2f, x, 12f + h[i] / 2f) }
            }
            "clock" -> { ring(c, 12f, 12f, 9f); ln(c, 12f, 7f, 12f, 12f); ln(c, 12f, 12f, 15.5f, 14f) }
            "user" -> { ring(c, 12f, 8f, 4f); arc(c, 4f, 14f, 20f, 28f, 180f, 180f) }
            "key" -> { ring(c, 7.5f, 12f, 3.5f); ln(c, 11f, 12f, 21f, 12f); ln(c, 17f, 12f, 17f, 15f); ln(c, 20f, 12f, 20f, 15f) }
            "palette" -> { ring(c, 12f, 12f, 9f); dot(c, 8f, 10f, 1.3f); dot(c, 12f, 7.5f, 1.3f); dot(c, 16f, 10f, 1.3f); dot(c, 15.5f, 15f, 1.3f) }
            "heart" -> {
                val path = Path()
                path.moveTo(12f, 20f)
                path.cubicTo(4f, 14f, 3f, 8f, 7.5f, 6f)
                path.cubicTo(10f, 5f, 11.5f, 6.5f, 12f, 8f)
                path.cubicTo(12.5f, 6.5f, 14f, 5f, 16.5f, 6f)
                path.cubicTo(21f, 8f, 20f, 14f, 12f, 20f)
                c.drawPath(path, p)
            }
            "access" -> { ring(c, 12f, 5f, 2f); ln(c, 5f, 9f, 19f, 9f); ln(c, 12f, 9f, 12f, 15f); ln(c, 12f, 15f, 8.5f, 21f); ln(c, 12f, 15f, 15.5f, 21f) }
            "lock" -> { box(c, 5f, 11f, 19f, 21f, 2.5f); arc(c, 8f, 3f, 16f, 15f, 180f, 180f); ln(c, 8f, 9f, 8f, 11f); ln(c, 16f, 9f, 16f, 11f) }
            "sliders" -> {
                ln(c, 4f, 7f, 20f, 7f); ln(c, 4f, 12f, 20f, 12f); ln(c, 4f, 17f, 20f, 17f)
                ring(c, 9f, 7f, 1.8f); ring(c, 15f, 12f, 1.8f); ring(c, 8f, 17f, 1.8f)
            }
            "shield" -> {
                val path = Path()
                path.moveTo(12f, 3f); path.lineTo(19f, 6f); path.lineTo(19f, 12f)
                path.cubicTo(19f, 17f, 15f, 20f, 12f, 21f); path.cubicTo(9f, 20f, 5f, 17f, 5f, 12f)
                path.lineTo(5f, 6f); path.close()
                c.drawPath(path, p)
            }
            "bell" -> { arc(c, 6f, 4f, 18f, 16f, 180f, 180f); ln(c, 6f, 10f, 5f, 17f); ln(c, 18f, 10f, 19f, 17f); ln(c, 4f, 17f, 20f, 17f); arc(c, 10f, 15f, 14f, 21f, 0f, 180f) }
            "globe" -> { ring(c, 12f, 12f, 9f); c.drawOval(RectF(8f, 3f, 16f, 21f), p); ln(c, 3f, 12f, 21f, 12f) }
            "info" -> { ring(c, 12f, 12f, 9f); ln(c, 12f, 11f, 12f, 17f); dot(c, 12f, 7.6f, 1.2f) }
            "search" -> { ring(c, 10.5f, 10.5f, 6.5f); ln(c, 15.5f, 15.5f, 20.5f, 20.5f) }
            "send" -> { poly(c, 3f, 11f, 21f, 3f, 14f, 21f, 11f, 13f); ln(c, 11f, 13f, 21f, 3f) }
            "star" -> {
                val path = Path()
                for (i in 0 until 10) {
                    val a = Math.toRadians(-90.0 + i * 36.0)
                    val r = if (i % 2 == 0) 9f else 3.9f
                    val x = 12f + r * cos(a).toFloat()
                    val y = 12.5f + r * sin(a).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close(); c.drawPath(path, p)
            }
            "trash" -> { box(c, 6f, 8f, 18f, 20f, 1.5f); ln(c, 4f, 7f, 20f, 7f); pl(c, 9f, 7f, 9f, 4f, 15f, 4f, 15f, 7f) }
            "bolt" -> poly(c, 13f, 3f, 6f, 13f, 11f, 13f, 10f, 21f, 18f, 10f, 13f, 10f)
            "sparkle" -> poly(c, 12f, 3f, 14f, 10f, 21f, 12f, 14f, 14f, 12f, 21f, 10f, 14f, 3f, 12f, 10f, 10f)
            "play" -> poly(c, 8f, 5f, 19f, 12f, 8f, 19f)
            "back" -> pl(c, 15f, 5f, 8f, 12f, 15f, 19f)
            "chev" -> pl(c, 9f, 5f, 16f, 12f, 9f, 19f)
            "check" -> pl(c, 5f, 12.5f, 10f, 17f, 19f, 7f)
            "plus" -> { ln(c, 12f, 5f, 12f, 19f); ln(c, 5f, 12f, 19f, 12f) }
            "home" -> { pl(c, 3f, 11f, 12f, 3f, 21f, 11f); pl(c, 5f, 10f, 5f, 20f, 19f, 20f, 19f, 10f) }
            "volume" -> { poly(c, 4f, 10f, 8f, 10f, 13f, 6f, 13f, 18f, 8f, 14f, 4f, 14f); arc(c, 11f, 8f, 18f, 16f, -60f, 120f); arc(c, 11f, 5f, 21f, 19f, -60f, 120f) }
            "power" -> { arc(c, 5f, 5f, 19f, 19f, -60f, 300f); ln(c, 12f, 3f, 12f, 12f) }
            "moon" -> {
                val path = Path()
                path.moveTo(15f, 4f)
                path.cubicTo(8f, 5f, 5f, 11f, 7.5f, 16.5f)
                path.cubicTo(10f, 21f, 17f, 21f, 20f, 16f)
                path.cubicTo(13f, 17f, 10f, 10f, 15f, 4f)
                c.drawPath(path, p)
            }
            "sun" -> {
                ring(c, 12f, 12f, 4f)
                for (k in 0 until 8) {
                    val a = Math.toRadians(k * 45.0)
                    ln(c, 12f + 6.8f * cos(a).toFloat(), 12f + 6.8f * sin(a).toFloat(), 12f + 9.5f * cos(a).toFloat(), 12f + 9.5f * sin(a).toFloat())
                }
            }
            "auto" -> { ring(c, 12f, 12f, 8f); p.style = Paint.Style.FILL; c.drawArc(RectF(4f, 4f, 20f, 20f), 90f, 180f, true, p); p.style = Paint.Style.STROKE }
            "smile" -> { ring(c, 12f, 12f, 9f); dot(c, 9f, 10f, 1f); dot(c, 15f, 10f, 1f); arc(c, 8f, 9f, 16f, 17f, 20f, 140f) }
            "chip" -> {
                box(c, 6f, 6f, 18f, 18f, 2f)
                ln(c, 9f, 3f, 9f, 6f); ln(c, 12f, 3f, 12f, 6f); ln(c, 15f, 3f, 15f, 6f)
                ln(c, 9f, 18f, 9f, 21f); ln(c, 12f, 18f, 12f, 21f); ln(c, 15f, 18f, 15f, 21f)
                ln(c, 3f, 9f, 6f, 9f); ln(c, 3f, 12f, 6f, 12f); ln(c, 3f, 15f, 6f, 15f)
                ln(c, 18f, 9f, 21f, 9f); ln(c, 18f, 12f, 21f, 12f); ln(c, 18f, 15f, 21f, 15f)
                pl(c, 9.5f, 15f, 12f, 9f, 14.5f, 15f); ln(c, 10.4f, 13f, 13.6f, 13f)
            }
            "phone" -> { box(c, 7f, 2.5f, 17f, 21.5f, 2.5f); ln(c, 10.5f, 18.5f, 13.5f, 18.5f) }
            "link" -> {
                c.save(); c.rotate(-45f, 12f, 12f)
                box(c, 2.5f, 8.5f, 12.5f, 15.5f, 3.5f); box(c, 11.5f, 8.5f, 21.5f, 15.5f, 3.5f); ln(c, 8f, 12f, 16f, 12f)
                c.restore()
            }
            "db" -> {
                arc(c, 5f, 3f, 19f, 9f, 0f, 360f)
                ln(c, 5f, 6f, 5f, 18f); ln(c, 19f, 6f, 19f, 18f)
                arc(c, 5f, 7.5f, 19f, 13.5f, 0f, 180f); arc(c, 5f, 12f, 19f, 18f, 0f, 180f); arc(c, 5f, 15f, 19f, 21f, 0f, 180f)
            }
            "rocket" -> {
                poly(c, 12f, 2.5f, 16f, 9f, 16f, 15f, 8f, 15f, 8f, 9f); ring(c, 12f, 10f, 1.7f)
                pl(c, 8f, 12.5f, 5f, 17f, 8f, 16f); pl(c, 16f, 12.5f, 19f, 17f, 16f, 16f); pl(c, 10.5f, 17f, 12f, 21.5f, 13.5f, 17f)
            }
            "refresh" -> { arc(c, 5f, 5f, 19f, 19f, 40f, 270f); pl(c, 17.5f, 2.5f, 18.6f, 7.4f, 13.8f, 8.2f) }
            "crown" -> { poly(c, 3.5f, 18f, 3f, 7.5f, 8.2f, 12f, 12f, 4.5f, 15.8f, 12f, 21f, 7.5f, 20.5f, 18f); ln(c, 4f, 21f, 20f, 21f) }
            "circle" -> ring(c, 12f, 12f, 8f)
            "book" -> { box(c, 4f, 4f, 20f, 20f, 2f); ln(c, 12f, 4f, 12f, 20f) }
            else -> ring(c, 12f, 12f, 8f)
        }
    }
}
