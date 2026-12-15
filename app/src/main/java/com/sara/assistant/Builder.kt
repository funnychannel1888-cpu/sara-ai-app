package com.sara.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Bada project builder (website / web-app / admin panel), Google AI Studio jaisa:
 *   plan -> research (web search) -> shared contract -> file-by-file lamba code -> khud check (static + Termux node)
 *   -> galtiyan khud theek -> publish (local server, PWA, Termux copy, optional Node backend).
 * Background thread par chalta hai (TaskService se zinda rehta hai). improve() usi project ko badalta/theek karta hai.
 */
object Builder {
    class State(val name: String, val goal: String) {
        @Volatile var status = "running"      // running | done | failed | stopped
        @Volatile var phase = "plan"
        @Volatile var summary = ""
        val log = ArrayList<String>()
    }

    @Volatile var cur: State? = null
    @Volatile private var thread: Thread? = null
    @Volatile private var stopFlag = false
    val running: Boolean get() = thread?.isAlive == true

    private const val BACKEND_PORT = 8800
    private val textExt = setOf("html", "css", "js", "json", "svg", "txt", "md", "webmanifest")

    private val CODER = """You are a senior full-stack engineer and an award-level UI designer. You write COMPLETE, production-quality, working code.
RULES (never break):
- Output the requested file ONLY, as raw text. No markdown fences, no explanations before or after.
- NEVER use placeholders, "TODO", "...", "rest of code here", "similar to above". Write every line.
- Build ONLY the features listed in FEATURES, each one complete: markup, style, handler, logic, saved data and visible feedback. Do not add unrelated extras and do not leave any feature half done.
- Every button, link, form, tab, modal and menu must really work (event listeners wired, handlers defined, data saved and shown). Forms validate and show clear messages.
- Works OFFLINE with plain HTML/CSS/vanilla JS: no CDN, no npm packages (backend: Node built-ins only), no frameworks. System fonts only. Visuals through inline SVG, emoji and CSS gradients.
- Respect the shared CONTRACT exactly (file names, element ids, function names, storage keys, API routes). Do not invent other names for things the contract defines. Use only functions listed in the contract or in ALREADY WRITTEN.
- Realistic seed data so every page looks alive on first open.
DESIGN (this is what makes the product feel professional):
- Follow the DESIGN SYSTEM given (palette, mood, fonts, radius, signature look) and put every colour, radius, shadow and spacing in CSS variables; never hard-code colours in pages.
- Mobile first (360px wide), then tablet/desktop with a responsive grid (auto-fit/minmax). 8px spacing scale, a clear type scale (one display size, headings, body 16px, small), strong visual hierarchy, generous whitespace, max readable line length.
- Sticky top bar; on app-like products a bottom tab bar on phones. Cards with subtle border/shadow, consistent icon style (inline SVG or emoji), buttons min 44px high with hover/focus/active/disabled states, visible focus ring.
- Always include loading, empty (with a call to action), error and success states; toasts for feedback; a custom modal for confirm/delete (no alert/confirm/prompt).
- Contrast at least 4.5:1, labelled inputs, prefers-reduced-motion respected, transitions 150-250ms, no clutter.
- Pages must not overflow horizontally; tables scroll inside their own container."""

    // ---------------- public entry points ----------------
    fun start(ctx: Context, goal: String, name: String, backendWanted: Boolean): String {
        val g = goal.trim()
        if (g.length < 8) return "Project ka goal detail mein batao (kya banana hai, kaun se pages/features)."
        if (Store.s("key").isBlank() && Store.s("or_key").isBlank()) return "Pehle Gemini ya OpenRouter API key daalo."
        if (running) return "Ek project pehle se ban raha hai (${cur?.name}). project_status se dekho ya stop_project se roko."
        val n = if (name.isBlank()) "" else Sites.clean(name)
        if (n.isNotEmpty() && File(Sites.dir(ctx), n).exists())
            return "'$n' pehle se bana hai. Usme badlav/galti theek karne ke liye improve_project(name='$n', request=...) use karo. Alag project chahiye to naya naam do."
        return launch(ctx, State(n.ifEmpty { "project" }, g)) { app, st -> createFlow(app, st, backendWanted) }
    }

    fun improve(ctx: Context, name: String, request: String): String {
        if (Store.s("key").isBlank() && Store.s("or_key").isBlank()) return "Pehle Gemini ya OpenRouter API key daalo."
        if (running) return "Ek project pehle se chal raha hai (${cur?.name}). Khatam hone do ya stop_project karo."
        val n = Sites.resolve(ctx, name) ?: return "Is naam ka project nahi mila. list_websites se naam dekho."
        return launch(ctx, State(n, if (request.isBlank()) "check + errors theek karo" else request)) { app, st -> improveFlow(app, st, request) }
    }

    fun stop() { stopFlag = true }

    fun statusText(): String {
        val s = cur ?: return "Koi project build nahi chal raha."
        val last = synchronized(s.log) { s.log.takeLast(6).joinToString("\n") }
        return "Project: ${s.name} | ${s.status} | phase: ${s.phase}" + (if (s.summary.isNotBlank()) "\n${s.summary}" else "") + "\n$last"
    }

    internal fun launch(ctx: Context, st: State, flow: (Context, State) -> Unit): String {
        val app = ctx.applicationContext
        cur = st; stopFlag = false
        try { app.startForegroundService(Intent(app, TaskService::class.java)) } catch (e: Exception) { }
        val t = Thread {
            try { flow(app, st) }
            catch (e: Throwable) { finish(app, st, "failed", "error: ${e.message ?: e.javaClass.simpleName}") }
        }
        thread = t
        t.start()
        Memory.journal("kaam", "project build: ${st.goal.take(120)}")
        return "Project build shuru ho gaya. Bade project mein 10-30 minute lag sakte hain: main plan, research, ek ek file ki poori coding, galtiyan check karna aur publish khud karungi. Tum doosra kaam kar sakte ho; progress project_status se, aur khatam hone par notification aayegi."
    }

    // ---------------- helpers ----------------
    internal fun say(st: State, s: String) {
        synchronized(st.log) { st.log.add(s.take(200)); while (st.log.size > 120) st.log.removeAt(0) }
        TaskService.update("Project ${st.name}", s)
        Work.add("code", "Project ${st.name}", s)
    }

    internal fun stopped(st: State): Boolean {
        if (stopFlag) { return true }
        return false
    }

    /** role: plan | code | review | fast. Router dono keys (Gemini + OpenRouter) ke behtareen model chunta hai. */
    @Volatile private var lastCallAt = 0L

    /** Limit (429 / quota / rush) aaye to build fail nahi hota: kuch der ruk kar dobara koshish (8 baar tak). */
    internal fun ask(system: String, user: String, max: Int, json: Boolean = false, search: Boolean = false, role: String = "code", avoid: String = ""): String? {
        for (round in 0..8) {
            // free API ki per-minute limit se bachne ke liye do calls ke beech thoda faasla
            val gap = 2500L - (System.currentTimeMillis() - lastCallAt)
            if (gap > 0L && !stopFlag) { try { Thread.sleep(gap) } catch (_: InterruptedException) { } }
            Llm.lastError = ""
            Router.lastError = ""
            val r = Router.ask(role, system, user, max, json, search, avoid, true)
            lastCallAt = System.currentTimeMillis()
            if (r != null) return r
            val err = (Llm.lastError + " " + Router.lastError).lowercase()
            if (err.contains("roz ki")) { cur?.let { say(it, "Aaj ki muft API limit poori hai") }; return null }
            val limited = err.contains("429") || err.contains("limit") || err.contains("quota") || err.contains("rush") || err.contains("503")
            if (!limited || round >= 8 || stopFlag) return null
            val wait = minOf(25 + (round + 1) * 15, 100)
            cur?.let { say(it, "API limit poori hai - $wait second ruk kar dobara koshish (${round + 1}/8)...") }
            var w = 0
            while (w < wait && !stopFlag) {
                try { Thread.sleep(1000L) } catch (_: InterruptedException) { return null }
                w++
            }
            if (stopFlag) return null
        }
        return null
    }

    internal fun strip(s: String): String {
        var t = s.trim()
        if (t.startsWith("```")) { t = t.substringAfter('\n', ""); }
        if (t.endsWith("```")) t = t.removeSuffix("```")
        return t.trim() + "\n"
    }

    internal fun jsonOf(s: String?): JSONObject? {
        if (s == null) return null
        val a = s.indexOf('{'); val b = s.lastIndexOf('}')
        if (a < 0 || b <= a) return null
        return try { JSONObject(s.substring(a, b + 1)) } catch (e: Exception) { null }
    }

    private fun safePath(p: String): String? {
        val t = p.trim().trimStart('/')
        if (t.isEmpty() || t.length > 60 || t.contains("..") || !Regex("[A-Za-z0-9_./-]+").matches(t)) return null
        return if (t.substringAfterLast('.', "").lowercase() in textExt) t else null
    }

    private fun root(ctx: Context, n: String) = File(Sites.dir(ctx), n)

    private fun writeFile(ctx: Context, n: String, path: String, text: String) {
        val f = File(root(ctx, n), path)
        f.parentFile?.mkdirs()
        f.writeText(text, Charsets.UTF_8)
    }

    private fun readAll(ctx: Context, n: String): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        val r = root(ctx, n)
        var total = 0L
        r.walkTopDown().filter { it.isFile }.sortedBy { it.path }.forEach { f ->
            val rel = f.relativeTo(r).path.replace('\\', '/')
            if (rel.substringAfterLast('.', "").lowercase() in textExt && rel != "manifest.webmanifest" && rel != "sw.js" && !rel.endsWith(".prev.html") && total < 900_000) {
                val t = f.readText(Charsets.UTF_8); total += t.length; out[rel] = t
            }
        }
        return out
    }

    internal fun metaFile(ctx: Context, n: String) = File(File(ctx.filesDir, "projects").also { it.mkdirs() }, "$n.json")
    internal fun loadMeta(ctx: Context, n: String): JSONObject = try { JSONObject(metaFile(ctx, n).readText()) } catch (e: Exception) { JSONObject() }
    internal fun saveMeta(ctx: Context, n: String, m: JSONObject) { try { metaFile(ctx, n).writeText(m.toString()) } catch (e: Exception) { } }

    private fun backup(ctx: Context, n: String) {
        try {
            val dst = File(File(ctx.filesDir, "site_backups"), "$n/${System.currentTimeMillis()}")
            root(ctx, n).copyRecursively(dst, true)
            dst.parentFile?.listFiles()?.sortedBy { it.name }?.dropLast(3)?.forEach { it.deleteRecursively() }
        } catch (e: Exception) { }
    }

    /** Pehle likhi hui file ka chhota khaka (ids, functions, classes) taaki doosri files match karein. */
    private fun summary(path: String, t: String): String {
        val ext = path.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "css" -> "classes/vars: " + Regex("(?:^|[\\s,}])\\.([A-Za-z][\\w-]*)").findAll(t).map { it.groupValues[1] }.distinct().take(90).joinToString(" ") +
                " | " + Regex("(--[\\w-]+)\\s*:").findAll(t).map { it.groupValues[1] }.distinct().take(40).joinToString(" ")
            "js" -> "functions/objects: " + Regex("(?:function\\s+([A-Za-z_$][\\w$]*)|(?:const|let|var)\\s+([A-Za-z_$][\\w$]*)\\s*=|window\\.([A-Za-z_$][\\w$]*)\\s*=)")
                .findAll(t).map { it.groupValues[1].ifEmpty { it.groupValues[2].ifEmpty { it.groupValues[3] } } }.distinct().take(70).joinToString(" ")
            "html" -> "ids: " + Regex("id\\s*=\\s*[\"']([\\w-]+)[\"']").findAll(t).map { it.groupValues[1] }.distinct().take(70).joinToString(" ")
            else -> t.take(200)
        }
    }

    private fun looksComplete(path: String, t: String): Boolean {
        val ext = path.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "html" -> t.contains("</html>", true)
            "css" -> t.count { it == '{' } <= t.count { it == '}' }
            "js" -> braceBalance(t) <= 0
            "json" -> try { JSONObject(t); true } catch (e: Exception) { try { JSONArray(t); true } catch (e2: Exception) { false } }
            else -> true
        }
    }

    /** { } ka hisaab, strings aur comments chhod kar (node na ho tab ke liye). */
    internal fun braceBalance(t: String): Int {
        var d = 0; var i = 0; val n = t.length
        while (i < n) {
            val c = t[i]
            when {
                c == '/' && i + 1 < n && t[i + 1] == '/' -> { while (i < n && t[i] != '\n') i++ }
                c == '/' && i + 1 < n && t[i + 1] == '*' -> { i += 2; while (i + 1 < n && !(t[i] == '*' && t[i + 1] == '/')) i++; i++ }
                c == '"' || c == '\'' || c == '`' -> {
                    val q = c; i++
                    while (i < n && t[i] != q) { if (t[i] == '\\') i++; if (q != '`' && i < n && t[i] == '\n') break; i++ }
                }
                c == '{' -> d++
                c == '}' -> d--
            }
            i++
        }
        return d
    }

    // ---------------- static checks ----------------
    class Issue(val path: String, val text: String)

    private fun staticCheck(files: Map<String, String>, nodeOk: Boolean): List<Issue> {
        val out = ArrayList<Issue>()
        val htmls = files.filter { it.key.endsWith(".html", true) }
        val jsAll = files.filter { it.key.endsWith(".js", true) }.values.joinToString("\n") + "\n" +
            htmls.values.joinToString("\n") { h -> Regex("<script(?![^>]*\\bsrc=)[^>]*>([\\s\\S]*?)</script>", RegexOption.IGNORE_CASE).findAll(h).joinToString("\n") { it.groupValues[1] } }
        val ids = HashSet<String>()
        for ((_, t) in files) {
            Regex("id\\s*=\\s*[\\\\]?[\"'`]([\\w-]+)").findAll(t).forEach { ids.add(it.groupValues[1]) }
            Regex("\\.id\\s*=\\s*[\"'`]([\\w-]+)").findAll(t).forEach { ids.add(it.groupValues[1]) }
        }
        for ((p, t) in htmls) {
            if (!t.contains("</html>", true)) out.add(Issue(p, "file adhoori hai (</html> nahi) - poori likho"))
            val dir = p.substringBeforeLast('/', "")
            Regex("(?:src|href)\\s*=\\s*[\"']([^\"'#?]+)[\"']", RegexOption.IGNORE_CASE).findAll(t).forEach { m ->
                val ref = m.groupValues[1].trim()
                if (ref.isEmpty() || ref.startsWith("http") || ref.startsWith("//") || ref.startsWith("mailto:") || ref.startsWith("tel:") ||
                    ref.startsWith("data:") || ref.startsWith("javascript:") || ref.startsWith("{") || ref.contains("\${")) return@forEach
                val target = if (ref.startsWith("/")) ref.trimStart('/') else (if (dir.isEmpty()) ref else "$dir/$ref").replace("./", "")
                if (!files.containsKey(target) && !target.endsWith("/") && target != "manifest.webmanifest" && target != "sw.js" && !target.startsWith("icon-") && !target.startsWith("images/"))
                    out.add(Issue(p, "'$ref' file project mein nahi hai (ya to wo file banao ya link sahi karo)"))
            }
            Regex("on(?:click|change|submit|input|keyup)\\s*=\\s*\"\\s*(?:return\\s+)?([A-Za-z_$][\\w$]*)(?:\\.[\\w$.]+)?\\s*\\(", RegexOption.IGNORE_CASE).findAll(t).forEach { m ->
                val fnName = m.groupValues[1]
                if (fnName in setOf("if", "this", "event", "window", "document", "console", "alert", "confirm", "history", "location", "navigator")) return@forEach
                val fe = Regex.escape(fnName)
                val defined = Regex("(function\\s+$fe\\b|\\b$fe\\s*[=:]|window\\.$fe\\b|\\b(?:const|let|var)\\s+$fe\\b)").containsMatchIn(jsAll)
                if (!defined) out.add(Issue(p, "onclick/onchange mein '$fnName' function kahin defined nahi (button kaam nahi karega)"))
            }
            Regex("<button\\b([^>]*)>", RegexOption.IGNORE_CASE).findAll(t).forEach { m ->
                val attrs = m.groupValues[1]
                val id = Regex("\\bid\\s*=\\s*[\"']([\\w-]+)[\"']").find(attrs)?.groupValues?.get(1)
                if (id != null && !attrs.contains("onclick", true) && !attrs.contains("type=\"submit\"", true) &&
                    !Regex("[\"'`#]$id\\b").containsMatchIn(jsAll))
                    out.add(Issue(p, "button#$id ka koi JS handler nahi mila (dead button): addEventListener lagao"))
            }
        }
        for ((p, t) in files) {
            if (!p.endsWith(".js", true)) continue
            val missing = LinkedHashSet<String>()
            Regex("getElementById\\(\\s*[\"']([\\w-]+)[\"']\\s*\\)").findAll(t).forEach { if (it.groupValues[1] !in ids) missing.add(it.groupValues[1]) }
            Regex("querySelector\\(\\s*[\"']#([\\w-]+)[\"']\\s*\\)").findAll(t).forEach { if (it.groupValues[1] !in ids) missing.add(it.groupValues[1]) }
            if (missing.isNotEmpty()) out.add(Issue(p, "ye element ids kisi HTML mein nahi: " + missing.take(8).joinToString(", ") + " (HTML mein id lagao ya JS mein naam sahi karo)"))
            if (!nodeOk && braceBalance(t) != 0) out.add(Issue(p, "{ } barabar nahi: file adhoori ya syntax ghalat"))
        }
        for ((p, t) in files) if (p.endsWith(".css", true) && t.count { it == '{' } != t.count { it == '}' }) out.add(Issue(p, "CSS ke { } barabar nahi"))
        return out
    }

    // ---------------- Termux ----------------
    internal fun termuxOk(ctx: Context) = Store.b("termuxon", true) && !Privacy.locked() && Termux.installed(ctx) && Termux.permitted(ctx)

    private fun syncToTermux(ctx: Context, n: String, files: Collection<String>): String {
        var err = ""
        for (p in files) {
            val f = File(root(ctx, n), p)
            if (!f.isFile) continue
            val r = Termux.putFile(ctx, "/data/data/com.termux/files/home/sara_projects/$n/$p", f.readBytes())
            if (r.isNotEmpty()) { err = r; break }
        }
        return err
    }

    private data class NodeRes(val available: Boolean, val issues: List<Issue>)

    private fun nodeCheck(ctx: Context, n: String, jsFiles: List<String>): NodeRes {
        if (jsFiles.isEmpty()) return NodeRes(true, emptyList())
        val cmd = "cd ~/sara_projects/$n && (command -v node >/dev/null 2>&1 || { echo NONODE; exit 0; }); " +
            "for f in " + jsFiles.joinToString(" ") { "'$it'" } + "; do node --check \"\$f\" 2>&1 | head -6 | sed \"s|^|\$f :: |\"; done; echo CHECKDONE"
        val r = Termux.run(ctx, cmd)
        if (r.contains("NONODE") || !r.contains("CHECKDONE")) return NodeRes(false, emptyList())
        val issues = ArrayList<Issue>()
        val byFile = LinkedHashMap<String, StringBuilder>()
        for (line in r.lines()) {
            val i = line.indexOf(" :: ")
            if (i < 0) continue
            byFile.getOrPut(line.substring(0, i).trim()) { StringBuilder() }.append(line.substring(i + 4)).append(' ')
        }
        for ((p, m) in byFile) if (m.contains("Error", true)) issues.add(Issue(p, "JS syntax error (node --check): " + m.toString().take(300)))
        return NodeRes(true, issues)
    }

    // ---------------- code generation ----------------
    /** Kisi file mein maujooda "naam" (function / id / css class): edit ke baad inka gum hona = purana kaam toot gaya */
    private fun nameSet(path: String, t: String): Set<String> {
        val ext = path.substringAfterLast('.', "").lowercase()
        val out = LinkedHashSet<String>()
        when (ext) {
            "js" -> Regex("(?:function\\s+([A-Za-z_$][\\w$]*)|(?:const|let|var)\\s+([A-Za-z_$][\\w$]*)\\s*=\\s*(?:async\\s*)?(?:\\(|function|[A-Za-z_$][\\w$]*\\s*=>)|window\\.([A-Za-z_$][\\w$]*)\\s*=)")
                .findAll(t).forEach { out.add(it.groupValues[1].ifEmpty { it.groupValues[2].ifEmpty { it.groupValues[3] } }) }
            "html" -> Regex("id\\s*=\\s*[\"']([\\w-]+)[\"']").findAll(t).forEach { out.add(it.groupValues[1]) }
            "css" -> Regex("(?:^|[\\s,}])\\.([A-Za-z][\\w-]*)").findAll(t).forEach { out.add(it.groupValues[1]) }
        }
        out.remove("")
        return out
    }

    private fun missingNames(path: String, old: String, new: String): List<String> {
        val a = nameSet(path, old); if (a.isEmpty()) return emptyList()
        val b = nameSet(path, new)
        return a.filter { it !in b }
    }

    private fun genFile(st: State, path: String, purpose: String, ctxText: String, current: String?, issues: String, role: String = "code", avoid: String = ""): String? {
        val sb = StringBuilder(ctxText)
        if (current != null) sb.append("\nCURRENT CONTENT OF $path:\n").append(current.take(120_000)).append('\n')
        if (issues.isNotEmpty()) sb.append("\nPROBLEMS TO FIX / CHANGE REQUEST FOR THIS FILE:\n").append(issues).append('\n')
        sb.append("\nNOW WRITE THE COMPLETE FILE: $path\nPurpose: $purpose\nOutput ONLY the full file content (raw ").append(path.substringAfterLast('.'))
            .append("), starting from the first line to the very last line. Do not stop early.")
        var text = ask(CODER, sb.toString(), 40000, role = role, avoid = avoid)?.let { strip(it) } ?: return null
        var tries = 0
        while (!looksComplete(path, text) && tries < 2 && !stopped(st)) {
            tries++
            say(st, "$path adhoori mili, aage likh rahi hoon...")
            val more = ask(CODER, "The file $path was cut off. Here is its ending:\n" + text.takeLast(3500) +
                "\nContinue EXACTLY from the last character and output ONLY the remaining text (no repetition, no fences).", 40000, role = role)?.let { it.trim('\n') } ?: break
            text = text.trimEnd() + "\n" + strip(more)
        }
        // edit mein purani cheezein na mitne dena (function / id / class)
        if (current != null) {
            val lim = maxOf(3, nameSet(path, current).size * 15 / 100)
            var miss = missingNames(path, current, text)
            if (miss.size > lim) {
                say(st, "$path mein ${miss.size} purani cheezein gum ho gayin, dobara likh rahi hoon...")
                val again = ask(CODER, sb.toString() + "\nYOUR PREVIOUS ANSWER DELETED THESE EXISTING NAMES: ${miss.take(30).joinToString()}. " +
                    "Keep every one of them with the same name and behaviour (add the new work, do not remove old work). Output the complete file again.", 40000, role = role)?.let { strip(it) }
                if (again != null && looksComplete(path, again)) { text = again; miss = missingNames(path, current, text) }
                if (miss.size > lim) { say(st, "$path badli nahi: purana kaam toot raha tha"); return null }
            }
        }
        return text
    }

    internal fun styleText(sp: JSONObject): String {
        val s = sp.optJSONObject("style") ?: return sp.optString("style")
        val sb = StringBuilder()
        sb.append("mood: ").append(s.optString("mood")).append('\n')
        val pal = s.optJSONObject("palette")
        if (pal != null) { sb.append("palette: "); for (k in pal.keys()) sb.append(k).append('=').append(pal.optString(k)).append("  "); sb.append('\n') }
        sb.append("fonts: ").append(s.optString("fonts")).append("\nradius/shadow: ").append(s.optString("radius"))
            .append("\nlayout: ").append(s.optString("layout")).append("\nsignature look: ").append(s.optString("signature"))
        return sb.toString()
    }

    internal fun featuresText(sp: JSONObject): String {
        val a = sp.optJSONArray("features") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i)
            if (o == null) { sb.append("- ").append(a.optString(i)).append('\n'); continue }
            sb.append("- ").append(o.optString("name")).append(": ").append(o.optString("why"))
            if (o.optString("flow").isNotBlank()) sb.append(" | flow: ").append(o.optString("flow"))
            if (o.optString("done_when").isNotBlank()) sb.append(" | DONE WHEN: ").append(o.optString("done_when"))
            sb.append('\n')
        }
        return sb.toString()
    }

    private fun entitiesText(sp: JSONObject): String {
        val a = sp.optJSONArray("entities") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            sb.append("- ").append(o.optString("name")).append(": ")
            val f = o.optJSONArray("fields")
            if (f != null) sb.append((0 until f.length()).joinToString(", ") { k -> f.optJSONObject(k)?.let { it.optString("name") + ":" + it.optString("type") } ?: f.optString(k) })
            sb.append('\n')
        }
        return sb.toString()
    }

    private fun contextFor(goal: String, title: String, style: String, features: String, notes: String, contract: String,
                           plan: List<Pair<String, String>>, written: Map<String, String>): String {
        val sb = StringBuilder()
        sb.append("PROJECT: $title\nUSER GOAL: $goal\nDESIGN SYSTEM (follow it, this is the identity of the product):\n$style\nFEATURES (build ONLY these, each fully working):\n$features\n")
        if (notes.isNotBlank()) sb.append("\nRESEARCH NOTES (from web search):\n").append(notes.take(6000)).append('\n')
        sb.append("\nSHARED CONTRACT (follow exactly):\n").append(contract.take(11000)).append('\n')
        sb.append("\nALL PROJECT FILES:\n").append(plan.joinToString("\n") { "- ${it.first}: ${it.second}" }).append('\n')
        if (written.isNotEmpty()) sb.append("\nALREADY WRITTEN (names you may rely on):\n").append(written.entries.joinToString("\n") { "- ${it.key}: ${summary(it.key, it.value)}" }).append('\n')
        return sb.toString()
    }

    // ---------------- frontend <-> backend milan ----------------
    private fun clientApiPaths(files: Map<String, String>): Set<String> {
        val out = LinkedHashSet<String>()
        for ((p, t) in files) {
            if (p == "server.js" || !(p.endsWith(".js") || p.endsWith(".html"))) continue
            Regex("[\"'`](/api/[A-Za-z0-9_\\-/]+)").findAll(t).forEach { out.add(it.groupValues[1].trimEnd('/')) }
        }
        return out
    }

    private fun apiIssues(files: Map<String, String>): List<Issue> {
        val server = files["server.js"] ?: return emptyList()
        val out = ArrayList<Issue>()
        val generic = Regex("startsWith\\(\\s*[\"']/api/[\"']\\s*\\)|split\\(\\s*[\"']/[\"']\\s*\\)|\\^/api/|/api/\\(").containsMatchIn(server)
        val missing = ArrayList<String>()
        for (c in clientApiPaths(files)) {
            if (c == "/api" || c == "/api/ping") continue
            val base = c.split('/').take(3).joinToString("/")          // /api/<name>
            if (!server.contains(c) && !server.contains(base) && !generic) missing.add(c)
        }
        if (missing.isNotEmpty()) out.add(Issue("server.js", "frontend ye API routes bulata hai par server.js mein nahi: " + missing.take(8).joinToString(", ") + " (har route banao, response JSON ho)"))
        if (!server.contains("/api/ping")) out.add(Issue("server.js", "/api/ping route nahi (frontend isi se backend ka pata lagata hai): GET /api/ping -> {\"ok\":true}"))
        if (!server.contains("listen")) out.add(Issue("server.js", "server.listen(...) nahi mila"))
        return out
    }

    // ---------------- reviewer (alag model, asli galtiyan) ----------------
    private val REVIEWER = """You are a strict senior QA engineer and code reviewer. Find REAL, concrete defects that would make the product fail for a user. Never give style opinions.
Check: buttons/links/forms with no working handler; functions called but never defined; element ids used in JS that do not exist in HTML (or the reverse); a listed FEATURE that is missing or only half built (UI exists but no logic, or logic but no UI, or data not saved/shown); forms that do not validate or save; broken navigation between pages; JS runtime errors (undefined variables, wrong API use, using something before it exists); frontend calling a backend route that server.js does not implement; unreadable colour contrast; layout that overflows on a 360px wide phone; missing empty/loading/error states.
Files are shown truncated for length: NEVER report truncation. Report at most 8 defects, most severe first. If the work is fine return an empty list. Output JSON only."""

    private fun review(st: State, title: String, features: String, files: Map<String, String>, focus: String, avoid: String): List<Issue> {
        val sb = StringBuilder()
        var total = 0
        for ((p, t) in files) {
            if (total > 90_000) break
            val cut = t.take(9500)
            sb.append("=== $p ===\n").append(cut).append('\n'); total += cut.length
        }
        val r = ask(REVIEWER, "PROJECT: $title\nFEATURES (each must work end to end):\n$features\n" +
            (if (focus.isNotBlank()) "FOCUS (this change request must be FULLY implemented and wired): $focus\n" else "") +
            "FILES:\n$sb\n\nReturn JSON {\"defects\":[{\"path\":\"existing file path\",\"problem\":\"exact problem and exact fix\"}]}", 3500, json = true, role = "review", avoid = avoid)
        val j = jsonOf(r) ?: return emptyList()
        val a = j.optJSONArray("defects") ?: return emptyList()
        val out = ArrayList<Issue>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val p = o.optString("path"); val pr = o.optString("problem")
            if (files.containsKey(p) && pr.isNotBlank()) out.add(Issue(p, "REVIEW: " + pr.take(400)))
        }
        return out.take(8)
    }

    // ---------------- flows ----------------
    private val ANALYST = """You are a principal product designer and software architect. You analyse a request deeply and design a product that is SIMPLE TO USE, COMPLETE and BEAUTIFUL.
Principles:
- Understand the real purpose and the real user first. Choose only the features this product truly needs (max 8). Every feature must be a complete flow: screen -> action -> logic -> saved data -> visible feedback. Never pile up unrelated features; fewer polished features beat many half-working ones.
- Design a distinctive visual identity (not a generic template): mood, a real colour palette with hex values, font stack, radius, layout pattern, one signature visual idea.
- Think in order: 1) data (entities and fields) 2) screens/pages and their purpose 3) features and their acceptance 4) backend/API only if data must be shared or protected 5) admin side if the business needs it.
Output JSON only."""

    private fun analyseGoal(goal: String): JSONObject? {
        val raw = ask(ANALYST,
            "Analyse and plan a COMPLETE multi-page website / web app. A real, finished product, not a demo.\nREQUEST: $goal\n" +
                "Return JSON: {\"title\":str, \"name\":\"short-slug\", \"summary\":str, \"audience\":str, " +
                "\"style\":{\"mood\":str,\"palette\":{\"bg\":\"#hex\",\"surface\":\"#hex\",\"text\":\"#hex\",\"muted\":\"#hex\",\"primary\":\"#hex\",\"accent\":\"#hex\",\"danger\":\"#hex\"},\"fonts\":str,\"radius\":str,\"layout\":str,\"signature\":str}, " +
                "\"features\":[{\"name\":str,\"why\":str,\"flow\":\"screen -> action -> logic -> data -> feedback\",\"done_when\":\"observable acceptance\"}], " +
                "\"entities\":[{\"name\":\"plural_lowercase\",\"fields\":[{\"name\":str,\"type\":\"string|number|bool|date|text\"}]}], " +
                "\"backend\":bool (true only if shared/saved server data or secrets are clearly needed), \"admin\":bool, \"admin_hint\":\"default admin login if any\", " +
                "\"ai_features\":bool (true only if the site needs AI text/chat generation; the backend will call OpenRouter), " +
                "\"research\":[\"0-3 APIs/techniques you are unsure about and must look up\"], " +
                "\"files\":[{\"path\":\"index.html\",\"purpose\":str}]}\n" +
                "FILE RULES: paths like index.html, about.html, admin.html, css/style.css, js/store.js, js/ui.js, js/<feature>.js, js/admin.js (letters, digits, - _ . / only; types html css js json svg). " +
                "8 to 16 files. Always: index.html, ONE shared css/style.css (design tokens + components), js/store.js (single data layer: localStorage with seed data, and if a backend exists it first tries fetch('/api/ping') then uses /api/<entity>), js/ui.js (toast, modal, helpers). " +
                "One JS file per feature or page, small and single-purpose. If admin / dashboard / orders / users / products / inventory is implied include admin.html + js/admin.js with a login gate, stats, full add/edit/delete tables, search. Every page links to the others.",
            9000, json = true, role = "plan")
        return jsonOf(raw)
    }

    private fun createFlow(ctx: Context, st: State, backendWanted: Boolean) {
        // 1) SAMAJH (analysis)
        st.phase = "analyze"; say(st, "Pehle poori baat samajh rahi hoon (users, features, data, design)...")
        val plan = analyseGoal(st.goal)
        if (plan == null) { finish(ctx, st, "failed", "plan nahi ban saka: ${Llm.lastError}"); return }
        val title = plan.optString("title", "Project").ifBlank { "Project" }
        val slug = Sites.clean(if (st.name != "project") st.name else plan.optString("name", title))
        var name = slug
        var k = 2
        while (File(Sites.dir(ctx), name).exists()) { name = "$slug-$k"; k++ }
        val st2 = State(name, st.goal); cur = st2
        synchronized(st.log) { synchronized(st2.log) { st2.log.addAll(st.log) } }
        val styleT = styleText(plan)
        val features = featuresText(plan)
        val backend = plan.optBoolean("backend", false) || backendWanted
        val aiSite = plan.optBoolean("ai_features", false)
        val files = ArrayList<Pair<String, String>>()
        val fl = plan.optJSONArray("files") ?: JSONArray()
        for (i in 0 until fl.length()) {
            val o = fl.optJSONObject(i) ?: continue
            val p = safePath(o.optString("path")) ?: continue
            if (p == "server.js") continue
            if (files.none { it.first == p } && files.size < 16) files.add(Pair(p, o.optString("purpose", p)))
        }
        if (files.none { it.first == "index.html" }) files.add(0, Pair("index.html", "main page"))
        if (files.none { it.first == "css/style.css" }) files.add(Pair("css/style.css", "design system: CSS variables from the palette, base styles, components (buttons, cards, forms, tables, modal, toast, nav, badges), responsive grid"))
        if (files.none { it.first == "js/store.js" }) files.add(Pair("js/store.js", "single data layer with seed data"))
        if (files.none { it.first == "js/ui.js" }) files.add(Pair("js/ui.js", "toast, modal, confirm dialog, helpers shared by all pages"))
        if (backend) files.add(Pair("server.js", "Node.js backend written AFTER the frontend: serves this folder as static files (never dotfiles) and exactly the /api routes the frontend uses; JSON validation and errors; data.json persistence"))
        // css -> shared js -> feature js -> html -> server
        val order = { p: String -> when {
            p.endsWith(".css") -> 0
            p == "js/store.js" || p == "js/ui.js" -> 1
            p.endsWith(".js") && p != "server.js" -> 2
            p.endsWith(".html") -> 3
            p == "server.js" -> 5
            else -> 4 } }
        val sorted = files.sortedBy { order(it.first) }
        say(st2, "Samajh liya: ${sorted.size} files, ${(plan.optJSONArray("features")?.length() ?: 0)} asli features. ${plan.optString("summary").take(110)}")
        if (stopped(st2)) { finish(ctx, st2, "stopped", "user ne roka"); return }

        // 2) RESEARCH
        st2.phase = "research"
        val topics = plan.optJSONArray("research") ?: JSONArray()
        val notes = StringBuilder()
        for (i in 0 until minOf(3, topics.length())) {
            if (stopped(st2)) { finish(ctx, st2, "stopped", "user ne roka"); return }
            val tpc = topics.optString(i)
            if (tpc.isBlank()) continue
            say(st2, "Research: ${tpc.take(60)}")
            val r = ask("You are a research assistant for a web developer. Use web search for up-to-date facts.",
                "For building: ${st.goal}\nResearch this and give concrete implementation facts (APIs, data shapes, best practice, pitfalls, example snippets) in under 400 words: $tpc", 3000, search = true, role = "fast")
            if (r != null) notes.append("## $tpc\n").append(r.take(2500)).append("\n\n")
        }

        // 3) CONTRACT (data -> screens -> API)
        st2.phase = "contract"; say(st2, "Shared contract bana rahi hoon (data, ids, functions, API)...")
        val contract = ask("You are a lead engineer defining a precise technical contract so several people can write different files that fit together. Plain text, no code fences.",
            "PROJECT: $title\nGOAL: ${st.goal}\nDESIGN SYSTEM:\n$styleT\nFEATURES:\n$features\nDATA ENTITIES:\n${entitiesText(plan)}\nNOTES:\n${notes.toString().take(3000)}\nFILES:\n" +
                sorted.joinToString("\n") { "- ${it.first}: ${it.second}" } +
                "\n\nWrite the CONTRACT (max 1300 words): 1) CSS variables (names + values from the palette) and shared class names (btn, btn-primary, card, modal, table, toast, nav, badge, input ...). " +
                "2) js/store.js public API: exact function names + parameters + return values, localStorage keys, schema per entity with 3 realistic seed records each" +
                (if (backend) ", plus the BACKEND: a route table 'METHOD /api/path -> request JSON -> response JSON' for every entity (list, get, create, update, delete), GET /api/ping -> {ok:true}, auth for admin routes (token header) and error format {error:str}; the frontend uses the backend only via js/store.js: try fetch('/api/ping') then REST, else localStorage" else "") + ". " +
                "3) js/ui.js public API (toast, openModal, closeModal, confirmDialog, formatters). 4) shared header/nav/footer markup and the exact element ids used across pages. 5) page-to-page links. " +
                "6) admin auth (simple gate, state default credentials) and admin sections with ids. 7) per page: which scripts load, in which order, and what runs on DOMContentLoaded. 8) for EACH feature: which file owns its UI, which its logic, which its data.", 6000, role = "plan")
        if (contract == null) { finish(ctx, st2, "failed", "contract nahi ban saka: ${Llm.lastError}"); return }
        val meta = JSONObject().put("goal", st.goal).put("title", title).put("style", styleT).put("features", features)
            .put("contract", contract).put("notes", notes.toString().take(6000)).put("backend", backend).put("ai", aiSite)
            .put("spec", plan).put("admin_hint", plan.optString("admin_hint")).put("files", JSONArray(sorted.map { JSONObject().put("path", it.first).put("purpose", it.second) }))
        saveMeta(ctx, name, meta)
        Memory.journal("kaam", "project plan: $title ($name): ${sorted.size} files, backend=$backend")

        // 4) FRONTEND pehle, BACKEND baad mein
        st2.phase = "code"
        val written = LinkedHashMap<String, String>()
        var coder = ""
        for ((i, f) in sorted.withIndex()) {
            if (stopped(st2)) { finish(ctx, st2, "stopped", "user ne roka (${written.size} files ban chuki thin)"); return }
            val isServer = f.first == "server.js"
            if (isServer) st2.phase = "backend"
            say(st2, (if (isServer) "Backend likh rahi hoon: " else "Frontend (${i + 1}/${sorted.size}): ") + f.first)
            var c = contextFor(st.goal, title, styleT, features, notes.toString(), contract, sorted, written)
            if (isServer) {
                val calls = written.entries.filter { it.key.endsWith(".js") || it.key.endsWith(".html") }.flatMap { e ->
                    e.value.lines().filter { it.contains("/api/") }.map { "${e.key}: ${it.trim().take(180)}" } }.take(60)
                c += "\nDATA ENTITIES:\n${entitiesText(plan)}\nTHE FRONTEND'S REAL API CALLS (implement every one exactly, plus the full CRUD for each entity):\n${calls.joinToString("\n")}\n" +
                    "FRONTEND DATA LAYER js/store.js (your server must satisfy it):\n${(written["js/store.js"] ?: "").take(14000)}\n" +
                    "Rules: only Node built-in modules; static files from this folder but NEVER serve dotfiles, server.js, data.json or .env; read .env manually (KEY=VALUE lines) into process.env; CORS headers; JSON body limit 1MB; validate input; atomic data.json writes; seed data on first run; GET /api/ping -> {\"ok\":true}; " +
                    "admin routes check header 'x-admin-token'; port process.env.PORT or $BACKEND_PORT" +
                    (if (aiSite) "; POST /api/ai {messages:[{role,content}]} proxies to https://openrouter.ai/api/v1/chat/completions with process.env.OPENROUTER_API_KEY and model process.env.OPENROUTER_MODEL (never send the key to the browser; reply {text})" else "") + "."
            }
            val text = genFile(st2, f.first, f.second, c, null, "")
            if (text == null) { say(st2, "${f.first} nahi ban saki (${Llm.lastError}), dobara try...") ; Thread.sleep(3000) }
            val t2 = text ?: genFile(st2, f.first, f.second, c, null, "")
            if (t2 == null) { finish(ctx, st2, "failed", "${f.first} nahi ban saki: ${Llm.lastError}. ${written.size} files ban chuki hain (Meri Websites mein)."); return }
            if (f.first.endsWith(".js") || f.first.endsWith(".css") || f.first.endsWith(".html")) coder = Router.last
            writeFile(ctx, name, f.first, t2)
            written[f.first] = t2
        }

        verifyAndPublish(ctx, st2, name, title, st.goal, styleT, features, notes.toString(), contract, sorted, written, backend, plan.optString("admin_hint"), plan, coder, "")
    }

    private fun improveFlow(ctx: Context, st: State, request: String) {
        val name = st.name
        val meta = loadMeta(ctx, name)
        val files = readAll(ctx, name)
        if (files.isEmpty()) { finish(ctx, st, "failed", "project ki files nahi mili"); return }
        val title = meta.optString("title", name)
        val goal = meta.optString("goal", "website $name")
        val style = meta.optString("style")
        var features = meta.optString("features")
        var contract = meta.optString("contract").ifBlank { "(Contract nahi mila: maujooda code se ids/functions/classes dekho aur unhe mat tordo.)" }
        val backend = meta.optBoolean("backend", false)
        val plan = ArrayList<Pair<String, String>>()
        for (p in files.keys) plan.add(Pair(p, p))
        backup(ctx, name)
        var coder = ""
        if (request.isNotBlank()) {
            st.phase = "analyze"; say(st, "Badlav samajh rahi hoon: ${request.take(80)}")
            var notes = ""
            val need = ask("You are a senior engineer. Reply with a short plain text.", "Does implementing this change need facts about an API/library/technique you may not know? Request: $request\nAnswer with ONE short search topic, or the single word NONE.", 200, role = "fast")
            if (need != null && !need.trim().equals("NONE", true) && need.length < 160) {
                say(st, "Research: ${need.trim().take(60)}")
                notes = ask("You are a research assistant for a web developer. Use web search.", "Concrete implementation facts in under 350 words for: ${need.trim()} (context: $request)", 2500, search = true, role = "fast")?.take(2500) ?: ""
            }
            val sumList = files.entries.joinToString("\n") { "- ${it.key} (${it.value.length} chars): ${summary(it.key, it.value)}" }
            val sel = jsonOf(ask("You are a senior engineer who edits existing products without breaking them. Output JSON only.",
                "PROJECT: $title\nDESIGN SYSTEM:\n${style.take(1500)}\nFEATURES SO FAR:\n${features.take(2500)}\nCONTRACT:\n${contract.take(6500)}\nFILES:\n$sumList\n\nCHANGE REQUEST: $request\n" +
                    "First UNDERSTAND the request: what exactly should the user see and be able to do afterwards? Then decide the smallest set of files that must change so the new behaviour works END TO END (HTML element + CSS + JS handler + stored data" +
                    (if (backend) " + the server.js route + js/store.js call" else "") + "). If the request is about look/design: change css/style.css variables and components first; touch HTML only for structure. " +
                    "Return JSON {\"understanding\":str, \"feature\":{\"name\":str,\"why\":str,\"flow\":str,\"done_when\":str}, \"edit\":[existing file paths that must change], \"new\":[{\"path\":str,\"purpose\":str}], \"contract_update\":\"short text of new/changed ids, functions, storage keys, routes that other files must know\"}. Include every file that needs a matching change.", 3500, json = true, role = "plan"))
            if (sel == null) { finish(ctx, st, "failed", "badlav ka plan nahi ban saka: ${Llm.lastError}"); return }
            say(st, "Samjha: ${sel.optString("understanding").take(130)}")
            val upd = sel.optString("contract_update")
            if (upd.isNotBlank()) { contract += "\nCHANGE: $upd"; meta.put("contract", contract) }
            val fo = sel.optJSONObject("feature")
            if (fo != null && fo.optString("name").isNotBlank()) {
                features += "- ${fo.optString("name")}: ${fo.optString("why")} | flow: ${fo.optString("flow")} | DONE WHEN: ${fo.optString("done_when")}\n"
                meta.put("features", features)
            }
            saveMeta(ctx, name, meta)
            val edits = ArrayList<Triple<String, String, Boolean>>()
            val ea = sel.optJSONArray("edit") ?: JSONArray()
            for (i in 0 until ea.length()) { val p = ea.optString(i); if (files.containsKey(p)) edits.add(Triple(p, "apply this change: $request", true)) }
            val na = sel.optJSONArray("new") ?: JSONArray()
            for (i in 0 until na.length()) { val o = na.optJSONObject(i) ?: continue; val p = safePath(o.optString("path")) ?: continue; if (!files.containsKey(p)) { edits.add(Triple(p, o.optString("purpose", p), false)); plan.add(Pair(p, o.optString("purpose", p))) } }
            if (edits.isEmpty()) { finish(ctx, st, "failed", "koi file badalne ke liye nahi chuni gayi. Request aur saaf likho."); return }
            // css pehle, phir js, phir html, server aakhir mein
            val ord = { p: String -> when { p.endsWith(".css") -> 0; p.endsWith(".js") && p != "server.js" -> 1; p.endsWith(".html") -> 2; else -> 3 } }
            val ordered = edits.sortedBy { ord(it.first) }
            st.phase = "code"
            var changedAny = false
            for ((i, e) in ordered.withIndex()) {
                if (stopped(st)) { finish(ctx, st, "stopped", "user ne roka"); return }
                say(st, "Badal rahi hoon (${i + 1}/${ordered.size}): ${e.first}")
                val c = contextFor(goal, title, style, features, notes, contract, plan, files.filterKeys { it != e.first })
                val extra = "CHANGE REQUEST FROM USER: $request\nWhat to achieve: ${sel.optString("understanding")}\nKeep EVERYTHING that already works (all existing functions, ids and classes stay). Add the new behaviour completely and wire it (markup, style, handler, data). Output the WHOLE file."
                val text = genFile(st, e.first, e.second, c + "\n" + extra, if (e.third) files[e.first] else null, "")
                if (text == null) { say(st, "${e.first} nahi badli (${Llm.lastError})"); continue }
                coder = Router.last
                writeFile(ctx, name, e.first, text)
                files[e.first] = text; changedAny = true
            }
            if (!changedAny) { finish(ctx, st, "failed", "koi file badli nahi (${Llm.lastError}). Request aur saaf likho."); return }
            val sorted = files.keys.map { Pair(it, it) }
            verifyAndPublish(ctx, st, name, title, goal, style, features, "", contract, sorted, files, backend, meta.optString("admin_hint"), meta.optJSONObject("spec") ?: JSONObject(), coder, request)
            return
        }
        val sorted = files.keys.map { Pair(it, it) }
        verifyAndPublish(ctx, st, name, title, goal, style, features, "", contract, sorted, files, backend, meta.optString("admin_hint"), meta.optJSONObject("spec") ?: JSONObject(), coder, "")
    }

    private fun fixGroups(ctx: Context, st: State, name: String, issues: List<Issue>, goal: String, title: String, style: String, features: String,
                          notes: String, contract: String, sorted: List<Pair<String, String>>, files: LinkedHashMap<String, String>, dirty: MutableSet<String>, avoid: String): Boolean {
        var any = false
        val byFile = issues.groupBy { it.path }.entries.take(5)
        for (e in byFile) {
            if (stopped(st)) return any
            say(st, "Theek kar rahi hoon: ${e.key}")
            val cur = files[e.key] ?: continue
            val c = contextFor(goal, title, style, features, notes, contract, sorted, files.filterKeys { it != e.key })
            val fixed = genFile(st, e.key, sorted.firstOrNull { it.first == e.key }?.second ?: e.key, c, cur,
                e.value.joinToString("\n") { "- " + it.text }, "code", avoid) ?: continue
            if (fixed.length < cur.length / 3) continue      // jawab bahut chhota: kharab, purani rakho
            writeFile(ctx, name, e.key, fixed)
            files[e.key] = fixed; dirty.add(e.key); any = true
        }
        return any
    }

    private fun verifyAndPublish(ctx: Context, st: State, name: String, title: String, goal: String, style: String, features: String,
                                 notes: String, contract: String, sorted: List<Pair<String, String>>, files: LinkedHashMap<String, String>,
                                 backend: Boolean, adminHint: String, spec: JSONObject, coder: String, focus: String) {
        // 5) CHECK + FIX (static, node, frontend<->backend milan)
        val useTermux = termuxOk(ctx)
        var nodeOk = false
        var remaining: List<Issue> = emptyList()
        val dirty = LinkedHashSet<String>(files.keys)
        for (round in 1..3) {
            if (stopped(st)) { finish(ctx, st, "stopped", "user ne roka"); return }
            st.phase = "check"; say(st, "Galtiyan check kar rahi hoon (round $round)...")
            var termuxErr = ""
            var nodeIssues: List<Issue> = emptyList()
            if (useTermux) {
                termuxErr = syncToTermux(ctx, name, dirty)
                if (termuxErr.isEmpty()) {
                    dirty.clear()
                    val nr = nodeCheck(ctx, name, files.keys.filter { it.endsWith(".js") })
                    nodeOk = nr.available; nodeIssues = nr.issues
                } else say(st, "Termux copy mein masla: ${termuxErr.take(80)}")
            }
            val issues = staticCheck(files, nodeOk) + nodeIssues + apiIssues(files)
            remaining = issues
            if (issues.isEmpty()) { say(st, "Static/syntax/API check saaf."); break }
            say(st, "${issues.size} masle mile")
            if (round == 3) break
            st.phase = "fix"
            fixGroups(ctx, st, name, issues, goal, title, style, features, notes, contract, sorted, files, dirty, "")
        }

        // 5b) REVIEW (alag model): features sach mein poore chalte hain?
        if (!stopped(st) && Store.b("buildreview", true)) {
            st.phase = "review"; say(st, "Doosra AI model poora kaam parakh raha hai (har feature end-to-end)...")
            val defects = try { review(st, title, features, files, focus, coder) } catch (e: Exception) { emptyList() }
            if (defects.isNotEmpty()) {
                say(st, "Reviewer ne ${defects.size} asli kamiyan pakdin, theek kar rahi hoon")
                st.phase = "fix"
                val ok = fixGroups(ctx, st, name, defects, goal, title, style, features, notes, contract, sorted, files, dirty, Router.last)
                if (ok) {
                    val again = staticCheck(files, nodeOk) + apiIssues(files)
                    if (again.isNotEmpty()) { say(st, "Review ke baad ${again.size} chhote masle, theek kar rahi hoon"); fixGroups(ctx, st, name, again, goal, title, style, features, notes, contract, sorted, files, dirty, "") }
                    remaining = staticCheck(files, nodeOk) + apiIssues(files)
                }
            } else say(st, "Reviewer ko koi asli kami nahi mili.")
        }

        // 6) PUBLISH
        st.phase = "publish"; say(st, "Publish kar rahi hoon...")
        val sb = StringBuilder()
        try { Sites.makePwa(ctx, name, title) } catch (e: Exception) { }
        val port = Sites.ensureServer(ctx)
        var openUrl: String
        if (port > 0) openUrl = Sites.url(name) else openUrl = ""
        if (useTermux) {
            val sync = syncToTermux(ctx, name, files.keys)
            sb.append(if (sync.isEmpty()) "Termux mein: ~/sara_projects/$name\n" else "Termux copy adhoori: ${sync.take(80)}\n")
            if (backend && sync.isEmpty()) {
                // AI wali site: OpenRouter key sirf server ki .env mein (browser mein kabhi nahi)
                if (meta2ai(ctx, name)) {
                    val ork = Store.s("or_key").trim()
                    if (ork.isNotBlank()) Termux.putFile(ctx, "/data/data/com.termux/files/home/sara_projects/$name/.env",
                        ("OPENROUTER_API_KEY=$ork\nOPENROUTER_MODEL=${Store.s("or_model", "openai/gpt-4o-mini")}\n").toByteArray())
                }
                val start = "cd ~/sara_projects/$name && (command -v node >/dev/null 2>&1 || { echo NONODE; exit 0; }); pkill -f 'node server.js' 2>/dev/null; (nohup node server.js > server.log 2>&1 &); sleep 2; (curl -s localhost:$BACKEND_PORT/api/ping || echo NOPING) | head -c 120"
                var r = Termux.run(ctx, start)
                if (r.contains("NONODE")) sb.append("Backend chalane ke liye Termux mein ye chalao: pkg install -y nodejs   phir: cd ~/sara_projects/$name && node server.js  (tab tak site localStorage se chalti hai)\n")
                else {
                    // smoke test: har collection par seedha request
                    val ents = (0 until (spec.optJSONArray("entities")?.length() ?: 0)).mapNotNull { spec.optJSONArray("entities")?.optJSONObject(it)?.optString("name") }
                        .map { it.lowercase().replace(Regex("[^a-z0-9_-]"), "") }.filter { it.isNotEmpty() }
                    var bad = smokeBad(ctx, name, ents)
                    if (bad.isNotEmpty() && !stopped(st)) {
                        say(st, "Backend test mein masla: ${bad.take(3).joinToString()}, theek kar rahi hoon")
                        val log = Termux.run(ctx, "tail -n 12 ~/sara_projects/$name/server.log 2>/dev/null").take(900)
                        val cur = files["server.js"]
                        if (cur != null) {
                            val c = contextFor(goal, title, style, features, notes, contract, sorted, files.filterKeys { it != "server.js" })
                            val fx = genFile(st, "server.js", "Node backend", c, cur, "Smoke test failed for: ${bad.joinToString()}\nserver.log tail:\n$log\nFix so GET /api/ping and GET /api/<entity> return 2xx JSON.")
                            if (fx != null && fx.length >= cur.length / 3) {
                                writeFile(ctx, name, "server.js", fx); files["server.js"] = fx
                                syncToTermux(ctx, name, listOf("server.js"))
                                r = Termux.run(ctx, start)
                                bad = smokeBad(ctx, name, ents)
                            }
                        }
                    }
                    sb.append("Backend Termux mein chal raha hai: http://localhost:$BACKEND_PORT/ ($r)")
                    sb.append(if (bad.isEmpty()) " | API test paas\n" else " | API test mein abhi masla: ${bad.take(3).joinToString()}\n")
                    openUrl = "http://localhost:$BACKEND_PORT/"
                }
            }
        } else sb.append("(Termux ready nahi: files sirf SARA ke andar hain; Termux check/backend skip.)\n")
        if (openUrl.isNotEmpty()) {
            try {
                val i = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(openUrl)).setPackage("com.android.chrome").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val starter: Context = SaraAccessibilityService.inst ?: ctx     // background se activity kholne ke liye
                try { starter.startActivity(i) } catch (e: Exception) { starter.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(openUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            } catch (e: Exception) { }
            sb.append("Link: $openUrl\n")
        }
        if (files.containsKey("admin.html")) sb.append("Admin page: ${openUrl.trimEnd('/')}/admin.html" + (if (adminHint.isNotBlank()) " (login: $adminHint)" else "") + "\n")
        sb.append("Files (${files.size}): ").append(files.keys.joinToString(", ").take(300)).append('\n')
        sb.append("Models: ${Router.last}. App banane ke liye: build_apk(name='$name') ya create_app.\n")
        if (remaining.isNotEmpty()) sb.append("Baaqi masle (${remaining.size}): ").append(remaining.take(4).joinToString("; ") { "${it.path}: ${it.text.take(70)}" }).append(". improve_project se theek karwa sakte ho.\n")
        else sb.append("Static + API + review check saaf${if (nodeOk) " (Termux node ke saath)" else ""}.\n")
        meta2(ctx, name, files)
        finish(ctx, st, "done", sb.toString().trim())
    }

    private fun meta2ai(ctx: Context, name: String): Boolean = loadMeta(ctx, name).optBoolean("ai", false)

    private fun smokeBad(ctx: Context, name: String, ents: List<String>): List<String> {
        val cmd = StringBuilder("P=$BACKEND_PORT; echo PING:\$(curl -s -o /dev/null -w '%{http_code}' localhost:\$P/api/ping); ")
        for (e in ents.take(8)) cmd.append("echo ").append(e).append(":\$(curl -s -o /dev/null -w '%{http_code}' localhost:\$P/api/").append(e).append("); ")
        cmd.append("echo HOME:\$(curl -s -o /dev/null -w '%{http_code}' localhost:\$P/)")
        val out = Termux.run(ctx, cmd.toString())
        val bad = ArrayList<String>()
        for (line in out.lines()) {
            val i = line.indexOf(':')
            if (i <= 0) continue
            val code = line.substring(i + 1).trim().toIntOrNull() ?: continue
            val key = line.substring(0, i).trim()
            if (key != "PING" && key != "HOME" && key !in ents) continue
            if (code !in 200..299 && code != 401 && code != 403) bad.add("$key=$code")
        }
        if (out.isBlank()) bad.add("server jawab nahi deta")
        return bad
    }

    private fun meta2(ctx: Context, name: String, files: Map<String, String>) {
        val m = loadMeta(ctx, name)
        m.put("files", JSONArray(files.keys.map { JSONObject().put("path", it) })).put("updated", System.currentTimeMillis())
        saveMeta(ctx, name, m)
    }

    internal fun finish(ctx: Context, st: State, status: String, summary: String) {
        st.status = status; st.summary = summary; st.phase = status
        say(st, if (status == "done") "Poora hua" else "Ruka: ${summary.take(80)}")
        thread = null
        Work.add(if (status == "done") "file" else "act", "Project ${st.name} $status", summary)
        Memory.journal("kaam", "project $status: ${st.name}")
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("sara_task", "SARA tasks", NotificationManager.IMPORTANCE_HIGH))
            nm.notify(7002, Notification.Builder(ctx, "sara_task").setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(if (status == "done") "Project tayyar: ${st.name}" else "Project ruka: ${st.name}")
                .setContentText(summary.take(100)).setStyle(Notification.BigTextStyle().bigText(summary.take(700))).setAutoCancel(true).build())
        } catch (e: Exception) { }
        Brain.tell("[Project update] '${st.name}' $status. ${summary.take(600)} . User ko chhota sa batao (link, admin page, kya ban gaya, kya baaqi).")
        try { ctx.stopService(Intent(ctx, TaskService::class.java)) } catch (e: Exception) { }
    }
}
