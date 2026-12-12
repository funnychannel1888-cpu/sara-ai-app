package com.sara.assistant

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/** Documents: PDF / text / tasveer chun kar us se sawal poochna (Gemini file ko seedha padhta hai). */
object Docs {
    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).build()
    private const val MAX = 15 * 1024 * 1024

    fun folder(ctx: Context): File = File(ctx.filesDir, "docs").also { it.mkdirs() }
    fun list(ctx: Context): List<File> = folder(ctx).listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }.orEmpty()

    /** Chuni hui file ki copy app ke andar rakhta hai. Naam ya error text wapas. */
    fun add(ctx: Context, uri: Uri): String {
        var name = "document"
        try {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (c.moveToFirst() && i >= 0) name = c.getString(i) ?: name
            }
        } catch (e: Exception) { }
        val safe = name.replace(Regex("[^A-Za-z0-9._ -]"), "_")
        val f = File(folder(ctx), safe)
        try {
            ctx.contentResolver.openInputStream(uri).use { ins ->
                if (ins == null) return "file khul nahi saki"
                var total = 0L
                f.outputStream().use { os ->
                    val buf = ByteArray(16384)
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX) { f.delete(); return "file bahut bari hai (15 MB se kam chahiye)" }
                        os.write(buf, 0, n)
                    }
                }
            }
        } catch (e: Exception) { return "file copy nahi hui: ${e.message}" }
        return safe
    }

    private fun mimeOf(f: File): String? = when (f.extension.lowercase()) {
        "pdf" -> "application/pdf"
        "txt", "md", "log", "json", "xml", "kt", "py", "java", "js", "html", "htm" -> "text/plain"
        "csv" -> "text/csv"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        else -> null
    }

    /** Jawab ya "ERR: ..." */
    fun ask(ctx: Context, name: String, question: String): String {
        val f = if (name.isBlank()) list(ctx).firstOrNull() else
            list(ctx).firstOrNull { it.name.equals(name, true) } ?: list(ctx).firstOrNull { it.name.contains(name, true) }
        if (f == null) return "ERR: koi document nahi mila. Pehle Documents screen mein file jodo."
        val mime = mimeOf(f) ?: return "ERR: ${f.extension} format abhi support nahi (PDF, txt, csv, tasveer chalti hain). Word file ko PDF bana kar jodo."
        val key = Store.s("key")
        if (key.isEmpty()) return "ERR: Gemini API key nahi hai"
        val q = question.ifBlank { "Is document ka chhota khulasa Urdu/Hinglish mein do aur zaroori nukte batao." }
        val bytes = f.readBytes()
        val parts = JSONArray()
            .put(JSONObject().put("inlineData", JSONObject().put("mimeType", mime).put("data", android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP))))
            .put(JSONObject().put("text", q))
        val sys = "Tum SARA ho. Document padh kar user ke sawal ka jawab ${Store.s("lang", "Urdu")} mein do. Sirf document ki baaton par bharosa karo; jo document mein nahi, wo saaf kaho."
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sys))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put("generationConfig", JSONObject().put("maxOutputTokens", 2500).put("temperature", 0.4))
        val payload = body.toString().toRequestBody("application/json".toMediaType())
        var err = ""
        for (model in listOf(Store.s("textmodel", Llm.DEFAULT_TEXT_MODEL).ifEmpty { Llm.DEFAULT_TEXT_MODEL }, "gemini-flash-lite-latest").distinct()) {
            for (attempt in 1..2) {
                var retry = false
                try {
                    val req = Request.Builder().url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                        .header("x-goog-api-key", key).post(payload).build()
                    http.newCall(req).execute().use { r ->
                        val s = r.body?.string() ?: ""
                        if (r.isSuccessful) {
                            val p = JSONObject(s).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                            val sb = StringBuilder()
                            if (p != null) for (i in 0 until p.length()) sb.append(p.getJSONObject(i).optString("text"))
                            if (sb.isNotBlank()) {
                                Memory.journal("document", "${f.name}: ${q.take(80)}")
                                return sb.toString().trim()
                            }
                            err = "khali jawab"
                        } else {
                            err = if (r.code == 503 || r.code == 429) "Gemini par abhi rush hai (${r.code})" else "code ${r.code}"
                            if (r.code == 429 || r.code >= 500) retry = true
                        }
                    }
                } catch (e: Exception) { err = "Network masla: ${e.message}"; retry = true }
                if (!retry) break
                try { Thread.sleep(2000L * attempt) } catch (e: InterruptedException) { }
            }
        }
        return "ERR: $err"
    }
}
