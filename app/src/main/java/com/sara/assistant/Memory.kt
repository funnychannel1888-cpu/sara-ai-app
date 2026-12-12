package com.sara.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Poori yaaddasht: chats, yaadein, kaam ka journal aur tasks mein dhoondhna ("maine kab kaha tha..."). */
object Memory {
    class Hit(val t: Long, val who: String, val text: String, val score: Double)

    private val fmt = SimpleDateFormat("dd MMM HH:mm", Locale.getDefault())
    private val stop = setOf("hai", "hain", "ka", "ki", "ke", "ko", "se", "ne", "me", "mein", "kya", "tha", "thi", "the",
        "maine", "mujhe", "tum", "aap", "kab", "kaun", "kaha", "kahan", "bataya", "baat", "wo", "woh", "ye", "yeh", "is", "us",
        "a", "an", "the", "of", "to", "and", "did", "i", "you", "me", "my", "when", "what", "that", "this", "ho", "kuch", "koi",
        "kal", "aaj", "parso", "yaad", "yad", "bola", "boli", "kiya", "kiye", "diya", "sara", "sare", "pichle", "hafte", "mahine")

    private fun journalFile() = File(Store.dir(), "journal.json")

    @Synchronized fun journal(kind: String, text: String) {
        if (text.isBlank()) return
        Mind.record(Mind.srcOf(kind, text), "", text)        // markazi dimagh mein bhi (sab features yahin se jud jate hain)
        try {
            val a = try { JSONArray(journalFile().readText()) } catch (e: Exception) { JSONArray() }
            a.put(JSONObject().put("t", System.currentTimeMillis()).put("k", kind).put("x", text.take(400)))
            val n = JSONArray()
            for (i in maxOf(0, a.length() - 600) until a.length()) n.put(a.get(i))
            journalFile().writeText(n.toString())
        } catch (e: Exception) { }
    }

    fun clearJournal() { try { journalFile().delete() } catch (e: Exception) { } }

    fun rangeOf(q: String): Pair<Long, Long>? = range(q)
    fun tokensOf(q: String): List<String> = tokens(q)

    private fun dayStart(daysAgo: Int): Long {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        c.add(Calendar.DAY_OF_YEAR, -daysAgo)
        return c.timeInMillis
    }

    /** sawal mein tareekh ka ishara ho to (from, to) deta hai */
    private fun range(q: String): Pair<Long, Long>? {
        val l = q.lowercase()
        val now = System.currentTimeMillis()
        return when {
            l.contains("parso") -> Pair(dayStart(2), dayStart(1))
            l.contains("kal") || l.contains("yesterday") -> Pair(dayStart(1), dayStart(0))
            l.contains("aaj") || l.contains("today") -> Pair(dayStart(0), now + 1)
            l.contains("pichle hafte") || l.contains("last week") || l.contains("is hafte") -> Pair(dayStart(7), now + 1)
            l.contains("pichle mahine") || l.contains("last month") -> Pair(dayStart(30), now + 1)
            else -> null
        }
    }

    private fun tokens(q: String): List<String> =
        q.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 2 && it !in stop }.distinct()

    private fun candidates(toks: List<String>, r: Pair<Long, Long>?): List<Hit> {
        val out = ArrayList<Hit>()
        for (e in Mind.fetch(toks, r, 400)) {
            val who = when (e.src) { "chat" -> if (e.who == "user") "Tum" else "SARA"; else -> Mind.label(e.src) + (if (e.who.isNotBlank()) " (${e.who})" else "") }
            out.add(Hit(e.t, who, e.text, 0.0))
        }
        for (f in Store.facts()) out.add(Hit(0L, "Yaad", f, 0.0))
        return out
    }

    fun searchList(q: String, limit: Int = 12): List<Hit> {
        val toks = tokens(q)
        val r = range(q)
        val now = System.currentTimeMillis()
        val scored = ArrayList<Hit>()
        for (h in candidates(toks, r)) {
            if (r != null && h.t != 0L && (h.t < r.first || h.t >= r.second)) continue
            if (r != null && h.t == 0L) continue
            val low = h.text.lowercase()
            var sc = 0.0
            for (t in toks) if (low.contains(t)) sc += if (t.length > 4) 1.5 else 1.0
            if (toks.isNotEmpty() && sc == 0.0) continue
            if (toks.isEmpty() && r == null) continue
            if (h.t > 0) sc += 0.3 / (1.0 + (now - h.t) / 86_400_000.0)
            scored.add(Hit(h.t, h.who, h.text, sc))
        }
        return scored.sortedByDescending { it.score }.take(limit).sortedBy { it.t }
    }

    fun stamp(t: Long): String = if (t <= 0L) "" else fmt.format(Date(t))

    /** Gemini ke recall tool ke liye text */
    fun search(q: String, limit: Int = 8): String {
        try { return Mind.analyze(q) } catch (_: Throwable) { }
        val l = searchList(q, limit)
        if (l.isEmpty()) return "yaaddasht mein '$q' se milta kuch nahi mila"
        return l.joinToString("\n") { (if (it.t > 0) "[" + stamp(it.t) + "] " else "") + it.who + ": " + it.text.take(220) }
    }
}
