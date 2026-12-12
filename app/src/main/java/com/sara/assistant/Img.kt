package com.sara.assistant

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/** Logo / banner banana (pehle Gemini image model, na chale to khud draw) aur gallery mein save karna. */
object Img {
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).build()

    private val palettes = listOf(
        intArrayOf(0xFF0F0C29.toInt(), 0xFF302B63.toInt(), 0xFF24243E.toInt(), 0xFFFF2E63.toInt()),
        intArrayOf(0xFF1A2980.toInt(), 0xFF26D0CE.toInt(), 0xFF0B486B.toInt(), 0xFFFFFFFF.toInt()),
        intArrayOf(0xFF42275A.toInt(), 0xFF734B6D.toInt(), 0xFF2B1B3D.toInt(), 0xFFFFD166.toInt()),
        intArrayOf(0xFF200122.toInt(), 0xFF6F0000.toInt(), 0xFF1B0010.toInt(), 0xFFFFB703.toInt()),
        intArrayOf(0xFF134E5E.toInt(), 0xFF71B280.toInt(), 0xFF0A2A33.toInt(), 0xFFFFFFFF.toInt()))

    /** Gemini image model se tasveer. Fail par null. */
    private fun geminiImage(prompt: String): Bitmap? {
        val key = Store.s("key")
        if (key.isEmpty() || prompt.isBlank()) return null
        val model = Store.s("imgmodel", "gemini-2.5-flash-image").ifEmpty { "gemini-2.5-flash-image" }
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("IMAGE")))
        return try {
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                .header("x-goog-api-key", key)
                .post(body.toString().toRequestBody("application/json".toMediaType())).build()
            http.newCall(req).execute().use { r ->
                val s = r.body?.string() ?: ""
                if (!r.isSuccessful) { Brain.logd("image api code ${r.code}"); return null }
                val parts = JSONObject(s).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                    ?: return null
                for (i in 0 until parts.length()) {
                    val d = parts.getJSONObject(i).let { it.optJSONObject("inlineData") ?: it.optJSONObject("inline_data") }?.optString("data")
                    if (!d.isNullOrEmpty()) {
                        val bytes = android.util.Base64.decode(d, android.util.Base64.DEFAULT)
                        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    }
                }
                null
            }
        } catch (e: Exception) { Brain.logd("image api error: ${e.message}"); null }
    }

    private fun fitCrop(src: Bitmap, w: Int, h: Int): Bitmap {
        val scale = maxOf(w.toFloat() / src.width, h.toFloat() / src.height)
        val sw = (src.width * scale).toInt()
        val sh = (src.height * scale).toInt()
        val scaled = Bitmap.createScaledBitmap(src, sw, sh, true)
        return Bitmap.createBitmap(scaled, (sw - w) / 2, (sh - h) / 2, w, h)
    }

    /** Khud draw: gradient + chamakte circles + naam. */
    private fun draw(kind: String, title: String, sub: String, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val pal = palettes[(title.hashCode() and 0x7fffffff) % palettes.size]
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), intArrayOf(pal[0], pal[1], pal[2]), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null
        val rnd = java.util.Random(title.hashCode().toLong())
        for (i in 0 until 14) {
            p.color = (pal[3] and 0x00FFFFFF) or (((10 + rnd.nextInt(35)) shl 24))
            c.drawCircle(rnd.nextFloat() * w, rnd.nextFloat() * h, (0.04f + rnd.nextFloat() * 0.18f) * minOf(w, h), p)
        }
        val mn = minOf(w, h).toFloat()
        val tp = Paint(Paint.ANTI_ALIAS_FLAG)
        tp.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        tp.textAlign = Paint.Align.CENTER
        if (kind == "logo") {
            val cx = w / 2f
            val cy = h / 2f
            p.style = Paint.Style.FILL
            p.color = 0x33FFFFFF
            c.drawCircle(cx, cy, mn * 0.42f, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = mn * 0.025f
            p.color = pal[3]
            c.drawCircle(cx, cy, mn * 0.42f, p)
            val ini = title.trim().split(" ").filter { it.isNotEmpty() }.take(2).joinToString("") { it.substring(0, 1).uppercase() }.ifEmpty { "S" }
            tp.color = 0xFFFFFFFF.toInt()
            tp.textSize = mn * (if (ini.length > 1) 0.30f else 0.40f)
            tp.setShadowLayer(mn * 0.02f, 0f, mn * 0.01f, pal[3])
            c.drawText(ini, cx, cy + tp.textSize * 0.35f, tp)
        } else {
            // banner: naam beech ke safe area mein (YouTube sirf beech ka hissa har device par dikhata hai)
            val safeW = w * 0.6f
            var size = h * 0.2f
            tp.color = 0xFFFFFFFF.toInt()
            tp.textSize = size
            while (tp.measureText(title) > safeW && size > 12f) { size -= 4f; tp.textSize = size }
            tp.setShadowLayer(h * 0.012f, 0f, h * 0.006f, pal[3])
            c.drawText(title, w / 2f, h / 2f, tp)
            if (sub.isNotBlank()) {
                val sp = Paint(Paint.ANTI_ALIAS_FLAG)
                sp.textAlign = Paint.Align.CENTER
                sp.color = pal[3]
                var ss = size * 0.36f
                sp.textSize = ss
                while (sp.measureText(sub) > safeW && ss > 10f) { ss -= 2f; sp.textSize = ss }
                c.drawText(sub, w / 2f, h / 2f + size * 0.7f, sp)
            }
            p.style = Paint.Style.FILL
            p.color = pal[3]
            c.drawRoundRect(RectF(w / 2f - safeW / 2f, h / 2f - size * 1.25f, w / 2f + safeW / 2f, h / 2f - size * 1.2f), 4f, 4f, p)
        }
        return bmp
    }

    /** Gallery (Pictures/SARA) mein PNG save. Naam ya path wapas. */
    private fun save(ctx: Context, bmp: Bitmap, name: String): String {
        val fname = name.replace(Regex("[^A-Za-z0-9_-]"), "_") + "_" + System.currentTimeMillis() + ".png"
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val cv = ContentValues()
                cv.put(MediaStore.Images.Media.DISPLAY_NAME, fname)
                cv.put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                cv.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SARA")
                val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: throw IllegalStateException("MediaStore insert fail")
                ctx.contentResolver.openOutputStream(uri).use { os -> bmp.compress(Bitmap.CompressFormat.PNG, 100, os!!) }
                return "Pictures/SARA/$fname"
            }
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "SARA").apply { mkdirs() }
            val f = File(dir, fname)
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            android.media.MediaScannerConnection.scanFile(ctx, arrayOf(f.path), null, null)
            return "Pictures/SARA/$fname"
        } catch (e: Exception) {
            val f = File(ctx.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: ctx.filesDir, fname)
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return "(gallery mein save nahi hui, yahan hai: ${f.path})"
        }
    }

    /** kind: logo | banner. Result: text jo agent/Gemini ko jata hai. */
    fun make(ctx: Context, kind: String, title: String, subtitle: String, prompt: String): String {
        val k = if (kind.equals("banner", true)) "banner" else "logo"
        val w = if (k == "banner") 2560 else 800
        val h = if (k == "banner") 1440 else 800
        val aspect = if (k == "banner") "wide 16:9 YouTube channel banner, keep all text and key art inside the centre 60 percent" else "square 1:1 channel logo, centred emblem, clean background"
        val ai = if (prompt.isNotBlank()) geminiImage("$prompt. Format: $aspect. No watermark.") else null
        val bmp = if (ai != null) fitCrop(ai, w, h) else draw(k, title.ifBlank { "SARA" }, subtitle, w, h)
        val where = save(ctx, bmp, (if (title.isBlank()) "sara" else title) + "_" + k)
        Memory.journal("image", "$k bana: $title")
        return "$k tayyar ho gaya (${if (ai != null) "AI image" else "SARA ka design"}): $where. Photo picker mein 'Recent' ya Pictures > SARA mein sabse upar milega."
    }

    // ---------------- gallery list ----------------
    private fun hasMediaPerm(ctx: Context, video: Boolean): Boolean {
        val p = if (Build.VERSION.SDK_INT >= 33) (if (video) "android.permission.READ_MEDIA_VIDEO" else "android.permission.READ_MEDIA_IMAGES")
        else Manifest.permission.READ_EXTERNAL_STORAGE
        return ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    }

    /** Gallery ki taza videos/photos (naam, tareekh, lambai). order: newest ya oldest */
    fun listMedia(ctx: Context, kind: String, limit: Int, oldestFirst: Boolean): String {
        val video = !kind.equals("image", true)
        if (!hasMediaPerm(ctx, video)) return "Gallery permission nahi hai. Settings > Permissions mein Media allow karo."
        val uri = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val cols = if (video) arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATE_ADDED, MediaStore.Video.Media.DURATION)
        else arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATE_ADDED)
        val sb = StringBuilder()
        val order = MediaStore.MediaColumns.DATE_ADDED + if (oldestFirst) " ASC" else " DESC"
        val f = java.text.SimpleDateFormat("dd MMM yyyy HH:mm", java.util.Locale.getDefault())
        val cur = try { ctx.contentResolver.query(uri, cols, null, null, order) } catch (e: Exception) { null } ?: return "gallery padh nahi saki"
        cur.use {
            var n = 0
            while (it.moveToNext() && n < limit.coerceIn(1, 30)) {
                n++
                val dur = if (video) " | " + (it.getLong(2) / 1000) + " sec" else ""
                sb.append(n).append(". ").append(it.getString(0)).append(" | ").append(f.format(java.util.Date(it.getLong(1) * 1000))).append(dur).append('\n')
            }
            if (n == 0) return "gallery mein koi ${if (video) "video" else "photo"} nahi mili"
        }
        return (if (oldestFirst) "Sabse purani pehle:\n" else "Sabse nayi pehle:\n") + sb
    }

    // ---------------- website images ----------------
    /** Gemini image model se tasveer (w x h par crop). Fail par null. */
    fun generate(prompt: String, w: Int, h: Int): Bitmap? {
        val g = geminiImage(prompt) ?: return null
        return try { fitCrop(g, w, h) } catch (e: Exception) { null }
    }

    /** AI na chale to SARA ka apna design */
    fun fallback(title: String, w: Int, h: Int): Bitmap = draw("banner", title.ifBlank { "SARA" }, "", w, h)

    fun logoBitmap(title: String, size: Int): Bitmap = draw("logo", title.ifBlank { "SARA" }, "", size, size)

    /** Gallery ki n-wi sabse nayi tasveer (1 = sabse nayi), 1600px tak chhoti. */
    fun galleryImage(ctx: Context, index: Int): Bitmap? {
        if (!hasMediaPerm(ctx, false)) return null
        val cur = try {
            ctx.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Images.Media._ID), null, null,
                MediaStore.MediaColumns.DATE_ADDED + " DESC")
        } catch (e: Exception) { null } ?: return null
        cur.use {
            var n = 0
            while (it.moveToNext()) {
                n++
                if (n == index.coerceAtLeast(1)) {
                    val id = it.getLong(0)
                    val uri = android.content.ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                    return try {
                        val o = BitmapFactory.Options().apply { inSampleSize = 2 }
                        ctx.contentResolver.openInputStream(uri).use { ins -> BitmapFactory.decodeStream(ins, null, o) }
                    } catch (e: Exception) { null }
                }
            }
        }
        return null
    }
}
