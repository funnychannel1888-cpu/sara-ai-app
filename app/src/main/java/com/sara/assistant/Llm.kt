package com.sara.assistant

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Seedha Gemini text call (Live session ke baghair). Sirf worker thread par chalao. */
object Llm {
    const val DEFAULT_TEXT_MODEL = "gemini-flash-latest"
    /** Aakhri search-wale jawab ke sources (is thread ke): (title, url) */
    val sources = ThreadLocal<List<Pair<String, String>>>()
    @Volatile var lastError = ""
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    /** Bade code (poori file) ke liye lamba intezaar */
    private val httpLong = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(420, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()

    private fun friendly(code: Int, body: String): String {
        val msg = try { JSONObject(body).optJSONObject("error")?.optString("message") ?: "" } catch (e: Exception) { "" }
        return when (code) {
            500, 502, 503, 504 -> "Gemini par abhi rush hai ($code)"
            429 -> "Gemini ki limit poori ho gayi (429), thodi der baad try karo"
            401, 403 -> "API key sahi nahi ya permission nahi ($code)"
            404 -> "Model nahi mila ($code)"
            else -> "code $code " + msg.take(90)
        }
    }

    /** hist: (role "user" ya "model", text). Fail hone par null, wajah lastError mein.
     *  json=true: sirf JSON jawab. image: aakhri user message ke saath tasveer (JPEG).
     *  503/429 par intezaar ke saath dobara koshish, phir dusre model par khud chali jati hai. */
    fun ask(system: String, hist: List<Pair<String, String>>, maxTokens: Int = 800,
            json: Boolean = false, image: ByteArray? = null, modelName: String? = null,
            longWait: Boolean = false, search: Boolean = false, noFallback: Boolean = false): String? {
        val key = Store.s("key")
        if (key.isEmpty()) { lastError = "API key nahi hai"; return null }
        val first = (modelName ?: Store.s("textmodel", DEFAULT_TEXT_MODEL)).ifEmpty { DEFAULT_TEXT_MODEL }
        val models = if (noFallback) listOf(first) else listOf(first, DEFAULT_TEXT_MODEL, "gemini-flash-lite-latest", "gemini-pro-latest").distinct()
        val contents = JSONArray()
        for ((r, t) in hist) {
            contents.put(JSONObject().put("role", r).put("parts", JSONArray().put(JSONObject().put("text", t))))
        }
        if (image != null && contents.length() > 0) {
            val parts = contents.getJSONObject(contents.length() - 1).getJSONArray("parts")
            parts.put(JSONObject().put("inlineData", JSONObject().put("mimeType", "image/jpeg")
                .put("data", android.util.Base64.encodeToString(image, android.util.Base64.NO_WRAP))))
        }
        val gen = JSONObject().put("temperature", if (longWait) 0.6 else 0.8).put("maxOutputTokens", maxTokens)
        if (json && !search) gen.put("responseMimeType", "application/json")
        fun payloadOf(withSearch: Boolean) = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", contents)
            .put("generationConfig", gen)
            .also { if (withSearch) it.put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject()))) }
            .toString().toRequestBody("application/json".toMediaType())
        var useSearch = search
        var payload = payloadOf(useSearch)
        val client = if (longWait) httpLong else http
        for (model in models) {
            var attempt = 0
            while (attempt < 2) {
                attempt++
                val req = Request.Builder()
                    .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                    .header("x-goog-api-key", key).post(payload).build()
                var retry = false
                try {
                    client.newCall(req).execute().use { r ->
                        val s = r.body?.string() ?: ""
                        if (r.isSuccessful) {
                            val cand = JSONObject(s).optJSONArray("candidates")?.optJSONObject(0)
                            val parts = cand?.optJSONObject("content")?.optJSONArray("parts")
                            try {
                                val ch = cand?.optJSONObject("groundingMetadata")?.optJSONArray("groundingChunks")
                                val l = ArrayList<Pair<String, String>>()
                                if (ch != null) for (i in 0 until ch.length()) { val w = ch.optJSONObject(i)?.optJSONObject("web") ?: continue; l.add(Pair(w.optString("title"), w.optString("uri"))) }
                                sources.set(l)
                            } catch (_: Exception) { }
                            val sb = StringBuilder()
                            if (parts != null) for (i in 0 until parts.length()) sb.append(parts.getJSONObject(i).optString("text"))
                            val out = sb.toString().trim()
                            if (out.isNotEmpty()) return out
                            lastError = "khali jawab"
                        } else {
                            lastError = friendly(r.code, s)
                            if (r.code == 400 && useSearch) { useSearch = false; payload = payloadOf(false); retry = true }   // search tool nahi chala: bina search ke
                            if (r.code == 401 || r.code == 403) return null
                            if (r.code == 429 || r.code >= 500) retry = true
                        }
                    }
                } catch (e: Exception) {
                    lastError = "Network masla: " + (e.message ?: "connection")
                    retry = true
                }
                if (!retry) break
                try { Thread.sleep(1500L * attempt) } catch (e: InterruptedException) { }
            }
        }
        return null
    }
}
