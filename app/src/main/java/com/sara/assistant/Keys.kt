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
 * API keys ka ek hi manager (chaar slots):
 *   1) GEM   = "key"       Google AI Studio / Gemini (purana Store naam, badla nahi)
 *   2) OR    = "or_key"    OpenRouter (purana Store naam, badla nahi)
 *   3) EXTRA = "key_extra" koi bhi doosri key — SARA khud provider pehchan kar test karti hai
 *   4) XAI   = "x_key"     Grok (xAI)
 *
 * Kaam: load / save / clear, har key ka auto-analyze (provider, official site, test, models aur FREE
 * models ki list), "Key Test" (chhoti ping call), limit flags saaf, aur har model ka haal.
 * Key / token / password kabhi screen ya log par nahi jaata: sirf aakhri 4 harf.
 * Sab network calls worker thread par (UI thread par nahi).
 */
object Keys {
    const val GEM = "key"
    const val OR = "or_key"
    const val EXTRA = "key_extra"
    const val XAI = "x_key"
    const val XAI_BASE = "https://api.x.ai/v1"

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(70, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    // Auto-analyze ke liye chhota timeout: ek key kai providers par try hoti hai
    private val probeHttp = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .callTimeout(16, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    // ---------------- load / save / clear ----------------
    fun gem(): String = Store.s(GEM)
    fun or(): String = Store.s(OR)
    fun xai(): String = Store.s(XAI)
    fun extra(): String = Store.s(EXTRA)
    fun gemSet(): Boolean = gem().isNotBlank()
    fun orSet(): Boolean = or().isNotBlank()
    fun xaiSet(): Boolean = xai().isNotBlank()
    fun extraSet(): Boolean = extra().isNotBlank()

    /** Screen par sirf aakhri 4 harf (poori key kabhi nahi) */
    fun last4(k: String): String = if (k.length >= 8) k.takeLast(4) else ""

    fun gemText(): String = if (gemSet()) "Saved **** ${last4(gem())} — tap: badlo / test karo" else "Save nahi hai — Google AI Studio (AIza...) key paste karo"
    fun orText(): String = if (orSet()) "Saved **** ${last4(or())} — tap: badlo / test karo" else "Save nahi hai — OpenRouter key paste karo (optional)"
    fun xaiText(): String = if (xaiSet()) "Saved **** ${last4(xai())} — Grok (xAI) — tap: badlo / test" else "Save nahi hai — Grok (xAI) key (xai-...)"
    fun extraText(): String {
        if (!extraSet()) return "Koi bhi key paste karo — SARA khud provider pehchan legi"
        val nm = extraName().ifBlank { "analyze baaki hai" }
        val prov = extraProv().ifBlank { "?" }
        if (prov == "gem") return "Saved **** ${last4(extra())} | Ye Gemini key hai — slot 1 (Gemini) mein lagao"
        val total = extraTotal()
        val freeN = extraFreeModels().size
        return "Saved **** ${last4(extra())} | $nm ($prov)" + (if (total > 0) " | $total models, $freeN free" else " — tap: analyze karo")
    }

    fun slotLabel(slot: String): String = when (slot) {
        "gem" -> "Gemini / Google AI Studio"
        "or" -> "OpenRouter"
        "extra" -> "Extra key (auto-detect)"
        "xai" -> "Grok (xAI)"
        else -> slot
    }

    /** Key save: foran Router.onKeyChanged() (purane cooldown / dead / limit flags saaf) */
    fun saveGem(v: String) { Store.put(GEM, v.trim()); Router.onKeyChanged() }
    fun saveOr(v: String) { Store.put(OR, v.trim()); Router.onKeyChanged() }
    fun saveXai(v: String) { Store.put(XAI, v.trim()); Router.onKeyChanged() }

    /** Extra key save. a != null (analyze ho chuka) to provider info bhi save hoti hai. */
    fun saveExtra(key: String, a: Analysis? = null) {
        Store.put(EXTRA, key.trim())
        if (a != null && a.ok && a.providerId != "gem") applyExtra(a) else {
            clearExtraInfoOnly()
            if (a != null && a.ok && a.providerId == "gem") {
                Store.put("extra_prov", "gem"); Store.put("extra_name", a.providerName); Store.put("extra_site", a.site)
            } else Store.put("extra_try_at", System.currentTimeMillis().toString())
        }
        Router.onKeyChanged()
    }

    /** Analyze ke baad provider info store (Router isi se extra provider ke models laata hai) */
    fun applyExtra(a: Analysis) {
        if (!a.ok) return
        Store.put("extra_prov", a.providerId)
        Store.put("extra_name", a.providerName)
        Store.put("extra_site", a.site)
        Store.put("extra_base", provById(a.providerId)?.base ?: "")
        Store.put("extra_total", a.total)
        Store.put("extra_free_models", a.free.joinToString(","))
        Store.put("extra_free_all", if (provById(a.providerId)?.freeAll == true) "1" else "0")
    }

    private fun clearExtraInfoOnly() {
        Store.put("extra_prov", ""); Store.put("extra_name", ""); Store.put("extra_site", "")
        Store.put("extra_base", ""); Store.put("extra_total", 0); Store.put("extra_free_models", "")
        Store.put("extra_free_all", "0")
    }

    fun extraProv(): String = Store.s("extra_prov")
    fun extraName(): String = Store.s("extra_name")
    fun extraSite(): String = Store.s("extra_site")
    fun extraBase(): String = Store.s("extra_base")
    fun extraFreeAll(): Boolean = Store.s("extra_free_all") == "1"
    fun extraTotal(): Int = Store.i("extra_total", 0)
    fun extraFreeModels(): List<String> = Store.s("extra_free_models").split(",").map { it.trim() }.filter { it.isNotEmpty() }

    /** Extra key raw save hui ho (analyze baaki): Router refresh se pehle khud pehchan lo. */
    fun ensureExtraInfo() {
        if (!extraSet()) return
        if (extraProv().isNotBlank()) return
        val lastTry = Store.s("extra_try_at", "0").toLongOrNull() ?: 0L
        if (System.currentTimeMillis() - lastTry < 600_000L) return
        Store.put("extra_try_at", System.currentTimeMillis().toString())
        val a = analyze("extra", extra())
        if (a.ok && a.providerId != "gem") applyExtra(a)
    }

    /** Key hatana (sirf jab user khud kahe) */
    fun clearGem() { Store.put(GEM, ""); Router.onKeyChanged() }
    fun clearOr() { Store.put(OR, ""); Router.onKeyChanged() }
    fun clearXai() { Store.put(XAI, ""); Router.onKeyChanged() }
    fun clearExtra() { Store.put(EXTRA, ""); clearExtraInfoOnly(); Router.onKeyChanged() }

    /** Cooldown / dead / roz-ki-limit / search-quota flags saaf */
    fun clearLimits(): String = Router.clearLimits()

    // ---------------- providers (auto-detect + free models) ----------------
    class Prov(val id: String, val name: String, val site: String, val base: String,
               val modelsPath: String = "/models", val auth: String = "bearer",
               val parse: String = "openai", val freeAll: Boolean = false, val checkPath: String = "")

    private val GEM_PROV = Prov("gem", "Google AI Studio (Gemini)", "aistudio.google.com", "https://generativelanguage.googleapis.com/v1beta",
        "/models?pageSize=200", auth = "gem", parse = "gem", freeAll = true)
    private val OR_PROV = Prov("or", "OpenRouter", "openrouter.ai", "https://openrouter.ai/api/v1", parse = "or", checkPath = "/key")
    private val XAI_PROV = Prov("xai", "Grok (xAI)", "console.x.ai", XAI_BASE)
    private val GROQ_PROV = Prov("groq", "Groq", "console.groq.com", "https://api.groq.com/openai/v1", freeAll = true)
    private val CEREBRAS_PROV = Prov("cerebras", "Cerebras", "cloud.cerebras.ai", "https://api.cerebras.ai/v1", freeAll = true)
    private val MISTRAL_PROV = Prov("mistral", "Mistral AI", "console.mistral.ai", "https://api.mistral.ai/v1", freeAll = true)
    private val OPENAI_PROV = Prov("openai", "OpenAI", "platform.openai.com", "https://api.openai.com/v1")
    private val DEEPSEEK_PROV = Prov("deepseek", "DeepSeek", "platform.deepseek.com", "https://api.deepseek.com/v1")
    private val NVIDIA_PROV = Prov("nvidia", "NVIDIA NIM", "build.nvidia.com", "https://integrate.api.nvidia.com/v1")
    private val SILICON_PROV = Prov("siliconflow", "SiliconFlow", "siliconflow.com", "https://api.siliconflow.cn/v1")
    private val TOGETHER_PROV = Prov("together", "Together AI", "api.together.xyz", "https://api.together.xyz/v1")
    private val FIREWORKS_PROV = Prov("fireworks", "Fireworks AI", "fireworks.ai", "https://api.fireworks.ai/inference/v1")
    private val SAMBA_PROV = Prov("sambanova", "SambaNova", "cloud.sambanova.ai", "https://api.sambanova.ai/v1")

    private val ALL_PROV = listOf(GEM_PROV, OR_PROV, XAI_PROV, GROQ_PROV, CEREBRAS_PROV, MISTRAL_PROV, OPENAI_PROV,
        DEEPSEEK_PROV, NVIDIA_PROV, SILICON_PROV, TOGETHER_PROV, FIREWORKS_PROV, SAMBA_PROV)

    private fun provById(id: String): Prov? = ALL_PROV.firstOrNull { it.id == id }

    /** Key ke prefix se sambhawit providers (unknown key par Mistral/Gemini/OpenRouter pehle) */
    private fun candidates(key: String, prefer: String?): List<Prov> {
        fun pick(vararg ids: String): List<Prov> = ids.mapNotNull { provById(it) }
        val known: List<Prov> = when {
            key.startsWith("AIza") -> pick("gem")
            key.startsWith("sk-or-") -> pick("or")
            key.startsWith("xai-") -> pick("xai")
            key.startsWith("gsk_") -> pick("groq")
            key.startsWith("csk-") -> pick("cerebras")
            key.startsWith("nvapi-") -> pick("nvidia")
            key.startsWith("sk-proj-") -> pick("openai", "or", "deepseek")
            key.startsWith("sk-") -> pick("or", "deepseek", "openai", "siliconflow", "together", "fireworks", "sambanova")
            else -> pick("mistral", "gem", "or", "groq", "cerebras", "nvidia", "openai", "deepseek", "siliconflow", "together", "fireworks", "sambanova", "xai")
        }
        val pref = if (prefer != null) listOfNotNull(provById(prefer)) else emptyList()
        return (pref + known).distinctBy { it.id }
    }

    private val badModel = Regex("embed|whisper|tts|moderation|rerank|dall-e|sora|aqa|guard|safeguard|babbage|davinci")

    private class ModelInfo(val id: String, val free: Boolean)

    /** Ek test ka nateeja (poori key/token kabhi nahi). */
    class Res(val name: String, val ok: Boolean, val code: Int, val detail: String)

    /** Ek key ka auto-analyze nateeja: provider, site, models, FREE models. */
    class Analysis(val slot: String, val ok: Boolean, val providerId: String, val providerName: String,
                   val site: String, val code: Int, val detail: String, val total: Int, val free: List<String>)

    private class HttpRes(val ok: Boolean, val code: Int, val body: String)

    private fun exec(req: Request): HttpRes {
        probeHttp.newCall(req).execute().use { r -> return HttpRes(r.isSuccessful, r.code, r.body?.string() ?: "") }
    }

    private fun reqFor(url: String, key: String, p: Prov): Request {
        val b = Request.Builder().url(url).header("Accept", "application/json")
        if (p.auth == "gem") b.header("x-goog-api-key", key)
        else {
            b.header("Authorization", "Bearer $key")
            if (p.id == "or") { b.header("HTTP-Referer", "https://sara.local"); b.header("X-OpenRouter-Title", "SARA AI Android") }
        }
        return b.get().build()
    }

    private fun parseModels(p: Prov, body: String): List<ModelInfo> {
        val out = ArrayList<ModelInfo>()
        if (p.parse == "gem") {
            val j = try { JSONObject(body) } catch (_: Exception) { return out }
            val a = j.optJSONArray("models") ?: return out
            for (i in 0 until a.length()) {
                val m = a.optJSONObject(i) ?: continue
                val id = m.optString("name").removePrefix("models/").trim()
                if (id.isBlank()) continue
                val methods = m.optJSONArray("supportedGenerationMethods")?.toString() ?: ""
                if (!methods.contains("generateContent")) continue
                if (badModel.containsMatchIn(id.lowercase())) continue
                out.add(ModelInfo(id, true))
            }
            return out
        }
        val a: JSONArray? = try {
            val j = JSONObject(body)
            j.optJSONArray("data") ?: j.optJSONArray("models")
        } catch (_: Exception) {
            try { JSONArray(body) } catch (_: Exception) { null }
        }
        if (a == null) return out
        for (i in 0 until a.length()) {
            val m = a.optJSONObject(i) ?: continue
            val id = m.optString("id").ifBlank { m.optString("name") }.trim()
            if (id.isBlank()) continue
            val low = id.lowercase()
            if (badModel.containsMatchIn(low)) continue
            val outMod = m.optJSONObject("architecture")?.optJSONArray("output_modalities")?.toString() ?: ""
            if (outMod.isNotEmpty() && !outMod.contains("text")) continue
            val pr = m.optJSONObject("pricing")
            val zero = pr != null &&
                (pr.optString("prompt") == "0" || pr.optString("prompt") == "0.0") &&
                (pr.optString("completion") == "0" || pr.optString("completion") == "0.0")
            val free = p.freeAll || zero || id.endsWith(":free") || low.contains("free")
            out.add(ModelInfo(id, free))
        }
        return out
    }

    private fun reasonOf(body: String, code: Int): String {
        if (body.isBlank()) return if (code > 0) "HTTP $code (khali jawab)" else "jawab nahi mila"
        val j = try { JSONObject(body) } catch (_: Exception) { null }
        val e = j?.optJSONObject("error")
        val msg = e?.optString("message")?.ifBlank { null } ?: j?.optString("message")?.ifBlank { null } ?: body
        return mask(msg).replace(Regex("\\s+"), " ").trim().take(140).ifBlank { "HTTP $code" }
    }

    private fun probe(slot: String, key: String, p: Prov): Analysis {
        return try {
            val checkUrl = if (p.checkPath.isNotEmpty()) p.base + p.checkPath else p.base + p.modelsPath
            val r1 = exec(reqFor(checkUrl, key, p))
            if (!r1.ok) return Analysis(slot, false, p.id, p.name, p.site, r1.code, reasonOf(r1.body, r1.code), 0, emptyList())
            var code = r1.code
            var body = r1.body
            if (p.checkPath.isNotEmpty()) {
                val r2 = exec(reqFor(p.base + p.modelsPath, key, p))
                if (!r2.ok) return Analysis(slot, false, p.id, p.name, p.site, r2.code, reasonOf(r2.body, r2.code), 0, emptyList())
                code = r2.code; body = r2.body
            }
            val models = parseModels(p, body)
            if (models.isEmpty()) return Analysis(slot, false, p.id, p.name, p.site, code, "connected lekin models list khali/nahi mili", 0, emptyList())
            val free = models.filter { it.free }.map { it.id }.distinct()
            val detail = "${p.name} (${p.site}) | models: ${models.size} | free: ${free.size}"
            Analysis(slot, true, p.id, p.name, p.site, 200, detail, models.size, free.take(80))
        } catch (e: Exception) {
            Analysis(slot, false, p.id, p.name, p.site, 0, netWhy(e), 0, emptyList())
        }
    }

    /** Key kis provider ki hai ye khud dhoondo (prefix + live test). */
    private fun detect(slot: String, key0: String, prefer: String?): Analysis {
        val key = key0.trim()
        if (key.isBlank()) return Analysis(slot, false, "", "Key khali", "", 0, "Key paste nahi ki", 0, emptyList())
        if (key.length < 12) return Analysis(slot, false, "", "Key bahut chhoti", "", 0, "Ye API key jeisi nahi lagti (bahut chhoti). Poori key copy karo.", 0, emptyList())
        val cands = candidates(key, prefer)
        var last: Analysis? = null
        for (p in cands) {
            val a = probe(slot, key, p)
            last = a
            if (a.ok) return a
            if (a.code == 0) break   // network down: baqi providers par try karna bekar
            // Strong prefix (sirf ek hi provider) ho to wahi asli jawab hai, aur try mat karo
            if (cands.size == 1) return a
        }
        val tail = last?.let { " | last (${it.providerName}): ${it.detail.take(80)}" } ?: ""
        return Analysis(slot, false, "", "Pehchan nahi mili", "", last?.code ?: 0,
            "Ye key kisi jaane-pehchane provider se match nahi hui (Gemini/OpenRouter/Grok/Mistral/Groq/Cerebras/OpenAI/DeepSeek/SiliconFlow/Together/Fireworks/SambaNova/NVIDIA try hue).$tail", 0, emptyList())
    }

    /**
     * Ek key analyze karo: provider ka naam, official site, test, models aur FREE models.
     * slot = "gem" | "or" | "xai" | "extra" (report isi slot par save hoti hai).
     */
    fun analyze(slot: String, key: String): Analysis {
        val prefer = when (slot) { "gem" -> "gem"; "or" -> "or"; "xai" -> "xai"; else -> null }
        val a = detect(slot, key, prefer)
        saveReport(a)
        if (slot == "extra") {
            Store.put("extra_try_at", System.currentTimeMillis().toString())
            if (a.ok) {
                if (a.providerId == "gem") {
                    clearExtraInfoOnly()
                    Store.put("extra_prov", "gem"); Store.put("extra_name", a.providerName); Store.put("extra_site", a.site)
                } else applyExtra(a)
            }
        }
        return a
    }

    /** Chaaron keys analyze + free models dhoondo. Blocking (worker thread se bulao). */
    fun analyzeAll(): List<Analysis> {
        val out = ArrayList<Analysis>()
        out.add(if (gemSet()) analyze("gem", gem()) else Analysis("gem", false, "", "Save nahi", "", 0, "Gemini key save nahi hai", 0, emptyList()))
        out.add(if (orSet()) analyze("or", or()) else Analysis("or", false, "", "Save nahi", "", 0, "OpenRouter key save nahi hai", 0, emptyList()))
        out.add(if (extraSet()) analyze("extra", extra()) else Analysis("extra", false, "", "Save nahi", "", 0, "Extra key save nahi hai", 0, emptyList()))
        out.add(if (xaiSet()) analyze("xai", xai()) else Analysis("xai", false, "", "Save nahi", "", 0, "Grok (xAI) key save nahi hai", 0, emptyList()))
        return out
    }

    // ---------------- report (free models list yaad rehti hai) ----------------
    private fun analysisToJson(a: Analysis): JSONObject {
        val fa = JSONArray()
        for (f in a.free) fa.put(f)
        return JSONObject().put("slot", a.slot).put("ok", a.ok).put("pid", a.providerId).put("pname", a.providerName)
            .put("site", a.site).put("code", a.code).put("detail", a.detail).put("total", a.total).put("free", fa)
    }

    private fun analysisFromJson(o: JSONObject): Analysis {
        val fl = ArrayList<String>()
        val fa = o.optJSONArray("free")
        if (fa != null) for (i in 0 until fa.length()) { val v = fa.optString(i); if (v.isNotBlank()) fl.add(v) }
        return Analysis(o.optString("slot"), o.optBoolean("ok"), o.optString("pid"), o.optString("pname"),
            o.optString("site"), o.optInt("code"), o.optString("detail"), o.optInt("total"), fl)
    }

    private fun saveReport(a: Analysis) {
        val arr = try { JSONArray(Store.s("keys_report", "[]")) } catch (_: Exception) { JSONArray() }
        val n = JSONArray()
        var replaced = false
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("slot") == a.slot) { n.put(analysisToJson(a)); replaced = true } else n.put(o)
        }
        if (!replaced) n.put(analysisToJson(a))
        Store.put("keys_report", n.toString())
    }

    fun report(): List<Analysis> {
        val arr = try { JSONArray(Store.s("keys_report", "[]")) } catch (_: Exception) { JSONArray() }
        val out = ArrayList<Analysis>()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.add(analysisFromJson(it)) }
        return out
    }

    fun reportFor(slot: String): Analysis? = report().firstOrNull { it.slot == slot }

    // ---------------- key test (ping) ----------------
    /** Chaaron slots ki chhoti test calls. Blocking. Missing key wale slot FAIL dikhate hain ("save nahi"). */
    fun testAll(): List<Res> {
        val out = ArrayList<Res>()
        if (gemSet()) {
            val m = gemModel()
            out.add(pingGem(gem(), m, false, "Gemini"))
            out.add(pingGem(gem(), m, true, "Gemini"))
        } else out.add(Res("Gemini (slot 1) — key nahi", false, 0, "Pehle Gemini / Google AI Studio key save karo"))
        out.add(if (orSet()) pingOr() else Res("OpenRouter (slot 2) — key nahi", false, 0, "Optional — OpenRouter key save karo"))
        out.add(if (extraSet()) pingExtra() else Res("Extra key (slot 3) — save nahi", false, 0, "Optional — koi bhi key paste karo, SARA pehchan legi"))
        out.add(if (xaiSet()) pingXai() else Res("Grok (xAI) (slot 4) — key nahi", false, 0, "Optional — Grok (xAI) key save karo"))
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

    private fun pingGem(key: String, model: String, search: Boolean, label: String): Res {
        val base = if (label == "Gemini") "Gemini" else label
        val name = if (search) "$base + web search: $model" else "$base normal: $model"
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
        return openAiPing("OpenRouter", name, req)
    }

    /** Grok (xAI) jaise OpenAI-compatible provider ki sach mein chhoti chat ping. */
    private fun openAiPing(tag: String, name: String, req: Request): Res {
        return try {
            http.newCall(req).execute().use { r ->
                val s = r.body?.string() ?: ""
                if (r.isSuccessful) {
                    val c = try { JSONObject(s).optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content") ?: "" } catch (_: Exception) { "" }
                    Res(name, true, r.code, if (c.isBlank()) "jawab mila (khali text)" else "jawab mila: " + mask(c).replace(Regex("\\s+"), " ").trim().take(40))
                } else {
                    val msg = try { JSONObject(s).optJSONObject("error")?.optString("message") ?: "" } catch (_: Exception) { "" }
                    Res(name, false, r.code, if (msg.isBlank()) "$tag error" else mask(msg).replace(Regex("\\s+"), " ").trim().take(120))
                }
            }
        } catch (e: Exception) { Res(name, false, 0, netWhy(e)) }
    }

    private fun pingXai(): Res {
        val key = xai()
        if (key.isBlank()) return Res("Grok (xAI)", false, 0, "Grok key saved nahi")
        val cached = try { Router.rank("fast").firstOrNull { it.prov == "xai" }?.id } catch (_: Throwable) { null }
        if (cached == null) {
            // List abhi load nahi hui: /models se key check (koi token kharch nahi)
            return try {
                probeHttp.newCall(Request.Builder().url("$XAI_BASE/models").header("Authorization", "Bearer $key").header("Accept", "application/json").build()).execute().use { r ->
                    val s = r.body?.string() ?: ""
                    if (r.isSuccessful) {
                        val a = try { JSONObject(s).optJSONArray("data") } catch (_: Exception) { null }
                        val n = a?.length() ?: 0
                        Res("Grok (xAI) models list", true, r.code, "key sahi hai | models: $n")
                    } else Res("Grok (xAI) models list", false, r.code, reasonOf(s, r.code))
                }
            } catch (e: Exception) { Res("Grok (xAI) models list", false, 0, netWhy(e)) }
        }
        val name = "Grok (xAI): $cached"
        val body = JSONObject().put("model", cached)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "ping")))
            .put("max_tokens", 8).put("stream", false)
        val req = Request.Builder().url("$XAI_BASE/chat/completions")
            .header("Authorization", "Bearer $key")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        return openAiPing("Grok (xAI)", name, req)
    }

    /** Extra key: analyze (provider pehchan + models + free list) aur chhota ping. */
    private fun pingExtra(): Res {
        val key = extra()
        if (key.isBlank()) return Res("Extra key", false, 0, "Extra key saved nahi")
        val a = analyze("extra", key)
        if (!a.ok) return Res("Extra key", false, a.code, a.detail)
        if (a.providerId == "gem") return Res("Extra key = Google AI Studio (Gemini)", true, 200,
            "Ye Gemini key hai — slot 1 (Gemini) mein lagao. ${a.total} models, ${a.free.size} free")
        val base = provById(a.providerId)?.base ?: extraBase()
        val model = a.free.firstOrNull() ?: run {
            try { Router.rank("fast").firstOrNull { it.prov == "ex" }?.id } catch (_: Throwable) { null }
        }
        val name = "${a.providerName}: ${model ?: "models list"}"
        if (base.isBlank() || model == null) return Res(name, true, 200, "${a.site} | models: ${a.total}, free: ${a.free.size} | test chat ke liye model nahi mila")
        val body = JSONObject().put("model", model)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "ping")))
            .put("max_tokens", 8).put("stream", false)
        val req = Request.Builder().url(base.trimEnd('/') + "/chat/completions")
            .header("Authorization", "Bearer $key")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        return openAiPing(a.providerName, name, req)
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
        .replace(Regex("xai-[A-Za-z0-9_\\-]{8,}"), "***")
        .replace(Regex("sk-[A-Za-z0-9_\\-]{8,}"), "***")
        .replace(Regex("gsk_[A-Za-z0-9_\\-]{8,}"), "***")
        .replace(Regex("csk-[A-Za-z0-9_\\-]{8,}"), "***")
        .replace(Regex("nvapi-[A-Za-z0-9_\\-]{8,}"), "***")
        .replace(Regex("(?i)(x-goog-api-key|api[_-]?key|access_token|token|password)=[^&\\s\"']+"), "$1=***")

    private fun netWhy(e: Exception): String = when (e) {
        is UnknownHostException -> "internet/DNS masla — Wi-Fi ya mobile data check karo"
        is SocketTimeoutException -> "timeout — network slow hai, dobara test karo"
        is SSLException -> "secure connection (TLS) fail — date/time aur network check karo"
        else -> "network: " + ((e.localizedMessage ?: e.javaClass.simpleName).take(100))
    }
}
