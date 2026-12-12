package com.sara.assistant

import android.content.Context
import android.content.res.Resources
import android.graphics.*
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * SARA ka naya dashboard: user ki di hui tasveer (941x1672) poori screen par, uske upar:
 *  - zinda animation: aankhen jhapakti hain, awaaz ke saath hont, aur thori ke neeche rakha hua haath halka sa hilta hai
 *    (sar bilkul sakin; haath ek mesh-warp se aaram se hilta hai, kinare jame rehte hain, koi seam nahi)
 *  - zinda status pill, bubble (aakhri jawab), version card, mic ke ird-gird rings
 *  - tap wale hisse (settings, mic, camera, gallery, chat)
 * Tasveer ke andar jo likha hai (bubble/card/pill) uske upar apni asli (dynamic) cheezein banti hain.
 */
class DashView(ctx: Context, private val onAct: (String) -> Unit) : View(ctx) {
    companion object {
        // tasveer ka jo hissa dikhta hai (upar ka nakli status bar kata hua)
        private const val SX0 = 28; private const val SY0 = 70; private const val SW = 885; private const val SH = 1602
        // haath wala hissa (art ke pixel)
        private const val HX = 405; private const val HY = 512; private const val HW = 140; private const val HH = 188
        private const val MW = 10; private const val MH = 12
        private var art: Bitmap? = null
        @Synchronized private fun load(res: Resources): Bitmap {
            art?.let { return it }
            val b = BitmapFactory.decodeResource(res, R.drawable.sara_dash)
            art = b
            return b
        }
    }

    private val bmp: Bitmap = load(resources)
    private val handBmp: Bitmap = Bitmap.createBitmap(bmp, HX, HY, HW, HH)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val lipShader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    private val lipPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = lipShader }
    private val verts = FloatArray((MW + 1) * (MH + 1) * 2)
    private val mf = FloatArray(2)
    private val t0 = System.nanoTime()
    private var s = 1f
    private var ox = 0f
    private var oy = 0f
    private var mOpen = 0f
    private var wide = 0f
    private var blinkAt = 2.2f
    private var blinkStart = -1f
    private var blinkP = 0f
    private var secondBlink = false
    private var pressed: String? = null
    private var netOk = true
    private var netAt = 0L
    private var verName = ""
    private val lidL: Int = skinAt(380, 516)
    private val lidR: Int = skinAt(472, 501)

    // aankhon ke almond (art ke coordinates)
    private val eyeL = Path().apply {
        moveTo(346f, 498f); cubicTo(356f, 486f, 372f, 481f, 386f, 484f); cubicTo(397f, 486f, 404f, 490f, 407f, 494f)
        cubicTo(400f, 503f, 385f, 508f, 370f, 506f); cubicTo(360f, 505f, 351f, 502f, 346f, 498f); close()
    }
    private val eyeR = Path().apply {
        moveTo(450f, 484f); cubicTo(458f, 476f, 470f, 471f, 482f, 472f); cubicTo(488f, 473f, 492f, 474f, 495f, 476f)
        cubicTo(492f, 483f, 484f, 490f, 472f, 491f); cubicTo(462f, 492f, 455f, 489f, 450f, 484f); close()
    }
    private val lipLocal = Path().apply {
        moveTo(-27f, -0.5f); quadTo(-15f, 16.5f, 0f, 16.5f); quadTo(15f, 16.5f, 27f, -0.5f); quadTo(0f, 3f, -27f, -0.5f); close()
    }
    private val bubbleRect = RectF(542f, 258f, 900f, 388f)
    private val cardRect = RectF(693f, 655f, 921f, 938f)
    private val pillRect = RectF(578f, 103f, 776f, 181f)
    private val chevRect = RectF(370f, 1545f, 572f, 1645f)
    private val layoutCache = HashMap<String, StaticLayout>()

    init {
        try { verName = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "" } catch (_: Exception) { }
        isClickable = true
    }

    private fun skinAt(x: Int, y: Int): Int = try { Color.rgb(Color.red(bmp.getPixel(x, y)), Color.green(bmp.getPixel(x, y)), Color.blue(bmp.getPixel(x, y))) } catch (_: Exception) { 0xFFF4CBC4.toInt() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (w <= 0 || h <= 0) return
        s = minOf(w / SW.toFloat(), h / SH.toFloat())
        ox = (w - SW * s) / 2f - SX0 * s
        oy = h - SH * s - SY0 * s
    }

    private fun sm(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3f - 2f * t) }

    // ---------------- draw ----------------
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val t = (System.nanoTime() - t0) / 1e9f
        Brain.mouth(mf)
        val lipOn = Store.b("lip", true)
        val tgtOpen = if (lipOn) sm(0.035f, 0.38f, mf[0].coerceIn(0f, 1f)) else 0f
        val tgtWide = if (lipOn) sm(0.035f, 0.22f, mf[1].coerceIn(0f, 1f)) else 0f
        mOpen += (tgtOpen - mOpen) * (if (tgtOpen > mOpen) 0.58f else 0.32f)
        wide += (tgtWide - wide) * 0.36f
        updateBlink(t)
        drawArt(c, w, h)
        c.save(); c.translate(ox, oy); c.scale(s, s)
        drawHand(c, t)
        drawEyes(c)
        drawMouth(c)
        drawPill(c)
        drawBubble(c)
        drawCard(c)
        drawMic(c, t)
        drawPressed(c)
        c.restore()
        postInvalidateDelayed(33)
    }

    private fun drawArt(c: Canvas, w: Float, h: Float) {
        val src = Rect(SX0, SY0, SX0 + SW, SY0 + SH)
        val dl = ox + SX0 * s; val dt = oy + SY0 * s; val dr = dl + SW * s; val db = dt + SH * s
        // kinaron ke khali hisse: tasveer ke kinare ki patli patti kheench kar bhar do
        if (dt > 0.5f) c.drawBitmap(bmp, Rect(SX0, SY0, SX0 + SW, SY0 + 4), RectF(0f, 0f, w, dt + 1f), paint)
        if (db < h - 0.5f) c.drawBitmap(bmp, Rect(SX0, SY0 + SH - 4, SX0 + SW, SY0 + SH), RectF(0f, db - 1f, w, h), paint)
        if (dl > 0.5f) c.drawBitmap(bmp, Rect(SX0, SY0, SX0 + 4, SY0 + SH), RectF(0f, dt, dl + 1f, db), paint)
        if (dr < w - 0.5f) c.drawBitmap(bmp, Rect(SX0 + SW - 4, SY0, SX0 + SW, SY0 + SH), RectF(dr - 1f, dt, w, db), paint)
        c.drawBitmap(bmp, src, RectF(dl, dt, dr, db), paint)
    }

    // ---------------- haath: aaram se hilta hai, kinare jame ----------------
    private fun drawHand(c: Canvas, t: Float) {
        if (!Store.b("anim", true)) return
        val amp = 1f + 0.7f * mOpen
        var idx = 0
        for (j in 0..MH) for (i in 0..MW) {
            val px = i * HW / MW.toFloat(); val py = j * HH / MH.toFloat()
            val ax = HX + px; val ay = HY + py
            val bump = sin(PI.toFloat() * px / HW) * sin(PI.toFloat() * py / HH)
            val lineX = if (ay < 535f) 505f else if (ay < 640f) 505f - (ay - 535f) * 0.68f else 433.6f
            val hm = sm(0f, 22f, ax - lineX)                       // chehra (haath ke baayen taraf) sakin
            val k = ((700f - ay) / 188f).coerceIn(0f, 1f)           // kalai (neeche) kam, muththi (upar) zyada
            val wgt = bump * hm * k * sqrt(k)
            val dx = 2.6f * amp * sin(t * 1.85f) * wgt + 0.7f * sin(t * 3.7f + 0.6f) * wgt
            val dy = 1.7f * amp * sin(t * 1.85f + 1.1f) * wgt
            verts[idx++] = px + dx
            verts[idx++] = py + dy
        }
        c.save(); c.translate(HX.toFloat(), HY.toFloat())
        c.drawBitmapMesh(handBmp, MW, MH, verts, 0, null, 0, paint)
        c.restore()
    }

    // ---------------- aankhen ----------------
    private fun updateBlink(t: Float) {
        if (!Store.b("blink", true)) { blinkP = 0f; return }
        if (blinkStart < 0f && t > blinkAt) blinkStart = t
        if (blinkStart >= 0f) {
            val d = t - blinkStart
            blinkP = when {
                d < 0.07f -> d / 0.07f
                d < 0.12f -> 1f
                d < 0.23f -> 1f - (d - 0.12f) / 0.11f
                else -> {
                    blinkStart = -1f
                    if (!secondBlink && (0..4).random() == 0) { secondBlink = true; blinkAt = t + 0.18f } else { secondBlink = false; blinkAt = t + 2.4f + (0..30).random() / 10f }
                    0f
                }
            }
        } else blinkP = 0f
    }

    private fun drawLid(c: Canvas, almond: Path, ax: Float, ay: Float, bx: Float, by: Float, top: Float, bottom: Float, color: Int, p: Float) {
        val cy = (top - 6f) + p * ((bottom + 8f) - (top - 6f))
        val cx = (ax + bx) / 2f
        val lid = Path().apply {
            moveTo(ax - 8f, top - 14f); lineTo(bx + 8f, top - 14f); lineTo(bx + 8f, by)
            lineTo(bx, by); quadTo(cx, cy, ax, ay); lineTo(ax - 8f, ay); close()
        }
        c.save(); c.clipPath(almond)
        fill.color = color; fill.style = Paint.Style.FILL
        c.drawPath(lid, fill)
        c.restore()
        if (p > 0.25f) {
            val lash = Path().apply { moveTo(ax, ay); quadTo(cx, cy, bx, by) }
            stroke.color = 0xFF2B1722.toInt(); stroke.alpha = (255 * sm(0.25f, 0.8f, p)).toInt(); stroke.strokeWidth = 2.5f
            c.drawPath(lash, stroke); stroke.alpha = 255
        }
    }

    private fun drawEyes(c: Canvas) {
        val p = blinkP
        if (p < 0.02f) return
        drawLid(c, eyeL, 346f, 498f, 407f, 494f, 482f, 507f, lidL, p)
        drawLid(c, eyeR, 450f, 484f, 495f, 476f, 472f, 491f, lidR, p)
    }

    // ---------------- hont (awaaz ke saath) ----------------
    private fun drawMouth(c: Canvas) {
        if (mOpen < 0.045f) return
        val rx = 11f + 6f * mOpen + 3f * wide
        val ry = 0.8f + 8.5f * mOpen
        val m = Matrix().apply { setRotate(-10.7f); postTranslate(438f, 571f) }
        val cav = Path().apply { addOval(RectF(-rx, -ry * 0.5f, rx, ry), Path.Direction.CW); transform(m) }
        fill.style = Paint.Style.FILL
        fill.color = 0xFF541027.toInt(); c.drawPath(cav, fill)
        if (mOpen > 0.3f) {
            val teeth = Path().apply { addRoundRect(RectF(-rx * 0.72f, -ry * 0.45f, rx * 0.72f, ry * 0.12f), 2f, 2f, Path.Direction.CW); transform(m) }
            fill.color = 0xFFF2E3E7.toInt(); c.drawPath(teeth, fill)
        }
        // neeche ka hont asli tasveer ka hissa hai, bas neeche khisakta hai
        val dy = ry * 0.95f
        val rad = (-10.7f * PI / 180.0).toFloat()
        val vx = -sin(rad) * dy
        val vy = cos(rad) * dy
        lipShader.setLocalMatrix(Matrix().apply { setTranslate(vx, vy) })
        val lp = Path(lipLocal); lp.offset(0f, dy); lp.transform(m)
        c.drawPath(lp, lipPaint)
    }

    // ---------------- zinda panels ----------------
    private fun netNow(): Boolean {
        val n = System.currentTimeMillis()
        if (n - netAt > 3000L) {
            netAt = n
            netOk = try {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val caps = cm.getNetworkCapabilities(cm.activeNetwork)
                caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            } catch (_: Throwable) { true }
        }
        return netOk
    }

    private fun drawPill(c: Canvas) {
        val keyless = Store.s("key").isBlank() && Store.s("or_key").isBlank()
        val label: String
        val col: Int
        when {
            !netNow() -> { label = "Offline"; col = 0xFFEF4444.toInt() }
            Brain.active && mf[0] > 0.06f -> { label = "Speaking"; col = 0xFFA78BFA.toInt() }
            Brain.active && Brain.micOn -> { label = "Listening"; col = 0xFF22D3EE.toInt() }
            Brain.active && !Brain.ready -> { label = "Connecting"; col = 0xFFF59E0B.toInt() }
            Brain.active -> { label = "Ready"; col = 0xFF34D399.toInt() }
            keyless -> { label = "Set key"; col = 0xFFF59E0B.toInt() }
            else -> { label = "Online"; col = 0xFF22C55E.toInt() }
        }
        fill.style = Paint.Style.FILL; fill.color = 0xFF061A22.toInt()
        c.drawRoundRect(pillRect, 39f, 39f, fill)
        stroke.color = col; stroke.strokeWidth = 4f; stroke.setShadowLayer(14f, 0f, 0f, col)
        c.drawRoundRect(pillRect, 39f, 39f, stroke); stroke.clearShadowLayer()
        fill.color = col; c.drawCircle(618f, 142f, 14f, fill)
        tp.typeface = Typeface.DEFAULT_BOLD; tp.color = col; tp.textSize = 38f
        while (tp.measureText(label) > 112f && tp.textSize > 20f) tp.textSize -= 2f
        c.drawText(label, 644f, 142f + tp.textSize * 0.36f, tp)
    }

    private fun layout(text: String, size: Float, width: Int, colr: Int, bold: Boolean, maxLines: Int): StaticLayout {
        val key = "$text|$size|$width|$colr|$bold|$maxLines"
        layoutCache[key]?.let { return it }
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = colr; typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT }
        val l = StaticLayout.Builder.obtain(text, 0, text.length, p, width).setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        if (layoutCache.size > 40) layoutCache.clear()
        layoutCache[key] = l
        return l
    }

    private fun lastReply(): String {
        try {
            var i = Brain.msgs.size - 1
            while (i >= 0) {
                val m = Brain.msgs.getOrNull(i)
                if (m != null && m.r != "u" && m.t.isNotBlank()) return m.t.replace('\n', ' ').trim()
                i--
            }
        } catch (_: Throwable) { }
        return ""
    }

    private fun drawBubble(c: Canvas) {
        fill.style = Paint.Style.FILL; fill.color = 0xF2141862.toInt()
        c.drawRoundRect(bubbleRect, 32f, 32f, fill)
        val tail = Path().apply { moveTo(586f, 384f); lineTo(572f, 420f); lineTo(634f, 384f); close() }
        c.drawPath(tail, fill)
        stroke.shader = LinearGradient(542f, 258f, 900f, 388f, 0xFF8B5CF6.toInt(), 0xFF22D3EE.toInt(), Shader.TileMode.CLAMP)
        stroke.strokeWidth = 3.5f
        c.drawRoundRect(bubbleRect, 32f, 32f, stroke)
        c.drawPath(Path().apply { moveTo(590f, 387f); lineTo(572f, 420f); lineTo(630f, 387f) }, stroke)
        stroke.shader = null
        val reply = lastReply()
        c.save(); c.translate(572f, 282f)
        if (reply.isEmpty()) {
            val nm = Store.s("user").ifBlank { "Friend" }
            layout("Hello $nm!", 38f, 300, 0xFFFFFFFF.toInt(), true, 1).draw(c)
            c.translate(0f, 52f)
            layout("How can I help you today?", 29f, 300, 0xFFDDE3FF.toInt(), false, 2).draw(c)
        } else {
            layout(reply, 28f, 300, 0xFFFFFFFF.toInt(), false, 3).draw(c)
        }
        c.restore()
    }

    private fun drawCard(c: Canvas) {
        fill.style = Paint.Style.FILL; fill.color = 0xE60A1750.toInt()
        c.drawRoundRect(cardRect, 28f, 28f, fill)
        stroke.color = 0xFF38BDF8.toInt(); stroke.strokeWidth = 3f; stroke.setShadowLayer(12f, 0f, 0f, 0xFF38BDF8.toInt())
        c.drawRoundRect(cardRect, 28f, 28f, stroke); stroke.clearShadowLayer()
        // taaj
        val crown = Path().apply {
            moveTo(772f, 742f); lineTo(768f, 702f); lineTo(789f, 722f); lineTo(807f, 690f); lineTo(825f, 722f); lineTo(846f, 702f); lineTo(842f, 742f); close()
        }
        stroke.shader = LinearGradient(768f, 690f, 846f, 742f, 0xFF8B5CF6.toInt(), 0xFF22D3EE.toInt(), Shader.TileMode.CLAMP); stroke.strokeWidth = 4.5f
        c.drawPath(crown, stroke); stroke.shader = null
        // title + version
        tp.typeface = Typeface.DEFAULT_BOLD; tp.textSize = 36f
        val a = "SARA AI"; val v = if (verName.isNotBlank()) " v$verName" else ""
        tp.textSize = 36f
        val wa = tp.measureText(a)
        tp.textSize = 26f; val wv = tp.measureText(v)
        val startX = 807f - (wa + wv) / 2f
        tp.textSize = 36f; tp.color = 0xFFFFFFFF.toInt(); c.drawText(a, startX, 796f, tp)
        tp.textSize = 26f; tp.color = 0xFFA78BFA.toInt(); tp.typeface = Typeface.DEFAULT; c.drawText(v, startX + wa, 796f, tp)
        val rows = listOf("Smart \u2022 Fast", "Multilingual", "Always With You")
        for ((i, r) in rows.withIndex()) {
            val y = 846f + i * 38f
            stroke.color = 0xFF38BDF8.toInt(); stroke.strokeWidth = 2.5f
            c.drawCircle(727f, y - 9f, 12f, stroke)
            c.drawPath(Path().apply { moveTo(721f, y - 9f); lineTo(726f, y - 4f); lineTo(734f, y - 15f) }, stroke)
            tp.typeface = Typeface.DEFAULT; tp.textSize = 27f; tp.color = 0xFFFFFFFF.toInt()
            c.drawText(r, 750f, y, tp)
        }
    }

    private fun drawMic(c: Canvas, t: Float) {
        if (!Brain.active) return
        val col = if (mf[0] > 0.06f) 0xFFA78BFA.toInt() else 0xFF22D3EE.toInt()
        for (k in 0..2) {
            val ph = (t * 0.75f + k / 3f) % 1f
            stroke.color = col; stroke.alpha = ((1f - ph) * 150).toInt(); stroke.strokeWidth = 4f
            c.drawCircle(471f, 1420f, 122f + ph * 72f, stroke)
        }
        stroke.alpha = 255
        fill.style = Paint.Style.FILL; fill.color = (col and 0x00FFFFFF) or 0x22000000
        c.drawCircle(471f, 1420f, 118f, fill)
    }

    private fun drawPressed(c: Canvas) {
        val z = pressed ?: return
        fill.style = Paint.Style.FILL; fill.color = 0x33FFFFFF
        when (z) {
            "settings" -> c.drawCircle(858f, 142f, 56f, fill)
            "camera" -> c.drawCircle(176f, 1420f, 66f, fill)
            "gallery" -> c.drawCircle(767f, 1420f, 66f, fill)
            "mic" -> c.drawCircle(471f, 1420f, 118f, fill)
            "profile" -> c.drawCircle(105f, 150f, 68f, fill)
            "diag" -> c.drawRoundRect(pillRect, 39f, 39f, fill)
            "chat" -> c.drawRoundRect(chevRect, 30f, 30f, fill)
            "features" -> c.drawRoundRect(cardRect, 28f, 28f, fill)
        }
    }

    // ---------------- touch ----------------
    private fun dist(x: Float, y: Float, cx: Float, cy: Float): Float { val dx = x - cx; val dy = y - cy; return sqrt(dx * dx + dy * dy) }

    private fun zone(sx: Float, sy: Float): String? {
        if (s <= 0f) return null
        val x = (sx - ox) / s; val y = (sy - oy) / s
        return when {
            dist(x, y, 858f, 142f) < 60f -> "settings"
            dist(x, y, 471f, 1420f) < 125f -> "mic"
            dist(x, y, 176f, 1420f) < 72f -> "camera"
            dist(x, y, 767f, 1420f) < 72f -> "gallery"
            chevRect.contains(x, y) -> "chat"
            bubbleRect.contains(x, y) -> "chat"
            pillRect.contains(x, y) -> "diag"
            cardRect.contains(x, y) -> "features"
            dist(x, y, 105f, 150f) < 72f -> "profile"
            else -> null
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = zone(e.x, e.y); invalidate(); return pressed != null }
            MotionEvent.ACTION_MOVE -> { if (pressed != null && zone(e.x, e.y) != pressed) { pressed = null; invalidate() } }
            MotionEvent.ACTION_UP -> {
                val z = pressed; pressed = null; invalidate()
                if (z != null && zone(e.x, e.y) == z) { performClick(); onAct(z) }
            }
            MotionEvent.ACTION_CANCEL -> { pressed = null; invalidate() }
        }
        return pressed != null
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}
