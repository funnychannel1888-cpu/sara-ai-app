package com.sara.assistant

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Model router: user ki Gemini key ke saare models aur OpenRouter key ke saare models ki list (catalog) khud
 * dhoond kar, har kaam (plan / code / review / fast) ke liye sabse behtar model chunta hai.
 * Ek model/provider thak jaye (429, credit khatam, 5xx) to agla try hota hai; review hamesha coder se alag model se.
 *
 *   Router.refresh(force)      : dono keys se list laana aur save karna (24 ghante cache)
 *   Router.ask(role, ...)      : best model chain se jawab
 *   Router.onKeyChanged()      : key badalne par saare cooldown/dead/limit flags saaf (memory mein hain, Store mein nahi)
 *   Store "bmodels"            : (optional) apni marzi ki list, comma se alag. OpenRouter model ke aage "or:" lagao.
 *   Store "bmode"              : Auto | Gemini | OpenRouter
 *
 * Note: web search (Google Search grounding) ka quota Gemini ki aam text limit se ALAG hota hai, is liye
 * search call ki cooldown "model|gs" key par lagti hai aur 429 par wahi sawal bina search ke dobara poochha jata hai.
 */
object Router {
    class M(val id: String, val prov: String, val ctx: Int, val maxOut: Int, val free: Boolean) {
        val shown: String get() = when (prov) { "or" -> "or:$id"; "xai" -> "xai:$id"; "ex" -> "ex:$id"; else -> id }
    }

    @Volatile var last = ""
    @Volatile var lastError = ""
    @Volatile private var lastTry = 0L
    private var cache: List<M> = emptyList()
    private var cacheAt = 0L
    // Cooldown / dead flags sirf memory mein hain (Store mein kuch nahi) - lekin inhe key badalne par
    // hamesha saaf karna zaroori hai, warna purani key ka 3 ghante wala "roz ki limit" flag nayi key par bhi laga rehta hai.
    // Search ki cooldown alag rakhi jati hai ("|gs"), taake web search ka quota khatam hone se normal jawab band na ho.
    private val cool = java.util.concurrent.ConcurrentHashMap<String, Long>()   // model (ya model|gs) -> kab tak chhodo
    private val dead: MutableSet<String> = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())   // is session mein na chalne wale model
    /** Aakhri jawab web search ke baghair diya gaya? (Research report mein likhne ke liye, is thread ka) */
    private val skipNow = ThreadLocal<Boolean>()
    @Volatile var lastSearchSkipped = false
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private val httpLong = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(420, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()
    private fun catFile() = File(Store.dir(), "models.json")

    // ---------------- catalog ----------------
    @Synchronized private fun load() {
        if (cache.isNotEmpty()) return
        try {
            val o = JSONObject(catFile().readText())
            cacheAt = o.optLong("t")
            val l = ArrayList<M>()
            val g = o.optJSONArray("gem") ?: JSONArray()
            for (i in 0 until g.length()) { val e = g.getJSONObject(i); l.add(M(e.getString("id"), "gem", e.optInt("ctx"), e.optInt("out"), false)) }
            val r = o.optJSONArray("or") ?: JSONArray()
            for (i in 0 until r.length()) { val e = r.getJSONObject(i); l.add(M(e.getString("id"), "or", e.optInt("ctx"), e.optInt("out"), e.optBoolean("free"))) }
            for (prov in listOf("xai", "ex")) {
                val x = o.optJSONArray(prov) ?: JSONArray()
                for (i in 0 until x.length()) { val e = x.getJSONObject(i); l.add(M(e.getString("id"), prov, e.optInt("ctx"), e.optInt("out"), e.optBoolean("free"))) }
            }
            cache = l
        } catch (_: Exception) { }
    }

    fun count(prov: String): Int { load(); return cache.count { it.prov == prov } }

    private val oaBad = Regex("embed|whisper|tts|moderation|rerank|dall-e|sora|aqa|guard|safeguard|babbage|davinci|image")

    /** OpenAI-compatible provider (Grok / extra) ke models ki list. Free models pricing ya provider free-tier se. */
    private fun fetchOaModels(base0: String, key: String, freeAll: Boolean, tag: String): JSONArray {
        val out = JSONArray()
        val base = base0.trim().trimEnd('/')
        if (base.isBlank() || key.isBlank()) return out
        try {
            val req = Request.Builder().url("$base/models").header("Authorization", "Bearer $key").header("Accept", "application/json").build()
            http.newCall(req).execute().use { r ->
                val s = r.body?.string() ?: ""
                if (!r.isSuccessful) { lastError = "$tag models list: code ${r.code}"; return out }
                val a: JSONArray? = try {
                    val j = JSONObject(s)
                    j.optJSONArray("data") ?: j.optJSONArray("models")
                } catch (_: Exception) {
                    try { JSONArray(s) } catch (_: Exception) { null }
                }
                if (a == null) return out
                for (i in 0 until a.length()) {
                    val m = a.optJSONObject(i) ?: continue
                    val id = m.optString("id").ifBlank { m.optString("name") }.trim()
                    if (id.isBlank()) continue
                    val low = id.lowercase()
                    if (oaBad.containsMatchIn(low)) continue
                    val outMod = m.optJSONObject("architecture")?.optJSONArray("output_modalities")?.toString() ?: ""
                    if (outMod.isNotEmpty() && !outMod.contains("text")) continue
                    val pr = m.optJSONObject("pricing")
                    val zero = pr != null &&
                        (pr.optString("prompt") == "0" || pr.optString("prompt") == "0.0") &&
                        (pr.optString("completion") == "0" || pr.optString("completion") == "0.0")
                    val free = freeAll || zero || id.endsWith(":free") || low.contains("free")
                    out.put(JSONObject().put("id", id)
                        .put("ctx", m.optInt("context_length", m.optInt("context_window")))
                        .put("out", m.optJSONObject("top_provider")?.optInt("max_completion_tokens") ?: 0)
                        .put("free", free))
                }
            }
        } catch (e: Exception) { lastError = "$tag list: ${e.message}" }
        return out
    }

    /** Dono keys se models ki list. Background thread se bulao. Wapas: chhota report. */
    @Synchronized fun refresh(force: Boolean = false): String {
        load()
        if (!force && cache.isNotEmpty() && System.currentTimeMillis() - cacheAt < 24 * 3600_000L) return summary()
        if (!force && System.currentTimeMillis() - lastTry < 600_000L) return summary()      // list na mile to 10 minute tak dobara nahi
        lastTry = System.currentTimeMillis()
        val gem = JSONArray(); val orr = JSONArray()
        val gk = Store.s("key")
        if (gk.isNotBlank()) {
            try {
                var token = ""
                for (page in 0 until 6) {
                    val url = "https://generativelanguage.googleapis.com/v1beta/models?pageSize=200" + (if (token.isNotEmpty()) "&pageToken=$token" else "")
                    http.newCall(Request.Builder().url(url).header("x-goog-api-key", gk).build()).execute().use { r ->
                        val s = r.body?.string() ?: ""
                        if (!r.isSuccessful) { lastError = "Gemini models list: code ${r.code}"; token = ""; return@use }
                        val j = JSONObject(s)
                        val a = j.optJSONArray("models") ?: JSONArray()
                        for (i in 0 until a.length()) {
                            val m = a.getJSONObject(i)
                            val methods = m.optJSONArray("supportedGenerationMethods")?.toString() ?: ""
                            if (!methods.contains("generateContent")) continue
                            gem.put(JSONObject().put("id", m.optString("name").removePrefix("models/")).put("ctx", m.optInt("inputTokenLimit")).put("out", m.optInt("outputTokenLimit")))
                        }
                        token = j.optString("nextPageToken", "")
                    }
                    if (token.isEmpty()) break
                }
            } catch (e: Exception) { lastError = "Gemini list: ${e.message}" }
        }
        val ok = Store.s("or_key").trim()
        if (ok.isNotBlank()) {
            for (path in listOf("models/user", "models")) {
                try {
                    http.newCall(Request.Builder().url("https://openrouter.ai/api/v1/$path").header("Authorization", "Bearer $ok").build()).execute().use { r ->
                        val s = r.body?.string() ?: ""
                        if (!r.isSuccessful) { lastError = "OpenRouter $path: code ${r.code}"; return@use }
                        val a = JSONObject(s).optJSONArray("data") ?: JSONArray()
                        for (i in 0 until a.length()) {
                            val m = a.getJSONObject(i)
                            val id = m.optString("id")
                            if (id.isBlank()) continue
                            val out = m.optJSONObject("architecture")?.optJSONArray("output_modalities")?.toString() ?: ""
                            if (out.isNotEmpty() && !out.contains("text")) continue
                            val pr = m.optJSONObject("pricing")
                            val free = pr != null && pr.optString("prompt") == "0" && pr.optString("completion") == "0"
                            orr.put(JSONObject().put("id", id).put("ctx", m.optInt("context_length"))
                                .put("out", m.optJSONObject("top_provider")?.optInt("max_completion_tokens") ?: 0).put("free", free))
                        }
                    }
                } catch (e: Exception) { lastError = "OpenRouter list: ${e.message}" }
                if (orr.length() > 0) break
            }
        }
        val xaiArr = if (Keys.xaiSet()) fetchOaModels(Keys.XAI_BASE, Keys.xai(), true, "Grok (xAI)") else JSONArray()
        val exArr = if (Keys.extraSet()) {
            Keys.ensureExtraInfo()
            val ep = Keys.extraProv(); val eb = Keys.extraBase()
            if (ep.isNotBlank() && ep != "gem" && eb.isNotBlank())
                fetchOaModels(eb, Keys.extra(), Keys.extraFreeAll(), Keys.extraName().ifBlank { "Extra" })
            else JSONArray()
        } else JSONArray()
        if (gem.length() == 0 && orr.length() == 0 && xaiArr.length() == 0 && exArr.length() == 0)
            return "Models ki list nahi mili (${lastError.ifEmpty { "keys ya internet check karo" }})."
        try {
            catFile().writeText(JSONObject().put("t", System.currentTimeMillis()).put("gem", gem).put("or", orr)
                .put("xai", xaiArr).put("ex", exArr).toString())
        } catch (_: Exception) { }
        cache = emptyList(); cacheAt = 0L; load()
        dead.clear(); cool.clear()
        return summary()
    }

    fun refreshAsync(onDone: ((String) -> Unit)? = null) {
        Thread { val r = try { refresh(true) } catch (e: Throwable) { "list nahi mili: ${e.message}" }; onDone?.invoke(r) }.start()
    }

    /**
     * Key badalne par: purani key ke saare cooldown / dead / roz-ki-limit / search-quota flags saaf.
     * (Memory mein hain, isliye yahi ek jagah se saaf hote hain. Store mein inke liye koi key nahi hai.)
     */
    fun onKeyChanged() {
        cool.clear(); dead.clear()
        Llm.lastDaily = false; Llm.lastSearchBlocked = false; Llm.lastError = ""
        lastError = ""; last = ""; lastTry = 0L
        lastSearchSkipped = false; skipNow.set(false)
        cache = emptyList(); cacheAt = 0L          // nayi key se taza list (refresh) aayegi
    }

    /** Is thread ka aakhri jawab web search ke baghair tha? */
    fun searchWasSkipped(): Boolean = skipNow.get() == true

    /** Cooldown / dead / roz-ki-limit / search-quota flags saaf (memory). Key badalne par khud bhi chalta hai. */
    fun clearLimits(): String {
        cool.clear(); dead.clear()
        Llm.lastDaily = false; Llm.lastSearchBlocked = false; Llm.lastError = ""
        lastError = ""; lastSearchSkipped = false
        return "Limit / cooldown flags saaf ho gaye (ab dobara koshish hogi)"
    }

    /** Har model ka haal: "chal raha" / "limit" / "band" aur (limit mein) kab tak. */
    class Health(val model: String, val state: String, val until: Long, val why: String) {
        fun sub(): String {
            val left = until - System.currentTimeMillis()
            val whenTxt = when {
                left <= 0L -> ""
                left < 60_000L -> "~1 minute"
                left < 3600_000L -> "~" + (left / 60_000L) + " minute"
                else -> "~" + (left / 3600_000L) + " ghante"
            }
            return when (state) {
                "band" -> "Band (404 / model nahi mila) — is session mein try nahi hoga"
                "limit" -> "Limit/cooldown" + (if (whenTxt.isNotBlank()) ": $whenTxt baqi" else "") + (if (why.isNotBlank()) " | $why" else "")
                else -> "Chal raha (koi cooldown nahi)"
            }
        }
    }

    /** Jadwal ke liye: SARA jin models ko abhi use karti hai, un ka haal. */
    fun health(): List<Health> {
        load()
        val now = System.currentTimeMillis()
        val ranked = try { rank("fast") } catch (_: Throwable) { emptyList<M>() }
        var all: List<M> = ranked.filter { it.prov == "gem" }.take(6) + ranked.filter { it.prov == "or" }.take(3) +
            ranked.filter { it.prov == "xai" || it.prov == "ex" }.take(4)
        if (all.isEmpty()) {
            if (Store.s("key").isNotBlank()) all = listOf(
                M(Llm.DEFAULT_TEXT_MODEL, "gem", 0, 0, false),
                M("gemini-pro-latest", "gem", 0, 0, false),
                M("gemini-flash-lite-latest", "gem", 0, 0, false))
            val dm = Store.s("or_model", "")
            if (Store.s("or_key").isNotBlank() && dm.isNotBlank()) all = all + M(dm, "or", 0, 0, true)
        }
        val out = ArrayList<Health>()
        for (m in all) {
            val c1 = cool[ckOf(m, false)] ?: 0L
            val c2 = cool[ckOf(m, true)] ?: 0L
            val until = maxOf(c1, c2)
            val state = when {
                m.shown in dead -> "band"
                until > now -> "limit"
                else -> "chal raha"
            }
            val why = when {
                c2 > c1 -> "web search ka quota"
                c1 > now -> "normal call"
                else -> ""
            }
            out.add(Health(m.shown, state, if (until > now) until else 0L, why))
        }
        return out
    }

    fun summary(): String {
        load()
        val g = cache.count { it.prov == "gem" }; val o = cache.count { it.prov == "or" }
        val x = cache.count { it.prov == "xai" }; val e = cache.count { it.prov == "ex" }
        if (g + o + x + e == 0) return "Abhi models ki list nahi (keys save karo / internet check karo)."
        val parts = ArrayList<String>()
        if (g > 0) parts.add("Gemini: $g models")
        if (o > 0) parts.add("OpenRouter: $o models")
        if (e > 0) parts.add((Keys.extraName().ifBlank { "Extra" }) + ": $e models")
        if (x > 0) parts.add("Grok: $x models")
        val code = rank("code").take(3).joinToString(", ") { it.shown }
        return parts.joinToString(", ") + ". Code ke liye behtareen: ${code.ifBlank { "abhi list khali" }}"
    }

    // ---------------- ranking ----------------
    private val gemBad = Regex("image|tts|embed|aqa|imagen|veo|live|audio|robotics|computer-use|learnlm|gemma|banana|translate|guard")
    private val orBad = Regex("embed|moderation|guard|whisper|tts|image|audio|vision|-vl|:extended|safeguard|roleplay|rp\\b|nsfw|uncensored|instruct-0|davinci|babbage")

    private fun version(l: String): Double = Regex("(\\d+(?:\\.\\d+)?)").find(l)?.groupValues?.get(1)?.toDoubleOrNull() ?: 1.0

    private fun score(m: M, role: String): Double {
        val l = m.id.lowercase()
        var s: Double
        if (m.prov == "gem") {
            if (gemBad.containsMatchIn(l)) return -1.0
            val lite = l.contains("lite"); val flash = l.contains("flash"); val pro = l.contains("pro")
            s = if (role == "fast") (if (lite) 70.0 else if (flash) 64.0 else if (pro) 40.0 else 30.0)
                else (if (pro) 66.0 else if (flash && !lite) 48.0 else if (lite) 30.0 else 25.0)
            s += version(l) * 3
            if (l.contains("latest")) s += 1.5
            if (l.contains("thinking")) s += if (role == "fast") -4.0 else 2.0
            if (l.contains("-exp")) s -= 2.0
        } else {
            if (orBad.containsMatchIn(l)) return -1.0
            val fam = when {
                l.contains("claude") && l.contains("opus") -> 84.0
                l.contains("claude") && l.contains("sonnet") -> 80.0
                l.contains("gpt-5") -> 80.0
                l.contains("claude") -> 62.0
                l.contains("o3") || l.contains("o4") -> 70.0
                l.contains("gemini") && l.contains("pro") -> 72.0
                l.contains("gemini") -> 55.0
                l.contains("gpt-4.1") || l.contains("gpt-4o") -> 66.0
                l.contains("qwen") && l.contains("coder") -> 72.0
                l.contains("deepseek") -> 64.0
                l.contains("kimi") -> 66.0
                l.contains("glm") -> 62.0
                l.contains("grok") -> 62.0
                l.contains("minimax") -> 58.0
                l.contains("codestral") || l.contains("devstral") -> 58.0
                l.contains("qwen") -> 54.0
                l.contains("mistral") -> 48.0
                l.contains("llama") -> 44.0
                else -> 34.0
            }
            s = fam + minOf(version(l.substringAfter('/')), 20.0) * 0.8
            val small = Regex("(^|[^0-9])(1|2|3|4|7|8|9|12|14)b\\b|mini|nano|lite|small|tiny|flash|haiku").containsMatchIn(l)
            if (role == "fast") { s = if (small) s + 20.0 else s - 12.0 } else if (small) s -= 18.0
            if (m.free) s -= 7.0
            if (m.ctx in 1..63999 && role != "fast") s -= 14.0
        }
        if ((role == "code" || role == "plan") && m.maxOut in 1..7999) s -= 10.0
        if (role == "review" && m.prov == "gem" && l.contains("lite")) s -= 10.0
        return s
    }

    fun rank(role: String): List<M> {
        load()
        val mode = Store.s("bmode", "Auto")
        val hasG = Store.s("key").isNotBlank() && mode != "OpenRouter"
        val hasO = Store.s("or_key").isNotBlank() && mode != "Gemini"
        val hasXai = Keys.xaiSet() && mode != "Gemini"
        val hasEx = Keys.extraSet() && Keys.extraProv().isNotBlank() && Keys.extraProv() != "gem" && mode != "Gemini"
        val paidOk = Store.b("allowpaid", false)
        // OpenRouter / extra ke paid models tab tak nahi jab tak user khud "Paid models ki ijazat" ON na kare. Gemini: user ki apni key (free tier).
        return cache.filter {
            (it.prov == "gem" && hasG) ||
                (it.prov == "or" && hasO && (it.free || paidOk || it.id.endsWith(":free"))) ||
                (it.prov == "xai" && hasXai && (it.free || paidOk)) ||
                (it.prov == "ex" && hasEx && (it.free || paidOk))
        }
            .map { Pair(it, score(it, role)) }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
    }

    /** Is kaam ke liye model chain: apni list > ranked (dono providers ek dusre ke baad) */
    private fun chain(role: String, avoid: String, needSearch: Boolean): List<M> {
        load()
        val paidOk = Store.b("allowpaid", false)
        val pinned = Store.s("bmodels").split(",").map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull {
            if (it.startsWith("or:")) {
                val id = it.removePrefix("or:")
                val known = cache.firstOrNull { m -> m.prov == "or" && m.id == id }
                // muft hona pakka na ho (list mein nahi / paid) to chhor do
                if (paidOk || id.endsWith(":free") || known?.free == true) M(id, "or", known?.ctx ?: 0, known?.maxOut ?: 0, true) else null
            } else if (it.startsWith("xai:")) {
                if (!Keys.xaiSet() && !paidOk) null else {
                    val id = it.removePrefix("xai:")
                    val known = cache.firstOrNull { m -> m.prov == "xai" && m.id == id }
                    M(id, "xai", known?.ctx ?: 0, known?.maxOut ?: 0, true)
                }
            } else if (it.startsWith("ex:")) {
                if (!Keys.extraSet() || Keys.extraProv() == "gem") null else {
                    val id = it.removePrefix("ex:")
                    val known = cache.firstOrNull { m -> m.prov == "ex" && m.id == id }
                    if (paidOk || id.endsWith(":free") || known?.free == true || Keys.extraFreeAll()) M(id, "ex", known?.ctx ?: 0, known?.maxOut ?: 0, true) else null
                }
            } else M(it, "gem", 0, 0, false)
        }
        val ranked = rank(role)
        val g = ranked.filter { it.prov == "gem" }.take(4)
        val o = ranked.filter { it.prov == "or" }.take(4)
        val more = ranked.filter { it.prov == "xai" || it.prov == "ex" }.take(6)
        // behtar score wala pehle; saare providers ke models mile hue, taake ek ruk jaye to doosra tayyar ho
        val mixed = (g + o + more).sortedByDescending { score(it, role) }
        var all = (pinned + mixed).distinctBy { it.shown }
        if (all.isEmpty()) {
            // list nahi mili: purane tay-shuda Gemini models
            if (Store.s("key").isNotBlank()) all = listOf(M(Llm.DEFAULT_TEXT_MODEL, "gem", 0, 0, false), M("gemini-pro-latest", "gem", 0, 0, false), M("gemini-flash-lite-latest", "gem", 0, 0, false))
            val dm = Store.s("or_model", "")
            if (Store.s("or_key").isNotBlank() && Store.s("bmode", "Auto") != "Gemini" && dm.isNotBlank() && (paidOk || dm.endsWith(":free"))) all = all + M(dm, "or", 0, 0, true)
        }
        if (needSearch) all = all.filter { it.prov == "gem" }
        if (avoid.isNotBlank() && all.size > 1) {
            val a = all.filter { it.shown != avoid }; val b = all.filter { it.shown == avoid }
            all = a + b
        }
        return all
    }

    // ---------------- ask ----------------
    private fun ckOf(m: M, search: Boolean): String = (if (m.prov == "gem") m.shown else m.prov) + (if (search) "|gs" else "")

    /**
     * role: plan | code | review | fast. Fail hone par null (wajah lastError / Llm.lastError mein).
     * avoid: is model ko aakhri mein rakho (review ke liye: jis ne code likha tha wo na ho).
     * search=true wali call limit se fail ho (aksar Google Search grounding ka alag quota) to usi sawal ko
     * bina search ke dobara poochha jata hai - jawab milta hai, bas us hisse ke liye "web search nahi mili" note.
     */
    fun ask(role: String, system: String, user: String, max: Int, json: Boolean = false, search: Boolean = false, avoid: String = "", long: Boolean = false): String? {
        skipNow.set(false)
        lastSearchSkipped = false
        val out = askChain(role, system, user, max, json, search, avoid, long)
        if (out != null || !search) return out
        val e1 = (Llm.lastError.ifBlank { lastError }).take(150)
        skipNow.set(true)
        lastSearchSkipped = true
        val note = "\n\n[WEB SEARCH ABHI NAHI MILI: is hisse ka jawab apne ilm se do aur saaf likho ke is hisse mein web search/taza sources nahi mile. Jhooth ya man-gadhant sources na banao.]"
        val out2 = askChain(role, system, user + note, max, json, false, avoid, long)
        if (out2 != null) return out2
        val e2 = Llm.lastError.ifBlank { lastError }
        lastError = "web search fail ($e1) | bina search bhi fail ($e2)".take(300)
        Llm.lastError = lastError
        return null
    }

    /** Ek daur: model chain par koshish (search jaisa diya gaya waisa hi). */
    private fun askChain(role: String, system: String, user: String, max: Int, json: Boolean, search: Boolean, avoid: String, long: Boolean): String? {
        load()
        val nowT = System.currentTimeMillis()
        if (cache.isEmpty()) { if (nowT - lastTry > 600_000L) try { refresh(false) } catch (_: Throwable) { } }
        else if (nowT - cacheAt > 24 * 3600_000L && nowT - lastTry > 600_000L) Thread { try { refresh(true) } catch (_: Throwable) { } }.start()   // purani list: peechhe taza karo, jawab mein der nahi
        val ch = chain(role, avoid, search)
        if (ch.isEmpty()) { lastError = "Koi model nahi: Gemini / OpenRouter / Grok / Extra key save karo"; Llm.lastError = lastError; return null }
        var tried = 0
        val now0 = System.currentTimeMillis()
        for (m in ch) {
            if (tried >= 6) break
            if (m.shown in dead) continue
            val ck = ckOf(m, search)
            if ((cool[ck] ?: 0L) > System.currentTimeMillis()) continue
            tried++
            val out: String? = when (m.prov) {
                "gem" -> Llm.ask(system, listOf(Pair("user", user)), if (m.maxOut > 0) minOf(max, m.maxOut) else max, json, null, m.id, long, search, true)
                    .also {
                        if (it == null && (Llm.lastError.contains("limit") || Llm.lastError.contains("429")))
                            cool[ck] = System.currentTimeMillis() + (if (Llm.lastDaily) 3 * 3600_000L else if (Llm.lastSearchBlocked) 20 * 60_000L else 45_000L)
                        if (it == null && Llm.lastError.contains("Model nahi mila")) dead.add(m.shown)
                    }
                "or" -> orAsk(m, system, user, max, long)
                else -> oaAsk(m, system, user, max, long)
            }
            if (!out.isNullOrBlank()) { last = m.shown; return out }
            if (m.prov != "gem") Llm.lastError = lastError
        }
        if (tried == 0 && ch.isNotEmpty()) {
            // sab ki roz ki limit poori (lamba cooldown): intezaar aur dobara koshish bekar
            val nowC = System.currentTimeMillis()
            val soon = ch.mapNotNull { cool[ckOf(it, search)] }.minOrNull() ?: 0L
            if (soon - nowC > 10 * 60_000L) {
                val mins = ((soon - nowC) / 60_000L).coerceAtLeast(1)
                val head = when {
                    Llm.lastDaily -> "Gemini ki roz ki muft limit poori (429)"
                    search && Llm.lastSearchBlocked -> "web search (Google Search) ka muft quota poori (429)"
                    else -> "Gemini ka limit/quota poori (429)"
                }
                lastError = "$head — saare models ~$mins minute cooldown mein. Kal dobara koshish karo ya doosri key (OpenRouter / Grok / Extra) lagao"
                Llm.lastError = lastError
                return null
            }
            // sab cooldown mein: thodi der ruk kar sab se pehle wale ko ek aur mauka
            try { Thread.sleep(4000) } catch (_: InterruptedException) { }
            cool.clear()
            val m = ch.first()
            val out = when (m.prov) {
                "gem" -> Llm.ask(system, listOf(Pair("user", user)), max, json, null, m.id, long, search, true)
                "or" -> orAsk(m, system, user, max, long)
                else -> oaAsk(m, system, user, max, long)
            }
            if (!out.isNullOrBlank()) { last = m.shown; return out }
        }
        if (now0 > 0 && Llm.lastError.isEmpty()) Llm.lastError = lastError
        return null
    }

    private fun orAsk(m: M, system: String, user: String, max: Int, long: Boolean): String? {
        val key = Store.s("or_key").trim()
        if (key.isBlank()) { lastError = "OpenRouter key nahi"; return null }
        val cap = if (m.maxOut > 0) minOf(max, m.maxOut) else minOf(max, 16000)
        val body = JSONObject().put("model", m.id).put("max_tokens", cap).put("temperature", 0.6)
            .put("messages", JSONArray().put(JSONObject().put("role", "system").put("content", system))
                .put(JSONObject().put("role", "user").put("content", user)))
            .toString().toRequestBody("application/json".toMediaType())
        val req = Request.Builder().url("https://openrouter.ai/api/v1/chat/completions")
            .header("Authorization", "Bearer $key").header("HTTP-Referer", "https://sara.local").header("X-OpenRouter-Title", "SARA AI Android").post(body).build()
        for (attempt in 1..2) {
            try {
                (if (long) httpLong else http).newCall(req).execute().use { r ->
                    val s = r.body?.string() ?: ""
                    if (r.isSuccessful) {
                        val j = JSONObject(s)
                        val c = j.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.opt("content")
                        val text = when (c) {
                            is String -> c
                            is JSONArray -> (0 until c.length()).joinToString("") { c.optJSONObject(it)?.optString("text") ?: "" }
                            else -> ""
                        }.trim()
                        if (text.isNotEmpty()) return text
                        lastError = "OpenRouter ${m.id}: khali jawab"
                        return null
                    }
                    val msg = try { JSONObject(s).optJSONObject("error")?.optString("message") ?: "" } catch (_: Exception) { "" }
                    lastError = "OpenRouter ${m.id}: code ${r.code} ${msg.replace(Regex("\\s+"), " ").trim().take(120)}"
                    when (r.code) {
                        401, 403 -> { cool["or"] = System.currentTimeMillis() + 10 * 60_000L; return null }
                        402 -> { cool["or"] = System.currentTimeMillis() + 10 * 60_000L; lastError = "OpenRouter par is model ke liye credit chahiye (402): SARA paid model use nahi karti"; return null }
                        404, 400 -> { dead.add(m.shown); return null }
                        429 -> { cool["or"] = System.currentTimeMillis() + 45_000L; lastError = "OpenRouter ka muft quota/rate-limit poora (429). Thodi der baad dobara koshish karo; SARA paid model par khud nahi jati."; return null }
                        else -> { if (r.code < 500) return null }
                    }
                }
            } catch (e: Exception) { lastError = "OpenRouter network: ${e.message}" }
            try { Thread.sleep(1500L * attempt) } catch (_: InterruptedException) { }
        }
        return null
    }

    /** Grok (xAI) aur Extra key (koi bhi OpenAI-compatible provider): ek hi generic raasta. */
    private fun oaAsk(m: M, system: String, user: String, max: Int, long: Boolean): String? {
        val isXai = m.prov == "xai"
        if (!isXai && Keys.extraProv().isBlank()) Keys.ensureExtraInfo()
        if (!isXai && Keys.extraProv() == "gem") { lastError = "Extra slot mein Gemini key hai — Gemini (slot 1) use karo"; return null }
        val key = if (isXai) Keys.xai() else Keys.extra()
        val base = if (isXai) Keys.XAI_BASE else Keys.extraBase()
        val tag = if (isXai) "Grok (xAI)" else Keys.extraName().ifBlank { "Extra" }
        val ck = if (isXai) "xai" else "ex"
        if (key.isBlank() || base.isBlank()) { lastError = "$tag key save nahi / base nahi mila"; return null }
        val cap = if (m.maxOut > 0) minOf(max, m.maxOut) else minOf(max, 16000)
        val body = JSONObject().put("model", m.id).put("max_tokens", cap).put("temperature", 0.6)
            .put("messages", JSONArray().put(JSONObject().put("role", "system").put("content", system))
                .put(JSONObject().put("role", "user").put("content", user)))
            .toString().toRequestBody("application/json".toMediaType())
        val req = Request.Builder().url(base.trimEnd('/') + "/chat/completions")
            .header("Authorization", "Bearer $key").header("HTTP-Referer", "https://sara.local").header("X-OpenRouter-Title", "SARA AI Android").post(body).build()
        for (attempt in 1..2) {
            try {
                (if (long) httpLong else http).newCall(req).execute().use { r ->
                    val s = r.body?.string() ?: ""
                    if (r.isSuccessful) {
                        val j = JSONObject(s)
                        val c = j.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.opt("content")
                        val text = when (c) {
                            is String -> c
                            is JSONArray -> (0 until c.length()).joinToString("") { c.optJSONObject(it)?.optString("text") ?: "" }
                            else -> ""
                        }.trim()
                        if (text.isNotEmpty()) return text
                        lastError = "$tag ${m.id}: khali jawab"
                        return null
                    }
                    val msg = try { JSONObject(s).optJSONObject("error")?.optString("message") ?: "" } catch (_: Exception) { "" }
                    lastError = "$tag ${m.id}: code ${r.code} ${msg.replace(Regex("\\s+"), " ").trim().take(120)}"
                    when (r.code) {
                        401, 403 -> { cool[ck] = System.currentTimeMillis() + 10 * 60_000L; return null }
                        402 -> { cool[ck] = System.currentTimeMillis() + 10 * 60_000L; lastError = "$tag: is model ke liye credit chahiye (402)"; return null }
                        404, 400 -> { dead.add(m.shown); return null }
                        429 -> { cool[ck] = System.currentTimeMillis() + 45_000L; lastError = "$tag ka muft quota/rate-limit (429). Thodi der baad dobara koshish karo."; return null }
                        else -> { if (r.code < 500) return null }
                    }
                }
            } catch (e: Exception) { lastError = "$tag network: ${e.message}" }
            try { Thread.sleep(1500L * attempt) } catch (_: InterruptedException) { }
        }
        return null
    }
}
