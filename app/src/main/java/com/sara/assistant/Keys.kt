package com.sara.assistant

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/**
 * API keys ka ek hi manager (Gemini + OpenRouter).
 *
 * Store ke purane naam bilkul wahi hain ("key" = Gemini, "or_key" = OpenRouter), is liye Router, Llm,
 * Research, Builder aur Live voice bina kisi tabdeeli ke chalti rehti hain — user ki mojooda keys safe.
 * Yahan sirf ye kaam hote hain: load / save / clear, "Key Test" (chhoti ping call), limit flags saaf,
 * aur har model ka haal. Key, token ya password kabhi screen/log par nahi jaata: sirf aakhri 4 harf.
 * Sab network calls worker thread par (UI thread par nahi).
 */
object Keys {
    const val GEM = "key"          // purana Store key naam - badla nahi
    const val OR = "or_key"        // purana Store key naam - badla nahi

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(70, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    // ---------------- load / save / clear ----------------
    fun gem(): String = Store.s(GEM)
    fun or(): String = Store.s(OR)
    fun gemSet(): Boolean = gem().isNotBlank()
    fun orSet(): Boolean = or().isNotBlank()

    /** Screen par sirf aakhri 4 harf (poori key kabhi nahi) */
    fun last4(k: String): String = if (k.length >= 8) k.takeLast(4) else ""

    fun gemText(): String = if (gemSet()) "Saved **** ${last4(gem())} — tap: badlo / test karo" else "Save nahi hai — paste karke Save dabao"
    fun orText(): String = if (orSet()) "Saved **** ${last4(or())} — tap: badlo / test karo" else "Save nahi hai (optional, zyada models ke liye)"

    /** Key save: foran Router.onKeyChanged() (purane cooldown / dead / limit flags saaf) */
    fun saveGem(v: String) { Store.put(GEM, v.trim()); Router.onKeyChanged() }
    fun saveOr(v: String) { Store.put(OR, v.trim()); Router.onKeyChanged() }
    /** Key hatana (sirf jab user khud kahe) */
    fun clearGem() { Store.put(GEM, ""); Router.onKeyChanged() }
    fun clearOr() { Store.put(OR, ""); Router.onKeyChanged() }

    /** Cooldown / dead / roz-ki-limit / search-quota flags saaf */
    fun clearLimits(): String = Router.clearLimits()

    // ---------------- key test (ping) ----------------
    /** Aik test ka nateeja. detail mein key/token kabhi nahi hota. */
    class Res(val name: String, val ok: Boolean, val code: Int, val detail: String)

    /** Teen chhoti test calls: Gemini normal, Gemini + Google Search grounding, OpenRouter. Blocking. */
    fun testAll(): List<Res> {
        val out = ArrayList<Res>()
        if (gemSet()) {
            val m = gemModel()
            out.add(pingGem(m, false))
            out.add(pingGem(m, true))
        } else out.add(Res("Gemini (key nahi)", false, 0, "Pehle Gemini key save karo"))
        if (orSet()) out.add(pingOr()) else out.add(Res("OpenRouter (key nahi)", false, 0, "Optional — key save karne par ye test bhi chalega"))
        return out
    }

    /** Wohi Gemini model jo SARA abhi use karti hai (warna default) */
    private fun gemModel(): String {
        val r = try { Router.rank("fast").firstOrNull { it.prov == "gem" }?.id } catch (_: Throwable) { null }
        if (!r.isNullOrBlank()) return r
        return Store.s("textmodel").ifBlank { Llm.DEFAULT_TEXT_MODEL }
    }

    /** Wohi OpenRouter model jo set hai (warna free list ka pehla) */
    private fun orModel(): String {
        val set = Store.s("or_model").trim()
        if (set.isNotBlank()) return set
        val r = try { Router.rank("fast").firstOrNull { it.prov == "or" }?.id } catch (_: Throwable) { null }
        return r ?: "openrouter/auto"
    }

    private fun pingGem(model: String, search: Boolean): Res {
        val key = gem()
        val name = if (search) "Gemini + web search: $model" else "Gemini normal: $model"
        if (key.isBlank()) return Res(name, false, 0, "Gemini key saved nahi")
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", "ping")))))
            .put("generationConfig", JSONObject().put("maxOutputTokens", 8).put("temperature", 0.0))
        if (search) body.put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .header("x-goog-api-key", key)
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        return try {
            http.newCall(req).execute().use { r ->
                val s = r.body?.string() ?: ""
                if (r.isSuccessful) {
                    val txt = textOf(s).replace(Regex("\\s+"), " ").trim()
                    val g = groundingCount(s)
                    val note = if (search) (if (g > 0) " | grounding sources: $g" else " | lekin web sources nahi mile (grounding khali)") else ""
                    Res(name, true, r.code, "jawab mila" + (if (txt.isNotBlank()) ": " + mask(txt).take(40) else "") + note)
                } else Res(name, false, r.code, reason(s))
            }
        } catch (e: Exception) { Res(name, false, 0, netWhy(e)) }
    }

    private fun pingOr(): Res {
        val key = or()
        val model = orModel()
        val name = "OpenRouter: $model"
        if (key.isBlank()) return Res(name, false, 0, "OpenRouter key saved nahi")
        val body = JSONObject()
            .put("model", model)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "ping")))
            .put("max_tokens", 8)
            .put("stream", false)
        val req = Request.Builder()
            .url("https://openrouter.ai/api/v1/chat/completions")
            .header("Authorization", "Bearer $key")
            .header("HTTP-Referer", "https://sara.local")
            .header("X-OpenRouter-Title", "SARA AI Android")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        return try {
            http.newCall(req).execute().use { r ->
                val s = r.body?.string() ?: ""
                if (r.isSuccessful) {
                    val c = try { JSONObject(s).optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content") ?: "" } catch (_: Exception) { "" }
                    Res(name, true, r.code, if (c.isBlank()) "jawab mila (khali text)" else "jawab mila: " + mask(c).replace(Regex("\\s+"), " ").trim().take(40))
                } else {
                    val msg = try { JSONObject(s).optJSONObject("error")?.optString("message") ?: "" } catch (_: Exception) { "" }
                    Res(name, false, r.code, if (msg.isBlank()) "OpenRouter error" else mask(msg).replace(Regex("\\s+"), " ").trim().take(120))
                }
            }
        } catch (e: Exception) { Res(name, false, 0, netWhy(e)) }
    }

    private fun textOf(s: String): String = try {
        val parts = JSONObject(s).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
        val sb = StringBuilder()
        if (parts != null) for (i in 0 until parts.length()) sb.append(parts.getJSONObject(i).optString("text"))
        sb.toString()
    } catch (_: Exception) { "" }

    private fun groundingCount(s: String): Int = try {
        JSONObject(s).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("groundingMetadata")?.optJSONArray("groundingChunks")?.length() ?: 0
    } catch (_: Exception) { 0 }

    /** Google ki asli wajah: quota metric + message ke pehle 120 characters (bila key) */
    private fun reason(body: String): String {
        val e = try { JSONObject(body).optJSONObject("error") } catch (_: Exception) { null }
        if (e == null) return mask(body).replace(Regex("\\s+"), " ").trim().take(120).ifBlank { "khali jawab" }
        var metric = ""
        try {
            val d = e.optJSONArray("details")
            if (d != null) for (i in 0 until d.length()) {
                val v = d.optJSONObject(i)?.optJSONArray("violations") ?: continue
                if (v.length() > 0) { metric = v.optJSONObject(0)?.optString("quotaMetric") ?: ""; if (metric.isNotBlank()) break }
            }
        } catch (_: Exception) { }
        val m = (metric.substringAfterLast('/') + " " + e.optString("message")).trim()
        return mask(m).replace(Regex("\\s+"), " ").trim().take(120).ifBlank { "wajah nahi mili" }
    }

    /** Key / token / password kabhi screen par na aaye */
    private fun mask(t: String): String = t
        .replace(Regex("AIza[0-9A-Za-z_\\-]{8,}"), "***")
        .replace(Regex("sk-[A-Za-z0-9_\\-]{8,}"), "***")
        .replace(Regex("(?i)(x-goog-api-key|api[_-]?key|access_token|token|password)=[^&\\s\"']+"), "$1=***")

    private fun netWhy(e: Exception): String = when (e) {
        is UnknownHostException -> "internet/DNS masla — Wi-Fi ya mobile data check karo"
        is SocketTimeoutException -> "timeout — network slow hai, dobara test karo"
        is SSLException -> "secure connection (TLS) fail — date/time aur network check karo"
        else -> "network: " + ((e.localizedMessage ?: e.javaClass.simpleName).take(100))
    }
}
