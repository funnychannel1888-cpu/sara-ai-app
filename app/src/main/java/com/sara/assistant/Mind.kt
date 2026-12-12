package com.sara.assistant

import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * SARA ka markazi "dimagh": har feature (chat, WhatsApp jawab, tools, website/app builds, tasks, documents, images, Termux, yaadein)
 * ek hi database (mind.db) mein likhta hai. Koi baat bhoolti nahi (60,000 tak events, purane din ka khulasa bana kar).
 *
 *   record(src, who, text)  : kahin se bhi ek baat likho
 *   analyze(sawal)          : peeche (backend) mein dhoond kar AI se tajziya, chhota jawab
 *   context()               : har session ki shuruaat mein "pichhle 24 ghante" ka khulasa
 *   forContact(naam)        : WhatsApp wale ke saath pichhli baatein
 */
object Mind {
    class Ev(val id: Long, val t: Long, val src: String, val who: String, val text: String)

    private var db: SQLiteDatabase? = null
    private const val MAX_ROWS = 60_000
    private val fmt = SimpleDateFormat("dd MMM HH:mm", Locale.getDefault())
    private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    @Volatile private var maintaining = false
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var inserts = 0

    /** App shuru hote hi database kholo (purani chats ka import peechhe ho, session ko na rokay) */
    fun warm() { writer.execute { try { open() } catch (_: Throwable) { } } }

    private val srcName = mapOf(
        "wa" to "WhatsApp", "chat" to "Baat-cheet", "tool" to "Phone/Tool", "build" to "Website/App", "task" to "Task",
        "action" to "Kaam", "document" to "Document", "image" to "Tasveer", "termux" to "Termux", "fact" to "Yaad",
        "notif" to "Notification", "research" to "Research", "daysum" to "Din ka khulasa", "mind" to "Mind")

    @Synchronized private fun open(): SQLiteDatabase? {
        db?.let { if (it.isOpen) return it }
        return try {
            val d = SQLiteDatabase.openOrCreateDatabase(File(Store.dir(), "mind.db"), null)
            d.execSQL("CREATE TABLE IF NOT EXISTS ev(id INTEGER PRIMARY KEY AUTOINCREMENT, t INTEGER NOT NULL, src TEXT NOT NULL, who TEXT NOT NULL DEFAULT '', text TEXT NOT NULL)")
            d.execSQL("CREATE INDEX IF NOT EXISTS ev_t ON ev(t)")
            d.execSQL("CREATE INDEX IF NOT EXISTS ev_src ON ev(src, t)")
            d.execSQL("CREATE INDEX IF NOT EXISTS ev_who ON ev(who, t)")
            db = d
            importOld(d)
            d
        } catch (e: Throwable) { null }
    }

    /** Pehli baar: purani chats.json / journal.json / yaadein dimagh mein le aao */
    private fun importOld(d: SQLiteDatabase) {
        try {
            val c = d.rawQuery("SELECT COUNT(*) FROM ev", null)
            val n = if (c.moveToFirst()) c.getInt(0) else 0
            c.close()
            if (n > 0) return
            d.beginTransaction()
            try {
                val chats = Store.chats()
                for (i in 0 until chats.length()) {
                    val ch = chats.optJSONObject(i) ?: continue
                    val ct = ch.optLong("time")
                    val ms = ch.optJSONArray("msgs") ?: continue
                    for (k in 0 until ms.length()) {
                        val m = ms.optJSONObject(k) ?: continue
                        val t = if (m.has("ts")) m.optLong("ts") else ct
                        ins(d, t, "chat", if (m.optString("r") == "u") "user" else "sara", m.optString("t"))
                    }
                }
                try {
                    val a = org.json.JSONArray(File(Store.dir(), "journal.json").readText())
                    for (i in 0 until a.length()) {
                        val o = a.optJSONObject(i) ?: continue
                        ins(d, o.optLong("t"), srcOf(o.optString("k"), o.optString("x")), "", o.optString("x"))
                    }
                } catch (_: Exception) { }
                d.setTransactionSuccessful()
            } finally { d.endTransaction() }
        } catch (_: Throwable) { }
    }

    private fun ins(d: SQLiteDatabase, t: Long, src: String, who: String, text: String) {
        if (text.isBlank()) return
        val cv = android.content.ContentValues()
        cv.put("t", if (t > 0) t else System.currentTimeMillis()); cv.put("src", src); cv.put("who", who.take(80)); cv.put("text", text.take(1500))
        d.insert("ev", null, cv)
    }

    fun srcOf(kind: String, text: String): String = when {
        kind == "task" -> "task"
        kind == "document" -> "document"
        kind == "image" -> "image"
        kind == "termux" -> "termux"
        kind == "kaam" && Regex("^(project|website|native app|app |apk|site)", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "build"
        else -> "action"
    }

    @Volatile private var lastKey = ""
    @Volatile private var lastAt = 0L

    /** Kahin se bhi: Mind.record("wa", "Ali", "Ali ne poochha ... maine jawab diya ...") */
    private val secretPat = listOf(
        Regex("AIza[0-9A-Za-z_\\-]{30,}"), Regex("sk-[A-Za-z0-9_\\-]{20,}"), Regex("gh[pousr]_[A-Za-z0-9]{30,}"), Regex("ya29\\.[0-9A-Za-z_\\-]{20,}"),
        Regex("1//[0-9A-Za-z_\\-]{30,}"), Regex("GOCSPX-[0-9A-Za-z_\\-]{10,}"), Regex("[0-9]{6,}-[0-9a-z]{20,}\\.apps\\.googleusercontent\\.com"),
        Regex("(?i)(password|passcode|pin|otp|cvv|secret|token|api[ _-]?key|paswrd|پاس ورڈ)\\s*[:=]\\s*\\S+"))

    /** API keys, tokens, password / OTP jaisi cheezein yaaddasht mein save hone se pehle chhupa di jati hain */
    fun redact(t: String): String { var x = t; for (r in secretPat) x = r.replace(x, "[chhupa diya]"); return x }

    fun record(src: String, who: String, text0: String) {
        val text = redact(text0)
        if (text.isBlank() || !Store.b("memory", true)) return
        val key = "$src|$who|$text"
        val now = System.currentTimeMillis()
        synchronized(this) {
            if (key == lastKey && now - lastAt < 3000L) return
            lastKey = key; lastAt = now
        }
        // UI thread ko kabhi nahi rokte: likhna alag thread par
        writer.execute {
            try {
                val d = open() ?: return@execute
                synchronized(this) {
                    ins(d, now, src, who, text)
                    inserts++
                    if (inserts % 200 == 0) {
                        val c = d.rawQuery("SELECT COUNT(*) FROM ev", null)
                        val n = if (c.moveToFirst()) c.getInt(0) else 0
                        c.close()
                        if (n > MAX_ROWS) d.execSQL("DELETE FROM ev WHERE id IN (SELECT id FROM ev WHERE src NOT IN ('daysum','fact') ORDER BY t ASC LIMIT 5000)")
                    }
                }
            } catch (_: Throwable) { }
        }
    }

    fun clear() {
        synchronized(this) {
            try { db?.close() } catch (_: Throwable) { }
            db = null
            try { File(Store.dir(), "mind.db").delete(); File(Store.dir(), "mind.db-journal").delete() } catch (_: Throwable) { }
        }
    }

    // ---------------- dhoondna ----------------
    private fun rowsOf(sql: String, args: Array<String>): List<Ev> {
        val out = ArrayList<Ev>()
        try {
            val d = open() ?: return out
            synchronized(this) {
                val c = d.rawQuery(sql, args)
                while (c.moveToNext()) out.add(Ev(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getString(4)))
                c.close()
            }
        } catch (_: Throwable) { }
        return out
    }

    /** toks mein se koi lafz text ya naam mein ho; range ho to us waqt ke andar */
    fun fetch(toks: List<String>, range: Pair<Long, Long>?, limit: Int): List<Ev> {
        val where = ArrayList<String>(); val args = ArrayList<String>()
        if (range != null) { where.add("t >= ? AND t < ?"); args.add(range.first.toString()); args.add(range.second.toString()) }
        if (toks.isNotEmpty()) {
            where.add(toks.take(8).joinToString(" OR ", "(", ")") { "text LIKE ? OR who LIKE ?" })
            for (t in toks.take(8)) { args.add("%$t%"); args.add("%$t%") }
        }
        val w = if (where.isEmpty()) "" else "WHERE " + where.joinToString(" AND ")
        return rowsOf("SELECT id,t,src,who,text FROM ev $w ORDER BY t DESC LIMIT $limit", args.toTypedArray())
    }

    fun between(from: Long, to: Long, limit: Int): List<Ev> =
        rowsOf("SELECT id,t,src,who,text FROM ev WHERE t >= ? AND t < ? AND src != 'daysum' ORDER BY t ASC LIMIT $limit", arrayOf(from.toString(), to.toString()))

    fun recent(limit: Int, srcs: List<String>? = null): List<Ev> {
        val w = if (srcs.isNullOrEmpty()) "" else "WHERE src IN (" + srcs.joinToString(",") { "'$it'" } + ")"
        return rowsOf("SELECT id,t,src,who,text FROM ev $w ORDER BY t DESC LIMIT $limit", emptyArray()).reversed()
    }

    fun forContact(who: String, limit: Int = 10): List<Ev> {
        if (who.isBlank()) return emptyList()
        return rowsOf("SELECT id,t,src,who,text FROM ev WHERE src='wa' AND who = ? ORDER BY t DESC LIMIT $limit", arrayOf(who)).reversed()
    }

    fun stats(from: Long, to: Long): Map<String, Int> {
        val m = LinkedHashMap<String, Int>()
        try {
            val d = open() ?: return m
            synchronized(this) {
                val c = d.rawQuery("SELECT src, COUNT(*) FROM ev WHERE t >= ? AND t < ? AND src != 'daysum' GROUP BY src ORDER BY COUNT(*) DESC", arrayOf(from.toString(), to.toString()))
                while (c.moveToNext()) m[c.getString(0)] = c.getInt(1)
                c.close()
            }
        } catch (_: Throwable) { }
        return m
    }

    fun count(): Int = try {
        val d = open()
        if (d == null) 0 else synchronized(this) { val c = d.rawQuery("SELECT COUNT(*) FROM ev", null); val n = if (c.moveToFirst()) c.getInt(0) else 0; c.close(); n }
    } catch (_: Throwable) { 0 }

    fun stamp(t: Long): String = if (t <= 0L) "" else fmt.format(Date(t))
    fun label(src: String): String = srcName[src] ?: src

    private fun line(e: Ev, n: Int = 260): String =
        "[" + stamp(e.t) + "] " + label(e.src) + (if (e.who.isNotBlank() && e.src != "chat") " (${e.who})" else if (e.src == "chat") " (${if (e.who == "user") "Tum" else "SARA"})" else "") + ": " + e.text.replace('\n', ' ').take(n)

    // ---------------- tajziya (backend mein AI se) ----------------
    private val srcHints = listOf(
        Regex("whatsapp|\\bwa\\b|jawab|reply|replied|message|msg|chat") to "wa",
        Regex("website|site|project|apk|app\\b|native|build|banayi|banaya") to "build",
        Regex("task") to "task",
        Regex("click|tool|open|khola|phone|torch|type") to "tool",
        Regex("image|photo|logo|tasveer") to "image",
        Regex("document|pdf|file") to "document")

    /**
     * Sawal ka jawab dimagh se: pehle dhoondna (lafz + tareekh + source), phir AI se tajziya.
     * AI na chale to seedhi list. Ye Gemini Live ke recall tool ka jawab hai.
     */
    fun analyze(q: String): String {
        val toks = Memory.tokensOf(q)
        val range = Memory.rangeOf(q)
        val low = q.lowercase()
        val hint = srcHints.filter { it.first.containsMatchIn(low) }.map { it.second }
        val general = toks.isEmpty()
        val evs = LinkedHashMap<Long, Ev>()
        if (range != null) {
            // "aaj/kal kya kiya" jaisa sawal: us din ke saare events (source ke hint se pehle)
            val all = between(range.first, range.second, 400)
            val pick = if (hint.isNotEmpty()) all.filter { it.src in hint } + all.filter { it.src !in hint } else all
            for (e in pick.take(140)) evs[e.id] = e
        }
        if (toks.isNotEmpty()) for (e in fetch(toks, range, 120)) evs[e.id] = e
        if (evs.isEmpty() && hint.isNotEmpty()) for (e in recent(60, hint)) evs[e.id] = e
        if (evs.isEmpty() && general) for (e in recent(40)) evs[e.id] = e
        // din ke khulase (lambi muddat ke sawalon ke liye)
        for (e in fetch(toks, null, 8).filter { it.src == "daysum" }) evs[e.id] = e
        val facts = Store.facts().filter { f -> toks.any { f.contains(it, true) } }.take(10)
        if (evs.isEmpty() && facts.isEmpty()) return "Dimagh mein '$q' se milta kuch nahi mila (kul ${count()} yaadein hain). User se thoda aur batane ko kaho (naam / din / kis cheez ke baare mein)."
        val sorted = evs.values.sortedBy { it.t }
        if (sorted.size <= 5 && toks.isNotEmpty() && facts.isEmpty()) return sorted.joinToString("\n") { line(it, 300) }     // thode records: AI ki zaroorat nahi, foran jawab
        val st = if (range != null) stats(range.first, range.second).entries.joinToString(", ") { label(it.key) + " " + it.value } else ""
        val evidence = buildString {
            append("Ab ka waqt: ").append(fmt.format(Date())).append('\n')
            if (st.isNotEmpty()) append("Is muddat ki ginti: ").append(st).append('\n')
            if (facts.isNotEmpty()) append("Yaadein:\n").append(facts.joinToString("\n") { "- $it" }).append('\n')
            append("RECORDS (purane se naye):\n")
            for (e in sorted.takeLast(130)) append(line(e, 300)).append('\n')
        }.take(24_000)
        val ans = try {
            Router.ask("fast", "Tum SARA ka memory analyst ho. SIRF diye gaye records se jawab do, andaza ya jhooth nahi. Har baat ke saath waqt/din batao. " +
                "WhatsApp ke jawab: kis ne kya likha aur SARA ne kya jawab diya, saaf batao. Agar sawal ka jawab records mein nahi to saaf kaho nahi mila. " +
                "Roman Urdu/Hinglish mein, awaaz mein bolne layak: 3 se 7 chhote jumle, bullet ya markdown nahi.",
                "SAWAL: $q\n\n$evidence", 900)
        } catch (_: Throwable) { null }
        if (!ans.isNullOrBlank()) return ans.trim()
        return "(AI tajziya abhi nahi chala, seedhe records:)\n" + sorted.takeLast(14).joinToString("\n") { line(it, 200) }
    }

    // ---------------- session ke liye khulasa ----------------
    fun context(): String {
        if (!Store.b("memory", true)) return ""
        return try {
            val now = System.currentTimeMillis()
            val day = 86_400_000L
            val st = stats(now - day, now + 1)
            if (st.isEmpty() && count() == 0) return ""
            val sb = StringBuilder()
            if (st.isNotEmpty()) sb.append("Pichhle 24 ghante: ").append(st.entries.joinToString(", ") { label(it.key) + " " + it.value }).append('\n')
            val notable = recent(14, listOf("wa", "build", "task", "action", "document", "image"))
            if (notable.isNotEmpty()) { sb.append("Haal ke kaam:\n"); for (e in notable.takeLast(10)) sb.append("- ").append(line(e, 170)).append('\n') }
            val sums = rowsOf("SELECT id,t,src,who,text FROM ev WHERE src='daysum' ORDER BY t DESC LIMIT 2", emptyArray()).reversed()
            if (sums.isNotEmpty()) { sb.append("Pichhle dino ka khulasa:\n"); for (e in sums) sb.append("- ").append(e.who).append(": ").append(e.text.take(420)).append('\n') }
            sb.toString().take(2600)
        } catch (_: Throwable) { "" }
    }

    // ---------------- din ka khulasa (lambi yaaddasht) ----------------
    /** Kal (ya purane kisi din) ke events ko 6-8 line mein bandh kar daysum bana do. Background thread mein. */
    fun maintain() {
        if (maintaining || Store.s("key").isBlank() || !Store.b("memory", true)) return
        maintaining = true
        Thread {
            try {
                val today = dayStart(0)
                var guard = 0
                while (guard < 3) {
                    guard++
                    val last = Store.s("mind_sum_day", "")
                    val start = if (last.isEmpty()) firstDayNeedingSummary(today) else nextDay(last, today)
                    if (start == null || start >= today) break
                    val end = start + 86_400_000L
                    val evs = between(start, end, 500)
                    val day = dayFmt.format(Date(start))
                    if (evs.size >= 5) {
                        val text = evs.takeLast(160).joinToString("\n") { line(it, 220) }.take(20_000)
                        val s = Router.ask("fast", "Tum SARA ke dimagh ke liye din ka khulasa likhti ho. Sirf records se: kis se kya baat hui, WhatsApp par kisko kya jawab diya, kaun kaun se kaam/website/app/task bane ya fail hue, user ne kya poochha/bataya. 5 se 9 chhote jumle, Roman Urdu, naam aur cheezein barqarar.",
                            "DIN: $day\n$text", 700)
                        if (!s.isNullOrBlank()) {
                            val d = open()
                            if (d != null) synchronized(this) { ins(d, end - 1000L, "daysum", day, s.trim()) }
                        } else break
                    }
                    Store.put("mind_sum_day", day)
                }
            } catch (_: Throwable) { } finally { maintaining = false }
        }.start()
    }

    private fun dayStart(daysAgo: Int): Long {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        c.add(Calendar.DAY_OF_YEAR, -daysAgo)
        return c.timeInMillis
    }

    private fun nextDay(last: String, today: Long): Long? = try {
        val c = Calendar.getInstance(); c.time = dayFmt.parse(last)!!; c.add(Calendar.DAY_OF_YEAR, 1); c.timeInMillis
    } catch (_: Throwable) { today }

    private fun firstDayNeedingSummary(today: Long): Long? {
        val r = rowsOf("SELECT id,t,src,who,text FROM ev WHERE src != 'daysum' ORDER BY t ASC LIMIT 1", emptyArray())
        val t = r.firstOrNull()?.t ?: return null
        val c = Calendar.getInstance(); c.timeInMillis = t
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        // bahut purana ho to sirf pichhle 14 din
        return maxOf(c.timeInMillis, today - 14 * 86_400_000L)
    }
}
