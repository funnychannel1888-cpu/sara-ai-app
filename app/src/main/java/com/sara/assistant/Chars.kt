package com.sara.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

/** Character library: images filesdir/characters mein, har ki settings (zoom, jagah, hont) Store "charcfg" mein. */
object Chars {
    class C(var zoom: Float = 1f, var ox: Float = 0f, var oy: Float = 0f, var mouth: Boolean = false,
            var mx: Float = 0.5f, var my: Float = 0.3f, var ms: Float = 0.03f)

    /** Jab bhi character ya uski settings badlein, ye badhta hai (CharView isse dobara load karta hai). */
    @Volatile var ver = 0

    fun folder(ctx: Context): File = File(ctx.filesDir, "characters").also { it.mkdirs() }
    fun activeName(): String = Store.s("avatarFile")

    fun activeFile(ctx: Context): File? {
        val n = activeName()
        val f = if (n.isNotBlank()) File(folder(ctx), n) else File(ctx.filesDir, "avatar.png")
        return if (f.isFile) f else null
    }

    fun select(name: String) { Store.put("avatarFile", name); ver++ }

    fun list(ctx: Context): List<File> =
        folder(ctx).listFiles()?.filter { it.isFile && (it.extension.equals("jpg", true) || it.extension.equals("png", true)) }
            ?.sortedByDescending { it.lastModified() }.orEmpty()

    // ---------- settings per character ----------
    private fun key(): String = activeName().ifBlank { "avatar.png" }

    fun cfg(): C {
        val c = C()
        try {
            val o = JSONObject(Store.s("charcfg", "{}")).optJSONObject(key()) ?: return c
            c.zoom = o.optDouble("zoom", 1.0).toFloat()
            c.ox = o.optDouble("ox", 0.0).toFloat()
            c.oy = o.optDouble("oy", 0.0).toFloat()
            c.mouth = o.optBoolean("mouth", false)
            c.mx = o.optDouble("mx", 0.5).toFloat()
            c.my = o.optDouble("my", 0.3).toFloat()
            c.ms = o.optDouble("ms", 0.03).toFloat()
        } catch (_: Exception) { }
        return c
    }

    fun saveCfg(c: C) {
        try {
            val all = try { JSONObject(Store.s("charcfg", "{}")) } catch (_: Exception) { JSONObject() }
            all.put(key(), JSONObject().put("zoom", c.zoom.toDouble()).put("ox", c.ox.toDouble()).put("oy", c.oy.toDouble())
                .put("mouth", c.mouth).put("mx", c.mx.toDouble()).put("my", c.my.toDouble()).put("ms", c.ms.toDouble()))
            Store.put("charcfg", all.toString())
        } catch (_: Exception) { }
        ver++
    }

    // ---------- bitmap cache (ek hi baar decode, baar baar nahi) ----------
    private var bmKey = ""
    private var bm: Bitmap? = null

    private fun decode(f: File, maxDim: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0) return null
        var ss = 1
        while (maxOf(o.outWidth, o.outHeight) / ss > maxDim) ss *= 2
        return try { BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = ss }) }
        catch (_: OutOfMemoryError) { null }
    }

    @Synchronized fun bitmap(f: File): Bitmap? {
        val k = f.path + f.lastModified()
        if (k == bmKey && bm != null) return bm
        bm = null
        bm = decode(f, 1600)
        bmKey = k
        return bm
    }

    private val thumbs = LinkedHashMap<String, Bitmap>()
    @Synchronized fun thumb(f: File): Bitmap? {
        val k = f.path + f.lastModified()
        thumbs[k]?.let { return it }
        val b = decode(f, 320) ?: return null
        thumbs[k] = b
        while (thumbs.size > 8) thumbs.remove(thumbs.keys.first())
        return b
    }

    fun activeBitmap(ctx: Context): Bitmap? = activeFile(ctx)?.let { bitmap(it) }

    // ---------- add / delete ----------
    fun delete(ctx: Context, f: File) {
        val wasActive = activeName() == f.name
        f.delete()
        File(f.parentFile, f.nameWithoutExtension + "." + f.extension + ".orig").delete()
        if (wasActive) select("")
        try {
            val all = JSONObject(Store.s("charcfg", "{}")); all.remove(f.name); Store.put("charcfg", all.toString())
        } catch (_: Exception) { }
        ver++
    }

    private fun orig(f: File) = File(f.parentFile, f.name + ".orig")
    fun hasOrig(f: File) = orig(f).exists()

    /** Ek rang ka background hatata hai (kinaron se flood-fill). Nayi PNG file banati hai; asli .orig mein bachti hai. */
    fun removeBg(ctx: Context, f: File, tol: Int = 46): File? {
        val src = decode(f, 1400) ?: return null
        if (!orig(f).exists()) f.copyTo(orig(f), true)
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val cs = intArrayOf(px[0], px[w - 1], px[(h - 1) * w], px[h * w - 1])
        val br = cs.map { (it shr 16) and 0xFF }.average().toInt()
        val bg = cs.map { (it shr 8) and 0xFF }.average().toInt()
        val bb = cs.map { it and 0xFF }.average().toInt()
        val lim = tol * 3
        val seen = BooleanArray(w * h)
        val q = IntArray(w * h)
        var qh = 0
        var qt = 0
        fun near(i: Int): Boolean {
            val c = px[i]
            return abs(((c shr 16) and 0xFF) - br) + abs(((c shr 8) and 0xFF) - bg) + abs((c and 0xFF) - bb) <= lim
        }
        fun push(i: Int) { if (!seen[i] && near(i)) { seen[i] = true; q[qt++] = i } }
        for (x in 0 until w) { push(x); push((h - 1) * w + x) }
        for (y in 0 until h) { push(y * w); push(y * w + w - 1) }
        while (qh < qt) {
            val i = q[qh++]
            val x = i % w
            val y = i / w
            if (x > 0) push(i - 1)
            if (x < w - 1) push(i + 1)
            if (y > 0) push(i - w)
            if (y < h - 1) push(i + w)
        }
        val out = px.copyOf()
        for (i in out.indices) if (seen[i]) out[i] = 0
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            if (!seen[i] && (seen[i - 1] || seen[i + 1] || seen[i - w] || seen[i + w])) {
                out[i] = (out[i] and 0x00FFFFFF) or (0x90 shl 24)
            }
        }
        val res = Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
        val target = File(f.parentFile, f.nameWithoutExtension + ".png")
        target.outputStream().use { res.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (target.path != f.path) {
            val o = orig(f)
            o.copyTo(File(target.parentFile, target.name + ".orig"), true)
            moveCfg(f.name, target.name)
            f.delete(); o.delete()
            if (activeName() == f.name) Store.put("avatarFile", target.name)
        }
        ver++
        return target
    }

    private fun moveCfg(from: String, to: String) {
        try {
            val all = JSONObject(Store.s("charcfg", "{}"))
            all.optJSONObject(from)?.let { all.put(to, it); all.remove(from); Store.put("charcfg", all.toString()) }
        } catch (_: Exception) { }
    }

    /** Background hatane se pehle ki image wapas (jpg ya png jaisi pehle thi). */
    fun restoreOrig(ctx: Context, f: File): File? {
        val o = orig(f)
        if (!o.exists()) return null
        val back = File(f.parentFile, f.nameWithoutExtension + ".jpg")
        o.copyTo(back, true)
        o.delete()
        if (back.path != f.path) {
            f.delete()
            moveCfg(f.name, back.name)
            if (activeName() == f.name) Store.put("avatarFile", back.name)
        }
        ver++
        return back
    }
}
