package com.sara.assistant

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

/** "Kaam ki screen": SARA abhi kya kar rahi hai (coding, search, likhna) aur jo cheez usne di (zip, APK, tasveer) wahan se download. */
object Work {
    class Ev(val t: Long, val kind: String, val title: String, val body: String)
    class Fil(val t: Long, val name: String, val where: String)

    private val evs = ArrayList<Ev>()
    private val fls = ArrayList<Fil>()
    @Volatile var rev = 0
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    fun time(t: Long): String = fmt.format(Date(t))

    // Downloads/xyz.zip, Documents/SARA/a.html, Pictures/SARA/x.png, Movies/..
    private val pathRe = Regex("""((?:Downloads?|Documents/SARA|Pictures/SARA|Movies/SARA)/[A-Za-z0-9_.\- ]{1,80}\.(?:zip|apk|html|png|jpg|jpeg|mp4|txt|pdf|json|md|kt))""")

    @Synchronized fun add(kind: String, title: String, body: String = "") {
        val last = evs.lastOrNull()
        if (last != null && last.kind == kind && last.title == title && last.body == body.take(1500)) return
        evs.add(Ev(System.currentTimeMillis(), kind, title.take(80), body.take(1500)))
        while (evs.size > 300) evs.removeAt(0)
        rev++
        scan(title + " " + body)
    }

    @Synchronized private fun scan(text: String) {
        for (m in pathRe.findAll(text)) {
            val w = m.value
            val name = w.substringAfterLast('/')
            if (fls.none { it.where == w }) { fls.add(Fil(System.currentTimeMillis(), name, w)); rev++ }
        }
        while (fls.size > 60) fls.removeAt(0)
    }

    @Synchronized fun events(): List<Ev> = ArrayList(evs)
    @Synchronized fun files(): List<Fil> = ArrayList(fls).asReversed()
    @Synchronized fun clear() { evs.clear(); fls.clear(); rev++ }

    /** Tool call -> kis qism ka kaam */
    fun tool(name: String, a: org.json.JSONObject) {
        val k = when {
            name in setOf("web_search", "ask_gpt", "ask_ai_app", "ask_document") -> "search"
            name.contains("website") || name.contains("project") || name.contains("native") || name.contains("app") && name.startsWith("create") || name == "build_apk" || name == "termux_run" -> "code"
            name in setOf("make_image", "site_add_image") -> "file"
            else -> "act"
        }
        val arg = when (name) {
            "web_search" -> a.optString("query")
            "termux_run" -> a.optString("command")
            "build_native_app", "build_project" -> a.optString("name") + ": " + a.optString("goal")
            "fix_native_app", "improve_project" -> a.optString("name") + ": " + a.optString("request")
            "click_text", "long_press" -> a.optString("text")
            "click_visual" -> a.optString("description")
            "type_text" -> "(" + a.optString("text").length + " akshar)"
            else -> a.toString()
        }
        add(k, name, arg.take(500))
    }

    private val hidden = setOf("read_screen", "read_notifications", "analyze_screen", "see_screen", "recall", "ask_document", "show_guest_log", "verify_owner", "list_media")
    fun result(name: String, r: String) = add("res", name + " ka natija", if (name in hidden) "(privacy: natija yahan nahi dikhaya)" else r.take(1200))

    // ---- file ko download karna ----
    fun uriFor(ctx: Context, where: String): Uri? {
        val name = where.substringAfterLast('/')
        return try {
            val uris = listOf(MediaStore.Downloads.EXTERNAL_CONTENT_URI, MediaStore.Files.getContentUri("external"), MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
            for (u in uris) {
                ctx.contentResolver.query(u, arrayOf(MediaStore.MediaColumns._ID), MediaStore.MediaColumns.DISPLAY_NAME + "=?", arrayOf(name), MediaStore.MediaColumns.DATE_ADDED + " DESC")?.use { c ->
                    if (c.moveToFirst()) return ContentUris.withAppendedId(u, c.getLong(0))
                }
            }
            null
        } catch (_: Exception) { null }
    }

    /** App ki apni file ko Downloads mein copy karo (jab SARA ne file sirf app ke andar rakhi ho). */
    fun saveToDownloads(ctx: Context, f: File): Boolean = try {
        val cv = ContentValues()
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, f.name)
        if (Build.VERSION.SDK_INT >= 29) cv.put(MediaStore.MediaColumns.RELATIVE_PATH, "Download")
        val u = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
        if (u == null) false else { ctx.contentResolver.openOutputStream(u)?.use { o -> f.inputStream().use { it.copyTo(o) } }; true }
    } catch (_: Exception) { false }
}
