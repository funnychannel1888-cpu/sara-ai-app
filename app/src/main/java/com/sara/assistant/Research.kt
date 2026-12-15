package com.sara.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Deep Research (peechhe backend mein): sawal ko kai zaviyon mein tor kar web par saath saath dhoondna (Gemini search grounding),
 * pehli talash ke baad kamiyan / tazaad pakad kar dobara dhoondna, phir sab milakar sources ke saath report.
 *   deep_research(topic, depth)  : background job, mukammal hone par SARA khud batati hai
 *   research_status / research_report
 *   search_web(query)            : foran (2-5 sec) sources ke saath jawab, browser kholay baghair
 * Muft Gemini quota istemal hota hai: 429 aaye to saaf likhti hai, paid par nahi jati.
 */
object Research {
    class Job(val topic: String, val depth: String) {
        @Volatile var phase = "shuru"
        @Volatile var done = false
        @Volatile var failed = false
        @Volatile var stop = false
        @Volatile var total = 0
        @Volatile var finished = 0
        @Volatile var report = ""
        @Volatile var path = ""
        @Volatile var note = ""
        val sources = LinkedHashMap<String, String>()
        /** Jo sub-sawal (kisi bhi koshish ke baad) fail hue: report mein saaf likhe jate hain. */
        val missed: MutableList<String> = java.util.Collections.synchronizedList(ArrayList<String>())
        val t0 = System.currentTimeMillis()
    }

    @Volatile private var cur: Job? = null
    @Volatile private var lastDone: Job? = null
    private val pool = Executors.newFixedThreadPool(3)
    private fun dir() = File(Store.dir(), "research").also { it.mkdirs() }

    /** Saaf wajah: kaun sa model, code, message (Llm/Router dono se), had 300 chars. */
    private fun errText(): String = (Llm.lastError.ifBlank { Router.lastError }).ifBlank { "wajah maloom nahi hui" }.take(300)

    private val GATHER = "You are a meticulous research analyst. Use web search. Give concrete facts: names, numbers, dates, definitions, how things work, causes and effects. " +
        "For every important claim name the source (site name and, if known, the URL). If sources disagree, say so. Prefer recent, authoritative and primary sources. No filler, no opinions without evidence. Under 450 words."

    // ---------------- foran search ----------------
    fun quick(q: String): String {
        if (q.isBlank()) return "search ke liye sawal do"
        Llm.sources.set(emptyList())
        val r = Router.ask("fast", "You answer factual questions using web search. Be accurate and concise (under 220 words), include the key numbers/dates, and mention which sites the facts come from. If sources disagree or the info is uncertain, say so.", q, 1400, search = true)
            ?: return "Search nahi ho saka: ${errText()}"
        val noSearch = Router.searchWasSkipped()
        val src = (Llm.sources.get() ?: emptyList()).filter { it.second.isNotBlank() }.distinctBy { it.first }.take(4)
        Mind.record("research", "search", "search: $q -> ${r.take(300)}")
        return r.trim() + (if (noSearch) "\n(is hisse ke liye web search nahi mili — jawab SARA ke apne ilm se hai)" else "") +
            (if (src.isNotEmpty()) "\nSources: " + src.joinToString(", ") { it.first.ifBlank { it.second.take(40) } } else "")
    }

    // ---------------- deep research ----------------
    fun start(ctx: Context, topic: String, depth0: String): String {
        if (topic.isBlank()) return "research ka mauzu batao"
        if (Store.s("key").isBlank() && Store.s("or_key").isBlank()) return "Research ke liye Gemini API key chahiye."
        val running = cur
        if (running != null && !running.done) return "Ek research pehle se chal rahi hai: '${running.topic.take(50)}' (${status()}). Rokne ke liye research_stop."
        val depth = when (depth0.lowercase()) { "quick", "fast" -> "quick"; "max", "full" -> "max"; else -> "deep" }
        val j = Job(topic.trim(), depth)
        cur = j
        val app = ctx.applicationContext
        Thread { try { run(app, j) } catch (e: Throwable) { j.failed = true; j.done = true; j.note = "error: ${e.message}"; finish(app, j) } }.start()
        val mins = when (depth) { "quick" -> "1-2"; "max" -> "6-10"; else -> "3-5" }
        return "Research shuru ($depth): '${j.topic.take(60)}'. Peechhe kai zaviyon se web par dhoondh rahi hoon, taqreeban $mins minute. Mukammal hote hi main khud bata dungi. Is dauran aap doosra kaam kar sakte hain."
    }

    fun stop(): String { val j = cur ?: return "Koi research nahi chal rahi"; j.stop = true; return "Research rok rahi hoon" }

    fun status(): String {
        val j = cur ?: lastDone ?: return "Abhi koi research nahi hui. deep_research(topic) bulao."
        val secs = (System.currentTimeMillis() - j.t0) / 1000
        if (!j.done) return "Research chal rahi hai: '${j.topic.take(50)}' | marhala: ${j.phase} | ${j.finished}/${j.total} talash poori | ${secs}s"
        return if (j.failed) "Research fail: ${j.note}" else "Research mukammal: '${j.topic.take(50)}' (${secs}s, ${j.sources.size} sources). research_report se poori report padho."
    }

    /** Poori report (hissa-ba-hissa): part 1, 2, ... (har hissa ~3500 chars) */
    fun report(part: Int): String {
        val j = (lastDone ?: cur) ?: return "Koi tayyar report nahi."
        val r = j.report.takeIf { it.isNotBlank() } ?: return "Koi tayyar report nahi."
        val size = 3500
        val parts = (r.length + size - 1) / size
        val p = part.coerceIn(1, parts)
        return "(hissa $p/$parts)\n" + r.substring((p - 1) * size, minOf(r.length, p * size)) + (if (p < parts) "\n... aage ke liye research_report(part=${p + 1})" else "") +
            (if (j.path.isNotBlank()) "\nFile: ${j.path}" else "")
    }

    private fun plan(topic: String, n: Int): List<Pair<String, String>> {
        val raw = Router.ask("plan", "You plan thorough web research. Output JSON only.",
            "TOPIC: $topic\nBreak this into $n distinct angles that together give COMPLETE understanding (basics/definition, how it works, history/context, current state and latest news, numbers/data, key players/examples, pros/cons or debate, risks/limits, practical advice). " +
                "Return JSON {\"angles\":[{\"q\":\"specific sub-question\",\"search\":\"best web search query\"}]}", 1800, json = true) ?: return listOf(Pair(topic, topic))
        val a = Builder.jsonOf(raw)?.optJSONArray("angles") ?: return listOf(Pair(topic, topic))
        val out = ArrayList<Pair<String, String>>()
        for (i in 0 until a.length()) { val o = a.optJSONObject(i) ?: continue; val q = o.optString("q"); if (q.isNotBlank()) out.add(Pair(q, o.optString("search", q))) }
        return if (out.isEmpty()) listOf(Pair(topic, topic)) else out.take(n)
    }

    /**
     * Har sub-sawal apna alag retry karta hai (3 koshish, beech mein 6 s / 12 s ka intezaar).
     * Ek fail ho to baqi chalte rehte hain; jo fail hue wo report mein "talash adhoori" note ke saath likhe jate hain.
     */
    private fun gatherAll(j: Job, angles: List<Pair<String, String>>, into: StringBuilder): Boolean {
        j.total += angles.size
        val jobs = angles.map { (q, s) ->
            pool.submit(Callable<String> {
                if (j.stop) return@Callable ""
                var attempt = 0
                var r: String? = null
                var skipped = false
                var why = ""
                while (r == null && attempt < 3 && !j.stop) {
                    attempt++
                    Llm.sources.set(emptyList())
                    r = Router.ask("fast", GATHER, "OVERALL TOPIC: ${j.topic}\nSUB-QUESTION: $q\nSEARCH FOR: $s", 2300, search = true)
                    skipped = Router.searchWasSkipped()
                    val src = Llm.sources.get() ?: emptyList()
                    synchronized(j) { for ((t, u) in src) if (u.isNotBlank()) j.sources.putIfAbsent(u, t.ifBlank { u.take(40) }) }
                    if (r == null && attempt < 3 && !j.stop) {
                        why = errText()
                        j.phase = "talash: ek hissa ruka, dobara koshish (${attempt + 1}/3)"
                        try { Thread.sleep(6000L * attempt) } catch (_: InterruptedException) { }
                    }
                }
                synchronized(j) {
                    j.finished++
                    if (r == null) { j.missed.add(q.take(80)); if (j.note.isBlank()) j.note = why.ifBlank { "wajah maloom nahi hui" } }
                }
                if (r == null) "" else "### $q\n$r\n" + (if (skipped) "(is hisse ke liye web search nahi mili — jawab SARA ke apne ilm se)\n" else "")
            })
        }
        var any = false
        for (f in jobs) { val t = try { f.get(300, TimeUnit.SECONDS) } catch (_: Exception) { "" }; if (t.isNotBlank()) { any = true; into.append(t).append('\n') } }
        val miss = synchronized(j) { j.missed.toList() }
        if (miss.isNotEmpty()) into.append("\nNOTE (talash adhoori rahi): in hisson ka jawab web se nahi mil saka - ").append(miss.joinToString("; ")).append('\n')
        return any
    }

    private fun run(ctx: Context, j: Job) {
        val n = when (j.depth) { "quick" -> 4; "max" -> 9; else -> 6 }
        j.phase = "yojna (zaviye)"
        val angles = plan(j.topic, n)
        if (j.stop) { j.done = true; j.note = "roka gaya"; j.failed = true; finish(ctx, j); return }
        val found = StringBuilder()
        j.phase = "web par talash (${angles.size} zaviye)"
        val got = gatherAll(j, angles, found)
        if (!got || found.isBlank()) { j.failed = true; j.done = true; j.note = (j.note.ifBlank { "kuch nahi mila" }) + " (Gemini/Google Search ka muft quota ya limit; thodi der baad dobara)"; finish(ctx, j); return }
        // dusra daur: kamiyan aur tazaad
        val rounds = when (j.depth) { "quick" -> 0; "max" -> 2; else -> 1 }
        for (r in 1..rounds) {
            if (j.stop) break
            j.phase = "kamiyan aur tazaad ki jaanch (daur $r)"
            val raw = Router.ask("plan", "You are a critical research reviewer. Output JSON only.",
                "TOPIC: ${j.topic}\nFINDINGS SO FAR:\n${found.toString().take(30_000)}\n\nFind up to 4 important GAPS, claims that look doubtful, or contradictions that need verification or missing latest information. " +
                    "Return JSON {\"followups\":[{\"q\":\"what to verify\",\"search\":\"web search query\"}]} (empty list if nothing important is missing).", 1500, json = true)
            val fu = Builder.jsonOf(raw)?.optJSONArray("followups")
            val more = ArrayList<Pair<String, String>>()
            if (fu != null) for (i in 0 until fu.length()) { val o = fu.optJSONObject(i) ?: continue; if (o.optString("q").isNotBlank()) more.add(Pair(o.optString("q"), o.optString("search", o.optString("q")))) }
            if (more.isEmpty()) break
            gatherAll(j, more.take(4), found)
        }
        j.phase = "report likh rahi hoon"
        val lang = Store.s("lang", "Urdu")
        val src = j.sources.entries.toList().take(40)
        val srcText = src.mapIndexed { i, e -> "[${i + 1}] ${e.value} - ${e.key}" }.joinToString("\n")
        val repPrompt = "TOPIC: ${j.topic}\nWrite in $lang (Roman script is fine for Urdu/Hinglish). Structure: 1) KHULASA (5 short lines) 2) MUKHYA BAATEIN (bullets, with numbers/dates) 3) TAFSEEL (sections with headings) " +
            "4) ZAVIYE / IKHTILAF (where sources disagree or it is uncertain) 5) AMLI MASHWARA (what the reader should do or check) 6) SOURCES (numbered list from the list below; cite like [3] in the text).\n" +
            "AGAR findings mein 'talash adhoori' ya 'web search nahi mili' likha ho to report mein saaf batao ke kaun sa hissa web search ke baghair hai.\n" +
            "FINDINGS:\n${found.toString().take(70_000)}\n\nSOURCES:\n$srcText"
        val repSys = "You are an expert analyst writing a complete, accurate research report. Use ONLY the findings given; where they conflict or are weak, say so; never invent facts, numbers or sources."
        var rep = Router.ask("plan", repSys, repPrompt, 7000, long = true)
        if (rep.isNullOrBlank()) {
            j.phase = "report dobara (10 s intezaar)"
            try { Thread.sleep(10_000) } catch (_: InterruptedException) { }
            if (!j.stop) rep = Router.ask("plan", repSys, repPrompt, 7000, long = true)
        }
        if (rep.isNullOrBlank()) { j.failed = true; j.done = true; j.note = "report nahi ban saki: ${errText()}"; finish(ctx, j); return }
        j.report = rep.trim()
        try {
            val f = File(dir(), "research_" + j.topic.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(40).ifEmpty { "topic" } + "_" + (System.currentTimeMillis() / 1000) + ".md")
            f.writeText("# ${j.topic}\n\n${j.report}\n")
            j.path = f.absolutePath
        } catch (_: Exception) { }
        j.done = true
        finish(ctx, j)
    }

    private fun finish(ctx: Context, j: Job) {
        lastDone = j
        if (cur === j) cur = null
        val head = if (j.failed) "Research fail: ${j.note}" else j.report.lines().filter { it.isNotBlank() }.take(8).joinToString(" ").take(900)
        Mind.record("research", j.topic, "Research '${j.topic}' (${j.depth}): " + (if (j.failed) j.note else head) + (if (j.path.isNotBlank()) " [file: ${j.path}]" else ""))
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("sara_research", "SARA Research", NotificationManager.IMPORTANCE_DEFAULT))
            nm.notify(7001, Notification.Builder(ctx, "sara_research").setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(if (j.failed) "Research fail" else "Research tayyar: ${j.topic.take(40)}").setContentText(head.take(100))
                .setStyle(Notification.BigTextStyle().bigText(head)).setAutoCancel(true).build())
        } catch (_: Exception) { }
        Brain.tell(if (j.failed) "[Research fail] '${j.topic}': ${j.note}. User ko batao." else "[Research mukammal] '${j.topic}'. Khulasa: $head . User ko chhota khulasa sunao aur poochho ke poori report (research_report) padhun ya koi hissa gehra dekhun.")
    }
}
