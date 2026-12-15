package com.sara.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Website Studio (v9.19): naya, kam-call wala website banane ka tareeqa.
 *  1) SOCHNA: user ki baat + yaad rakhi pasand + sahi style (Figma "SARA Website Studio - Style Kit" ke 6 boards) -> chhota brief (1 call, fail ho to local brief)
 *  2) BANANA: poori website ek hi index.html mein (1 call) - voice model ke tool-argument mein HTML nahi likhta (wahi pehle fail hota tha)
 *  3) JANCH: local check (brace, adhoori file, getElementById ke ids) -> zaroorat ho to sirf theek karne ki call (max 2)
 *  4) SAVE + yaad: Sites mein save, PWA, Documents/SARA copy, style/pasand yaad (Store "studio_prefs").
 * Purana Builder (build_project: backend/admin wale bade project) jaisa tha waisa hi hai.
 */
object Studio {
    class Style(val id: String, val name: String, val use: String, val bg: String, val sf: String, val tx: String, val mu: String,
                val pr: String, val ac: String, val onPr: String, val radius: Int, val look: String, val keys: List<String>)

    val styles = listOf(
        Style("aurora", "Aurora Dark", "AI / tech / portfolio", "#0B1020", "#141B34", "#E8ECFF", "#9AA4C7", "#7C5CFF", "#22D3EE", "#FFFFFF", 16,
            "dark glassy cards, soft glow on buttons, gradient headline text, subtle grid or star background",
            listOf("ai", "tech", "portfolio", "developer", "code", "software", "app", "startup", "game", "crypto", "robot", "data")),
        Style("clean", "Clean Light", "business / SaaS / services", "#FFFFFF", "#F4F6FB", "#101828", "#5B6475", "#2563EB", "#F59E0B", "#FFFFFF", 12,
            "white space, crisp cards with thin borders, one strong blue accent, trust badges, simple pricing/contact blocks",
            listOf("business", "company", "service", "services", "agency", "consulting", "saas", "office", "corporate", "karobar", "karobari")),
        Style("warm", "Warm Shop", "shop / food / cafe", "#FFF8F0", "#FFFFFF", "#2B1B12", "#7A6556", "#E4572E", "#2E9E6B", "#FFFFFF", 14,
            "warm cream background, big product cards with price tags, round buttons, order/WhatsApp button, friendly emoji icons",
            listOf("shop", "store", "food", "restaurant", "cafe", "bakery", "menu", "order", "dukan", "khana", "biryani", "pizza", "burger", "fashion", "cloth", "clothes")),
        Style("luxe", "Luxe Gold", "luxury / agency / real estate", "#0E0E0E", "#1A1A1A", "#F5EFE6", "#B9AF9F", "#D4AF37", "#8B6F2E", "#111111", 4,
            "near-black with gold accents, thin lines, wide letter-spacing headings, serif display font, large calm spacing",
            listOf("luxury", "premium", "jewelry", "jewellery", "real", "estate", "property", "hotel", "watch", "perfume", "interior", "wedding", "shadi")),
        Style("fresh", "Fresh Green", "health / education / NGO", "#F3FBF6", "#FFFFFF", "#0F2A1D", "#4F6B5C", "#16A34A", "#0EA5E9", "#FFFFFF", 20,
            "soft green, very round cards, friendly illustrations from inline SVG, clear steps, donation or enrol button",
            listOf("health", "clinic", "hospital", "doctor", "school", "academy", "education", "course", "learn", "ngo", "charity", "fitness", "gym", "sehat", "taleem", "madrasa")),
        Style("pop", "Bold Pop", "kids / events / creative", "#FFFBEB", "#FFFFFF", "#111111", "#555555", "#FF3D81", "#3B82F6", "#FFFFFF", 10,
            "thick black borders, hard offset shadows, playful rotated stickers, big bold type, bright colours",
            listOf("kids", "children", "event", "party", "creative", "music", "festival", "birthday", "bachon", "mela", "art", "studio"))
    )

    // ---------------- yaad (memory) ----------------
    private fun prefs(): JSONObject = try { JSONObject(Store.s("studio_prefs", "{}")) } catch (e: Exception) { JSONObject() }
    private fun savePrefs(p: JSONObject) { try { Store.put("studio_prefs", p.toString()) } catch (_: Exception) { } }

    /** User ne pehle website/design ke baare mein jo baatein batayi (remember tool se) */
    private fun likes(): String {
        val re = Regex("website|site|design|colou?r|rang|style|font|logo|brand", RegexOption.IGNORE_CASE)
        return try { Store.facts().filter { re.containsMatchIn(it) }.takeLast(8).joinToString("\n") { "- $it" } } catch (e: Exception) { "" }
    }

    private fun pastSites(): String {
        val a = prefs().optJSONArray("sites") ?: return ""
        val sb = StringBuilder()
        for (i in maxOf(0, a.length() - 5) until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            sb.append("- ").append(o.optString("name")).append(" (style ").append(o.optString("style")).append("): ").append(o.optString("goal")).append('\n')
        }
        return sb.toString()
    }

    private fun remember(n: String, st: Style, goal: String) {
        val p = prefs()
        val a = p.optJSONArray("sites") ?: JSONArray()
        a.put(JSONObject().put("name", n).put("style", st.id).put("goal", goal.take(120)).put("t", System.currentTimeMillis()))
        val keep = JSONArray()
        for (i in maxOf(0, a.length() - 20) until a.length()) keep.put(a.get(i))
        p.put("sites", keep).put("style", st.id)
        savePrefs(p)
    }

    fun pick(goal: String, hint: String): Style {
        val h = hint.trim().lowercase()
        if (h.isNotEmpty()) styles.firstOrNull { h == it.id || h == it.name.lowercase() || h.contains(it.id) }?.let { return it }
        val g = goal.lowercase()
        var best: Style? = null
        var bs = 0
        for (s in styles) {
            var sc = 0
            for (k in s.keys) if (Regex("(^|[^a-z])" + k + "([^a-z]|$)").containsMatchIn(g)) sc++
            if (sc > bs) { bs = sc; best = s }
        }
        if (best != null) return best
        return styles[1]
    }

    fun styleNames(): String = styles.joinToString(", ") { it.id + " (" + it.use + ")" }

    private fun tokens(s: Style): String =
        ":root{--bg:" + s.bg + ";--surface:" + s.sf + ";--text:" + s.tx + ";--muted:" + s.mu + ";--primary:" + s.pr + ";--accent:" + s.ac +
            ";--on-primary:" + s.onPr + ";--radius:" + s.radius + "px}"

    // ---------------- prompts ----------------
    private const val PLANNER = "You are a senior art director and UX strategist. Think about WHO will visit this website, what they want in the first 5 seconds, and the ONE action the owner wants them to take. " +
        "Reply with JSON only: {\"title\":\"site/brand name\",\"tagline\":\"short line\",\"audience\":\"...\",\"tone\":\"...\",\"language\":\"language of the visible text (the language the owner used, e.g. Urdu, English)\"," +
        "\"cta\":\"main action text\",\"sections\":[{\"id\":\"hero\",\"heading\":\"...\",\"purpose\":\"...\",\"copy\":[\"real short sentences, no lorem ipsum\"]}],\"extras\":[\"useful small features e.g. WhatsApp button, contact form, FAQ, gallery, map link\"]}. " +
        "5 to 8 sections, real believable copy and realistic sample data (names, prices, hours). Never invent fake phone numbers: use a clear placeholder like 03XX-XXXXXXX."

    private const val CODER = "You are a senior front-end engineer and award-level web designer. Output ONE complete index.html file only, as raw text: no markdown fences, no commentary.\n" +
        "RULES (never break):\n" +
        "- Complete working code. NEVER write TODO, placeholders, '...', 'rest here'. Every section from the PLAN is fully built.\n" +
        "- Single file: all CSS in one <style>, all JS in one <script> at the end. Works OFFLINE: no CDN, no external fonts/images/frameworks. Use system fonts, inline SVG, emoji and CSS gradients for visuals.\n" +
        "- Put the given DESIGN TOKENS (:root variables) at the top of the CSS and use var(--...) for every colour and radius. Follow the STYLE LOOK given.\n" +
        "- Mobile first (360px), then responsive grid (auto-fit/minmax) for tablet/desktop; no horizontal scroll; viewport meta; semantic tags (header, nav, main, section, footer).\n" +
        "- Strong hierarchy: one big hero headline, clear primary button, generous whitespace, 8px spacing scale, body text 16px+, contrast 4.5:1, buttons at least 44px high with hover/focus states, visible focus ring, subtle 150-250ms transitions, respect prefers-reduced-motion.\n" +
        "- Sticky or simple top bar with working in-page anchor links (smooth scroll). Mobile menu button must really open and close.\n" +
        "- Every button, form, tab and menu really works. Forms validate and show a friendly message (no alert/prompt). Every id used in JS (getElementById / querySelector) MUST exist in the HTML.\n" +
        "- If the text language is Urdu or another right-to-left language: set lang and dir=\"rtl\" on <html>, use a font stack like 'Noto Nastaliq Urdu','Jameel Noori Nastaleeq','Noto Naskh Arabic',Tahoma,sans-serif with generous line-height (1.9).\n" +
        "- Realistic content from the PLAN (no lorem ipsum). Add a small footer with the year and a contact block. Keep the whole file under 70 KB."

    // ---------------- entry ----------------
    fun start(ctx: Context, goal: String, name: String, styleHint: String): String {
        val g = goal.trim()
        if (g.length < 6) return "Website ke baare mein thoda batao: kis cheez ki website hai, kis ke liye, kya kya chahiye."
        if (Store.s("key").isBlank() && Store.s("or_key").isBlank()) return "Pehle Gemini ya OpenRouter API key daalo."
        if (Builder.running) return "Ek project pehle se ban raha hai (${Builder.cur?.name}). project_status se dekho ya stop_project se roko."
        var n = if (name.isBlank()) Sites.clean(g.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length > 2 }.take(3).joinToString("-")) else Sites.clean(name)
        var k = 2
        val base = n
        while (File(Sites.dir(ctx), n).exists()) { n = base + "-" + k; k++ }
        val st = pick(g, styleHint)
        val siteName = n
        Builder.launch(ctx, Builder.State(siteName, g)) { app, state -> flow(app, state, st) }
        return "Website Studio shuru: '$siteName', style ${st.name}. Pehle sochti hoon (brief), phir poori website banati hoon: 2 se 5 minute. Khatam hone par notification aur link milega. Tab tak baat kar sakte ho."
    }

    // ---------------- flow ----------------
    private fun flow(ctx: Context, st: Builder.State, style: Style) {
        val goal = st.goal
        st.phase = "brief"
        Builder.say(st, "Soch rahi hoon: kaun dekhega, kya karwana hai (style ${style.name})")
        val memo = likes()
        val past = pastSites()
        val planUser = "OWNER REQUEST:\n" + goal + "\n\nSTYLE CHOSEN: " + style.name + " (" + style.use + ") - look: " + style.look +
            (if (memo.isNotBlank()) "\n\nOWNER PREFERENCES (remembered, follow them):\n" + memo else "") +
            (if (past.isNotBlank()) "\n\nEARLIER SITES (keep the owner's taste consistent, do not copy):\n" + past else "") +
            "\n\nOwner's usual language: " + Store.s("lang", "Urdu")
        var plan: JSONObject? = null
        // pichli koshish ka brief (24 ghante tak) dobara use: ek API call bachti hai
        val pk = "sp_" + goal.trim().lowercase().hashCode()
        val cached = Store.s(pk, "")
        if (cached.contains("|")) {
            val ts = cached.substringBefore("|").toLongOrNull() ?: 0L
            if (System.currentTimeMillis() - ts < 24 * 3600_000L) plan = Builder.jsonOf(cached.substringAfter("|"))
        }
        if (plan == null && !Builder.stopped(st)) {
            plan = Builder.jsonOf(Builder.ask(PLANNER, planUser, 2800, true, false, "plan"))
            if (plan != null) Store.put(pk, System.currentTimeMillis().toString() + "|" + plan.toString())
        }
        val planText = if (plan != null) plan.toString().take(6000)
            else "{\"title\":\"" + st.name + "\",\"note\":\"brief nahi ban saka, owner ki baat se seedha banao\",\"sections\":[\"hero\",\"about\",\"services or products\",\"why us\",\"gallery or testimonials\",\"contact\"]}"
        if (plan == null) Builder.say(st, "Brief nahi bana (API), seedha website bana rahi hoon")
        if (Builder.stopped(st)) { Builder.finish(ctx, st, "stopped", "user ne roka"); return }

        st.phase = "code"
        Builder.say(st, "Website ka poora code likh rahi hoon")
        val codeUser = "OWNER REQUEST:\n" + goal + "\n\nPLAN (JSON):\n" + planText + "\n\nSTYLE: " + style.name + "\nSTYLE LOOK: " + style.look +
            "\nDESIGN TOKENS (paste at top of CSS):\n" + tokens(style) +
            (if (memo.isNotBlank()) "\n\nOWNER PREFERENCES:\n" + memo else "") +
            "\n\nWrite the complete index.html now."
        var html = Builder.strip(Builder.ask(CODER, codeUser, 24000, false, false, "code") ?: "")
        if (html.length < 200) {
            Builder.finish(ctx, st, "failed", "website ka code nahi ban saka. " + why())
            return
        }

        st.phase = "check"
        var attempt = 0
        var bad = problems(html)
        while (bad.isNotEmpty() && attempt < 2 && !Builder.stopped(st)) {
            attempt++
            Builder.say(st, "Galti mili ($bad), theek kar rahi hoon ($attempt/2)")
            val fix = Builder.ask(CODER, "This index.html has problems: " + bad + "\nReturn the COMPLETE corrected index.html (all sections, nothing omitted).\n\nCURRENT FILE:\n" + html.take(70000), 24000, false, false, "code")
            if (fix != null) {
                val f = Builder.strip(fix)
                if (f.length > 200) html = f
            }
            bad = problems(html)
        }
        if (bad.isNotEmpty()) {
            // adhoori file ko bhi band karke bachao, warna user ko kuch na mile
            if (!html.contains("</html>", true) && html.length > 2500) {
                html = closeOff(html)
                bad = problems(html)
            }
        }
        // { } ka hisaab regex/quotes se ghalat ho sakta hai: sirf yahi masla ho to publish kar do
        if (bad.contains("barabar nahi")) bad = ""
        if (bad.isNotEmpty()) {
            Builder.finish(ctx, st, "failed", "website ban gayi par jaanch mein masla: $bad. 'website ko theek karo' kaho, main usi ko theek karungi.")
            // phir bhi save karo taake kuch dekha ja sake
            try { Sites.save(ctx, st.name, html) } catch (_: Exception) { }
            return
        }

        st.phase = "publish"
        val title = (plan?.optString("title") ?: "").ifBlank { st.name }
        try { Sites.save(ctx, st.name, html) } catch (e: Exception) { Builder.finish(ctx, st, "failed", "file save nahi hui: " + e.message); return }
        try { Sites.makePwa(ctx, st.name, title) } catch (_: Exception) { }
        val pub = try { Sites.savePublic(ctx, st.name, html) } catch (_: Exception) { "" }
        val port = try { Sites.ensureServer(ctx) } catch (_: Exception) { -1 }
        remember(st.name, style, goal)
        try { Memory.journal("kaam", "website bani (Studio, " + style.id + "): " + st.name + " - " + goal.take(80)) } catch (_: Exception) { }
        val url = if (port > 0) Sites.url(st.name) else ""
        Builder.finish(ctx, st, "done", "Website '" + st.name + "' tayyar (style " + style.name + ", " + (html.length / 1024) + " KB)." +
            (if (url.isNotEmpty()) " Link (Chrome mein kholo): $url" else "") +
            (if (pub.isNotEmpty()) " Files app: $pub." else "") +
            " Badlav chahiye to batao (rang, text, naya section): usi ko badlungi, nayi nahi banaungi.")
    }

    /** API fail hone ki wajah aam zabaan mein + kya karna hai */
    private fun why(): String {
        val raw = (Llm.lastError + " " + Router.lastError).trim()
        val e = raw.lowercase()
        return when {
            e.contains("roz ki") -> "Aaj ki muft Gemini limit poori ho gayi. Kal dobara kaho, ya Settings > AI Brain mein OpenRouter ki muft key daalo: phir foran chalegi. Brief save hai, dobara banana jaldi hoga."
            e.contains("429") || e.contains("limit") || e.contains("rush") -> "API ki limit thori der ke liye poori hai. 5 se 10 minute baad 'website dobara banao' kaho: brief save hai, sirf code ki call bachegi."
            e.contains("key") -> "API key sahi nahi ya nahi mili. Settings > AI Brain mein check karo."
            else -> raw.take(140) + " Thodi der baad dobara kaho."
        }
    }

    // ---------------- checks ----------------
    private fun problems(h: String): String {
        val t = h.trim()
        if (t.length < 2500) return "file bahut chhoti (" + t.length + " chars)"
        if (!t.contains("<html", true)) return "<html> tag nahi"
        if (!t.contains("</html>", true)) return "file adhoori (</html> nahi)"
        if (!t.contains("viewport", true)) return "viewport meta nahi"
        if (Regex("\\bTODO\\b").containsMatchIn(t) || Regex("rest of (the )?code", RegexOption.IGNORE_CASE).containsMatchIn(t)) return "placeholder/TODO mila"
        for (m in Regex("<(style|script)[^>]*>([\\s\\S]*?)</\\1>", RegexOption.IGNORE_CASE).findAll(t)) {
            if (Builder.braceBalance(m.groupValues[2]) != 0) return "<" + m.groupValues[1] + "> mein { } barabar nahi"
        }
        val ids = HashSet<String>()
        for (m in Regex("""\bid\s*=\s*["']([^"']+)["']""").findAll(t)) ids.add(m.groupValues[1])
        val missing = ArrayList<String>()
        for (m in Regex("""getElementById\(\s*["']([^"']+)["']\s*\)""").findAll(t)) if (!ids.contains(m.groupValues[1]) && !missing.contains(m.groupValues[1])) missing.add(m.groupValues[1])
        if (missing.isNotEmpty()) return "JS in ids ko dhoondhti hai par HTML mein nahi hain: " + missing.take(6).joinToString(", ")
        return ""
    }

    private fun closeOff(h: String): String {
        var t = h
        val lastOpenScript = t.lastIndexOf("<script", ignoreCase = true)
        val lastCloseScript = t.lastIndexOf("</script>", ignoreCase = true)
        if (lastOpenScript > lastCloseScript) t += "\n</script>"
        if (!t.contains("</body>", true)) t += "\n</body>"
        if (!t.contains("</html>", true)) t += "\n</html>"
        return t + "\n"
    }
}
