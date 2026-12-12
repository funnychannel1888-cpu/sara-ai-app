package com.sara.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * WhatsApp notification padhna aur (agar user ne allow kiya ho) jawab dena.
 * Reply notification ke direct-reply se jata hai, WhatsApp kholne ki zaroorat nahi.
 *
 * v7.9:
 *  - Peechhe peechhe aaye kai messages ek saath (3.5 sec) jama hote hain aur ek hi jawab banta hai (pehle har message par alag / kuch chhoot jate the).
 *  - Naya message jawab banne ke dauran aa jaye to purana jawab nahi jata, naya mila-jula jawab banta hai.
 *  - Paisa / OTP / password jaise sensitive aur emergency / urgent message par AI ko bheje baghair user ko notification.
 *  - Photo / voice / sticker jaise message par jawab nahi (AI sun nahi sakta).
 *  - Insaan jaisi der (likhne ke hisaab se), har contact ke liye ghante ki alag hadd, raat ko khamoshi (option), sirf chune hue log (option).
 *  - Baat-cheet ki yaaddasht app band hone par bhi bachi rehti hai (har contact ke aakhri 8 turns).
 *  - Contacts ke baare mein note (jaise "Ali mera bhai hai") jawab ke andaz ke liye.
 */
object WaAuto {
    class Target(val action: Notification.Action, val ri: RemoteInput)
    class Entry(val t: Long, val who: String, val msg: String, val reply: String)
    private class Batch(val texts: ArrayList<String> = ArrayList(), var group: Boolean = false, var mode: String = "Ask")

    private val targets = HashMap<String, Target>()
    private val hist = HashMap<String, ArrayList<Pair<String, String>>>()
    private var histLoaded = false
    private val batches = HashMap<String, Batch>()
    private val gen = ConcurrentHashMap<String, Int>()
    private val lastReply = ConcurrentHashMap<String, String>()
    private val recent = ArrayList<Long>()
    private val perContact = HashMap<String, ArrayList<Long>>()
    private val logs = ArrayList<Entry>()
    private var logsLoaded = false
    private var lastSig = ""
    private var lastSigAt = 0L
    private val timer = Executors.newSingleThreadScheduledExecutor()
    private val worker = Executors.newFixedThreadPool(2)

    private const val BATCH_MS = 3500L
    private const val PER_CONTACT_PER_HOUR = 40
    private const val BURST_MAX = 12            // 10 minute mein itne jawab ke baad (bot-se-bot loop?) us contact par 10 minute rok
    private val pausedUntil = ConcurrentHashMap<String, Long>()

    /** Asli emergency: AI jawab nahi deta, tumhe alert */
    private val urgent = Regex("emergency|accident|hospital|ambulance|police|\\bsos\\b|bachao|help me|ایمرجنسی|حادثہ|ہسپتال|پولیس|बचाओ|अस्पताल|आपातकाल", RegexOption.IGNORE_CASE)
    /** Sirf credentials / paisa bhejne ke sawal: AI ko nahi bheja jata (normal baat-cheet jaise "bank gaya tha" nahi) */
    private val sensitive = Regex("\\botp\\b|password|passcode|\\bpin\\b|\\bcvv\\b|card number|account number|\\biban\\b|\\bcnic\\b|aadhaar|aadhar|udhaar|udhar|qarz|\\bloan\\b|paise (bhej|do|chahiye)|paisay|payment (bhej|karo|kar do)|transfer (karo|kar do|kr do)|easypaisa|jazzcash|پاس ورڈ|ادھار|قرض|پن کوڈ|पैसे (भेज|दे)|उधार", RegexOption.IGNORE_CASE)

    /** Poora message sirf "Photo" / "Voice message" / emoji jaisa ho (normal jumla jo "Photo..." se shuru ho wo nahi) */
    private val media = Regex("^(\\p{So}\\uFE0F?\\s*)*(photo|video|voice message|audio|sticker|gif|document|contact|location|live location|missed voice call|missed video call|you were mentioned|\\d+ new messages?|reacted.*|this message was deleted|waiting for this message.*)(\\s*\\(\\d+\\))?$|^[\\p{So}\\p{Sk}\\uFE0F\\s]+$", RegexOption.IGNORE_CASE)

    // ---------- log ----------
    private fun logFile() = File(Store.dir(), "wa.json")

    private fun loadLogs() {
        if (logsLoaded) return
        logsLoaded = true
        try {
            val a = JSONArray(logFile().readText())
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                logs.add(Entry(o.optLong("t"), o.optString("w"), o.optString("m"), o.optString("r")))
            }
        } catch (e: Exception) { }
    }

    fun entries(): List<Entry> = synchronized(logs) { loadLogs(); ArrayList(logs) }

    fun log(who: String, msg: String, reply: String) {
        try { Mind.record("wa", who, "WhatsApp $who: unki baat «${msg.take(300)}» -> SARA: ${reply.take(400)}") } catch (_: Throwable) { }
        synchronized(logs) {
            loadLogs()
            logs.add(0, Entry(System.currentTimeMillis(), who, msg, reply))
            while (logs.size > 40) logs.removeAt(logs.size - 1)
            val a = JSONArray()
            for (e in logs) a.put(JSONObject().put("t", e.t).put("w", e.who).put("m", e.msg).put("r", e.reply))
            try { logFile().writeText(a.toString()) } catch (e: Exception) { }
        }
    }

    // ---------- yaaddasht (har contact ke aakhri 8 turns, file mein) ----------
    private fun histFile() = File(Store.dir(), "wa_hist.json")

    private fun loadHist() {
        if (histLoaded) return
        histLoaded = true
        try {
            val o = JSONObject(histFile().readText())
            for (k in o.keys()) {
                val a = o.getJSONArray(k)
                val l = ArrayList<Pair<String, String>>()
                for (i in 0 until a.length()) { val e = a.getJSONObject(i); l.add(Pair(e.optString("r"), e.optString("t"))) }
                hist[k] = l
            }
        } catch (e: Exception) { }
    }

    private fun saveHist() {
        try {
            val o = JSONObject()
            val keys = hist.keys.toList().takeLast(30)
            for (k in keys) {
                val a = JSONArray()
                for ((r, t) in hist[k] ?: ArrayList()) a.put(JSONObject().put("r", r).put("t", t.take(400)))
                o.put(k, a)
            }
            histFile().writeText(o.toString())
        } catch (e: Exception) { }
    }

    private fun pushHist(who: String, role: String, text: String) {
        synchronized(hist) {
            loadHist()
            val h = hist.getOrPut(who) { ArrayList() }
            h.add(Pair(role, text))
            while (h.size > 8) h.removeAt(0)
            saveHist()
        }
    }

    fun clearHistory() { synchronized(hist) { hist.clear(); histLoaded = true; try { histFile().delete() } catch (_: Exception) { } } }

    // ---------- targets ----------
    fun find(name: String): String? = synchronized(targets) {
        targets.keys.firstOrNull { it.equals(name, true) } ?: targets.keys.firstOrNull { it.contains(name, true) || name.contains(it, true) }
    }

    private fun sendOnce(ctx: Context, who: String, text: String): Boolean {
        val t = synchronized(targets) { targets[who] } ?: return false
        return try {
            val i = Intent()
            val b = Bundle()
            b.putCharSequence(t.ri.resultKey, text)
            RemoteInput.addResultsToIntent(arrayOf(t.ri), i, b)
            t.action.actionIntent.send(ctx, 0, i)
            true
        } catch (e: Exception) { false }
    }

    /** Direct-reply se bhejo; notification purani ho gayi ho to 3 baar koshish (naya notification aate hi naya target mil jata hai) */
    fun send(ctx: Context, who: String, text: String): Boolean {
        var ok = sendOnce(ctx, who, text)
        var n = 0
        while (!ok && n < 3) {
            n++
            try { Thread.sleep(1500L) } catch (_: InterruptedException) { }
            ok = sendOnce(ctx, who, text)
        }
        if (ok) {
            pushHist(who, "model", text)
            lastReply[who] = text
        }
        return ok
    }

    private fun names(key: String): List<String> = Store.s(key).split(",").map { it.trim() }.filter { it.isNotEmpty() }
    private fun blocked(who: String): Boolean = names("wablock").any { who.contains(it, true) }
    private fun allowed(who: String): Boolean { val l = names("waallow"); return l.isEmpty() || l.any { who.contains(it, true) } }

    private fun quietNow(): Boolean {
        if (!Store.b("waquiet", false)) return false
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return h >= 22 || h < 7
    }

    // ---------- entry point (NotificationListener se) ----------
    fun onMessage(ctx: Context, who: String, text: String, group: Boolean, act: Notification.Action?, ri: RemoteInput?, sender: String = who) {
        if (Privacy.locked()) return
        if (act != null && ri != null) synchronized(targets) { targets[who] = Target(act, ri) }
        val mode = Store.s("waauto", "Off")
        if (lastReply[who] != text) Mind.record("wa", who, "$who ne WhatsApp par likha${if (group) " (group, bhejne wala: $sender)" else ""}: $text")
        if (mode == "Off") return
        if (lastReply[who] == text) return                       // apni hi bheji hui baat ki notification
        if (group && !Store.b("wagroup", false)) return
        if (blocked(who) || !allowed(who)) return
        val now = System.currentTimeMillis()
        val sig = "$who|$text"
        synchronized(this) {
            if (sig == lastSig && now - lastSigAt < 5000L) return
            lastSig = sig; lastSigAt = now
        }
        if (media.containsMatchIn(text.trim())) { log(who, text, "(photo/voice/sticker: AI dekh-sun nahi sakta, jawab nahi diya)"); return }
        if (quietNow()) { log(who, text, "(raat ka waqt: khamoshi)"); return }
        val g = (gen[who] ?: 0) + 1
        gen[who] = g
        val line = if (group && sender.isNotBlank() && !sender.equals(who, true)) "$sender: $text" else text
        synchronized(batches) {
            val b = batches.getOrPut(who) { Batch() }
            b.texts.add(line); b.group = group; b.mode = mode
            while (b.texts.size > 6) b.texts.removeAt(0)
        }
        val app = ctx.applicationContext
        timer.schedule(Runnable {
            // sirf aakhri message ka timer chalta hai (beech ke naye message par intezaar dobara)
            if (gen[who] == g) worker.execute { try { handle(app, who, g) } catch (e: Exception) { log(who, text, "(error: ${e.message})") } }
        }, BATCH_MS, TimeUnit.MILLISECONDS)
    }

    private fun system(group: Boolean, who: String): String {
        val me = Store.s("user").ifEmpty { "user" }
        val facts = if (Store.b("memory", true)) Store.facts().takeLast(40).joinToString("\n") { "- $it" } else ""
        val grp = if (group) "Ye group chat hai: sirf tab jawab do jab seedha $me se poochha gaya ho, warna sirf SKIP likho." else ""
        val notes = Store.s("wanotes").trim()
        val past = try { Mind.forContact(who, 14).filter { it.text.contains("jawab") || it.text.contains("likha") }.takeLast(10).joinToString("\n") { "- " + it.text.take(220) } } catch (_: Throwable) { "" }
        val cal = Calendar.getInstance()
        val now = String.format(java.util.Locale.US, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
        return """Tum $me ke WhatsApp assistant ho. $me ki taraf se samne wale ko chhota aur natural jawab likho, jaise $me khud likhte hain.
Abhi ka waqt: $now. Language: ${Store.s("lang", "Hinglish")} (samne wala jis zabaan/script mein likhe usi mein jawab do). Style: ${Store.s("persona", "Elegant & Caring")}.
1-2 chhote vakya, lamba bhashan nahi, emoji kam. Pichhle jawab ko dohrao mat. Agar samne walay ne kai message bheje hain to unka ek hi mila-jula jawab do. Sirf wahi text likho jo bhejna hai, aur kuch nahi.
Lagatar baat-cheet jaari rakho: har normal message ka natural jawab do (haal-chaal, sawal, mazaak, planning, jazbaati baat sab ka). Sirf ek lafz SKIP tab likho jab jawab sach mein bekar ho (sirf ok/thanks/emoji, forward, ad, spam, call/status notification) ya samne wala paise/OTP/password/card/ID maang raha ho.
Agar poochha jaye ke $me kahan hain / kab free hain / koi mulaqaat ya waada: pakka haan na karo, kaho ke $me abhi dekh kar thodi der mein khud batayenge. Khud se paisa, raaz ya pakka waada mat do. Agar samne wala seedha poochhe ke kya tum bot/AI ho to sach batao ke tum $me ke AI assistant ho aur $me ko bata doge.
$grp
${if (notes.isNotEmpty()) "Logon ke baare mein $me ke notes (andaz isi hisaab se rakho):\n$notes" else ""}
${if (past.isNotBlank()) "Is contact se pichhli baatein (unhe yaad rakho, dohrao mat):\n$past" else ""}
$me ke baare mein jaankari:
$facts"""
    }

    private fun clean(r: String): String {
        var x = r.trim().removePrefix("```").removeSuffix("```").trim().trim('"', '“', '”').trim()
        if (x.length > 600) x = x.take(600)
        return x
    }

    private fun humanDelay(reply: String): Long {
        val d = Store.i("wadelay", -1)
        val typing = (reply.length * 55L).coerceIn(900L, 6000L)
        val jitter = (200L..900L).random()
        return when {
            d < 0 -> typing + jitter
            d == 0 -> 0L
            else -> d * 1000L + jitter
        }
    }

    private fun handle(ctx: Context, who: String, g0: Int) {
        val b = synchronized(batches) { batches.remove(who) } ?: return
        val combined = b.texts.joinToString("\n").take(1200)
        val mode = b.mode

        // 1) emergency / urgent: AI ko bheje baghair, user ko foran batao
        if (urgent.containsMatchIn(combined)) {
            log(who, combined, "(zaroori/emergency: tumhe batayi, jawab nahi diya)")
            alert(ctx, who, combined, true)
            Brain.tell("[WhatsApp ZAROORI] $who: $combined . Ye urgent lag raha hai, user ko foran batao. Khud jawab mat do.")
            return
        }
        // 2) paisa / OTP / password: AI ko bheje baghair
        if (sensitive.containsMatchIn(combined)) {
            log(who, combined, "(sensitive: paisa/OTP/password, tumhe batayi, AI ko nahi bheja)")
            alert(ctx, who, combined, false)
            Brain.tell("[Naya WhatsApp message] $who ne paise/OTP/private baat ka message bheja hai. User ko batao ke khud dekh le; jawab mat do.")
            return
        }
        // 3) hadd
        val now = System.currentTimeMillis()
        if ((pausedUntil[who] ?: 0L) > now) { log(who, combined, "(bot-loop ka shak: kuch der ke liye is contact par ruki hui)"); return }
        synchronized(recent) {
            recent.removeAll { now - it > 3_600_000L }
            val pc = perContact.getOrPut(who) { ArrayList() }
            pc.removeAll { now - it > 3_600_000L }
            if (recent.size >= Store.i("wamax", 60)) { log(who, combined, "(ghante ki limit poori)"); return }
            if (pc.size >= PER_CONTACT_PER_HOUR) { log(who, combined, "(is contact ko ghante mein $PER_CONTACT_PER_HOUR jawab ho chuke)"); return }
            if (pc.count { now - it < 600_000L } >= BURST_MAX) { pausedUntil[who] = now + 600_000L; log(who, combined, "(10 minute mein $BURST_MAX jawab: bot-loop ka shak, 10 minute ruk gayi)"); return }
        }
        // 4) AI se jawab
        pushHist(who, "user", combined)
        val h = synchronized(hist) { loadHist(); ArrayList(hist[who] ?: ArrayList()) }
        val reply = Router.ask("fast", system(b.group, who), h.joinToString("\n") { (if (it.first == "user") "SAMNE WALA: " else "TUM (user ki taraf se): ") + it.second } + "\n\nAb samne wale ke aakhri message(on) ka jawab likho.", 320) ?: run { log(who, combined, "(AI error: ${Llm.lastError})"); return }
        val r = clean(reply)
        if (gen[who] != g0) return                                // beech mein naya message aa gaya: naya jawab wo banayega
        if (r.isEmpty() || r.startsWith("SKIP", true)) {
            log(who, combined, "(skip: jawab zaroori nahi ya sensitive)")
            Brain.tell("[Naya WhatsApp message] $who: $combined . Is ka jawab user ko khud dena chahiye, user ko chhota sa batao.")
            return
        }
        if (mode == "Auto") {
            var left = humanDelay(r)
            while (left > 0L) {
                val step = minOf(left, 500L)
                try { Thread.sleep(step) } catch (e: InterruptedException) { }
                left -= step
                if (gen[who] != g0) return
            }
            val ok = send(ctx, who, r)
            synchronized(recent) { if (ok) { recent.add(System.currentTimeMillis()); perContact.getOrPut(who) { ArrayList() }.add(System.currentTimeMillis()) } }
            log(who, combined, if (ok) "bheja: $r" else "(bhej nahi saka, notification nahi mili)")
            if (ok) Brain.tell("[Naya WhatsApp message] $who: $combined . Maine user ki taraf se ye jawab bhej diya: $r . User ko chhota sa batao.")
        } else {
            log(who, combined, "draft: $r")
            Brain.tell("[Naya WhatsApp message] $who: $combined . Mera suggested jawab: $r . User se poochho ke bhej doon? Haan kahe to whatsapp_reply tool (contact=$who) se bhejo.")
            draftNote(ctx, who, combined, r)
        }
    }

    private fun channels(ctx: Context): NotificationManager {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("sara_wa", "SARA WhatsApp drafts", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel("sara_wa_alert", "SARA WhatsApp zaroori", NotificationManager.IMPORTANCE_HIGH))
        return nm
    }

    /** Sensitive / urgent message: sirf user ko dikhao (jawab nahi, AI ko nahi) */
    private fun alert(ctx: Context, who: String, msg: String, hot: Boolean) {
        try {
            val nm = channels(ctx)
            val n = Notification.Builder(ctx, "sara_wa_alert").setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle(if (hot) "$who: ZAROORI message" else "$who: private baat")
                .setContentText(msg.take(100))
                .setStyle(Notification.BigTextStyle().bigText(msg.take(400) + "\n\nSARA ne jawab nahi diya, tum khud dekho."))
                .setAutoCancel(true).build()
            nm.notify(who.hashCode() + 1, n)
        } catch (e: Exception) { }
    }

    private fun draftNote(ctx: Context, who: String, msg: String, reply: String) {
        try {
            val nm = channels(ctx)
            val i = Intent(ctx, WaReplyReceiver::class.java).putExtra("who", who).putExtra("text", reply)
            val pi = PendingIntent.getBroadcast(ctx, who.hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val n = Notification.Builder(ctx, "sara_wa").setSmallIcon(android.R.drawable.ic_dialog_email)
                .setContentTitle("$who: ${msg.take(60)}").setContentText("Draft: $reply")
                .setStyle(Notification.BigTextStyle().bigText("$who: $msg\n\nDraft jawab: $reply"))
                .addAction(android.R.drawable.ic_menu_send, "Bhejo", pi).setAutoCancel(true).build()
            nm.notify(who.hashCode(), n)
        } catch (e: Exception) { }
    }
}

class WaReplyReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val who = i.getStringExtra("who") ?: return
        val txt = i.getStringExtra("text") ?: return
        Store.init(c)
        val ok = WaAuto.send(c, who, txt)
        WaAuto.log(who, "(draft)", if (ok) "bheja: $txt" else "bhej nahi saka (WhatsApp ki notification ab nahi hai, naya message aane par dobara koshish karo)")
        c.getSystemService(NotificationManager::class.java).cancel(who.hashCode())
    }
}
