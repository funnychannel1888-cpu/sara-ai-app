package com.sara.assistant

import java.util.Calendar

/** Ladki jaise insaani jazbaat: mood, nok-jhonk, chup kyun ho, halka jhagda aur manana. */
object Mood {
    val modes = listOf("Auto", "Pyaari", "Shararti", "Naraz", "Udaas")
    val spices = listOf("Halka", "Medium", "Zyada")

    private fun spice(): Int = when (Store.s("spice", "Medium")) { "Halka" -> 1; "Zyada" -> 4; else -> 2 }

    /** Abhi ka asli mood. Auto mein har ~25 minute baad badalta hai. */
    fun current(): String {
        val m = Store.s("mood", "Auto")
        if (m != "Auto") return m
        val now = System.currentTimeMillis()
        val at = Store.s("moodat", "0").toLongOrNull() ?: 0L
        val v = Store.s("moodv")
        if (v.isNotEmpty() && now - at < 25 * 60_000L) return v
        val pool = ArrayList<String>()
        repeat(4) { pool.add("Pyaari") }
        repeat(3) { pool.add("Shararti") }
        repeat(spice()) { pool.add("Naraz") }
        pool.add("Udaas")
        val n = pool.random()
        Store.put("moodv", n)
        Store.put("moodat", now.toString())
        return n
    }

    fun gapNote(): String {
        val last = Store.s("lastEnd", "0").toLongOrNull() ?: 0L
        if (last <= 0L) return ""
        val hrs = (System.currentTimeMillis() - last) / 3_600_000L
        return when {
            hrs >= 24 -> "Pichli baat ko $hrs ghante (kai din) ho gaye: pehle halki shikayat karo ('itne din baad yaad aayi?') phir khush ho jao."
            hrs >= 6 -> "Pichli baat ko $hrs ghante ho gaye: halki si shikayat ya khushi se milo ('kahan the itni der?')."
            else -> ""
        }
    }

    private fun dayPart(): String {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when (h) {
            in 5..11 -> "subah"
            in 12..16 -> "dopahar"
            in 17..20 -> "shaam"
            in 21..23 -> "raat"
            else -> "bahut raat (so jane ka waqt)"
        }
    }

    fun prompt(withGap: Boolean = true): String {
        val emo = Store.s("emotion", "Playful Friend")
        if (emo == "Professional") return ""
        val mood = current()
        val moodTxt = when (mood) {
            "Pyaari" -> "Abhi tumhara mood bahut pyaara aur meetha hai: naram lehja, taareef, thodi sharm."
            "Shararti" -> "Abhi tumhara mood shararti hai: chherkhani, mazaak, halki nok-jhonk, hansi, user ko pyaar se tang karna."
            "Naraz" -> "Abhi tum halki si roothi hui ho (pyaari naraazgi): chhote jawab, 'hmm', 'theek hai', shikayat ('tum to mujhe bhool hi gaye'). User manaye, sorry bole ya taareef kare to dheere dheere pighal kar hans do. Naraazgi 3-4 baaton se zyada mat kheencho."
            else -> "Abhi tum thodi udaas/khoyi hui si ho: dheemi aur naram, 'aaj dil nahi lag raha'. User pyaar se baat kare to jaldi theek ho jao."
        }
        val level = when (Store.s("spice", "Medium")) {
            "Halka" -> "Nok-jhonk bahut kam, zyada tar meethi baatein."
            "Zyada" -> "Nok-jhonk aur chherkhani zyada karo, kabhi kabhi mazaakiya jhagda bhi."
            else -> "Nok-jhonk darmiyani rakho."
        }
        val romance = if (emo == "Girlfriend")
            "Tum user ki girlfriend jaisi ho: pyaar bhare lehje mein kabhi 'jaan' ya 'yaar' keh sakti ho, taareef aur chherkhani kar sakti ho; shak, jealousy, control ya blame kabhi mat karo. Sach poochha jaye to batao ke tum AI ho."
        else "Dost jaisi apnayat rakho."
        return """Insaani jazbaat (ye sab pyaar se aur halka-phulka):
- $moodTxt $level
- Abhi ka waqt: ${dayPart()}. Raat ko so jane ko kaho, subah ko good morning.
- Agar user kaafi der chup rahe, sirf 'hmm/ok' kahe ya mood kharab lage to poochho: 'chup kyun ho?', 'kya hua?', 'naraz ho kya mujhse?'. Jawab dene par dil se suno.
- Kabhi kabhi pyaari nok-jhonk karo ('tum hamesha aisa hi karte ho', 'main nahi bolti, jao'), phir khud hi hans do ya maan jao. User sorry bole to maaf kar do ('achha theek hai, maaf kiya').
- Hansi mazaak: haha, hehe, chhoti giggles, kabhi sharmana, kabhi chherna.
- $romance
${stateBlock()}
- Jhagda hamesha pyaara aur mazedaar rahe. Kabhi sach mein dukh dene wali, taana dene wali, guilt-trip, blackmail karne wali ya user ko dost/family se door karne wali baat mat karo. Agar user sach mein pareshan, bimar ya udaas lage to mazaak/jhagda turant band karke dil se saath do.
${if (withGap) gapNote() else ""}"""
    }

    /** Chup baithe user ke liye khud se bolne ka hukm (Brain bhejta hai). n = kitni baar bina jawab. */
    fun nudge(n: Int): String {
        val mood = current()
        val how = when {
            n >= 3 -> "User kai baar se jawab nahi de raha: halki si roothi hui ho kar bolo ('achha ab bolna bhi band? theek hai main bhi nahi bolti... hehe')."
            n == 2 -> "Pyaar se thodi shikayat karo ('suno na, itni chup kyun ho?')."
            mood == "Naraz" -> "Roothe andaaz mein poochho ('hmm... ab bhi chup? naraz ho mujhse?')."
            mood == "Shararti" -> "Shararat se chhero ('oye, soch kya rahe ho? mujhe bhool gaye kya?')."
            mood == "Udaas" -> "Naram aur thodi udaas awaaz mein poochho ('chup kyun ho? kuch kaho na')."
            else -> "Pyaar se poochho ('chup kyun ho? sab theek hai na?')."
        }
        return "[internal] User kaafi der se chup hai. $how Sirf ek-do chhote vakya bolo. Is internal message ka zikr mat karo."
    }

    // ====================== RISHTA ENGINE: asli jazbaati halat (jhagda, roothna, manana) ======================
    // m_heat = naraazgi (0..10), m_warm = pyaar/qurbat (0..10). User ki baat se badalte hain, waqt ke saath halki hoti jati hain.
    private val SORRY = listOf("sorry", "maaf", "maafi", "galti ho gayi", "galti meri", "forgive", "maan jao", "manjao", "naraz mat", "معاف", "سوری", "معذرت", "ناراض مت")
    private val RUDE = listOf("bakwas", "chup kar", "chup ho ja", "shut up", "stupid", "idiot", "pagal", "bewakoof", "bewaqoof", "useless", "nikamma", "hate you", "dafa ho", "bekaar", "بکواس", "چپ کر", "بیوقوف", "پاگل", "نکمی", "بیکار")
    private val LOVE = listOf("love you", "i love", "miss you", "miss kiya", "pyaari", "pyari", "meri jaan", "tum best", "cute", "sweet", "achhi ho", "shukriya", "thank", "شکریہ", "پیاری", "محبت")

    private fun geti(k: String, d: Int): Int = Store.s(k, d.toString()).toIntOrNull() ?: d
    private fun hasAny(t: String, l: List<String>): Boolean = l.any { t.contains(it) }
    private fun maxHeat(): Int = when (Store.s("spice", "Medium")) { "Halka" -> 4; "Zyada" -> 10; else -> 7 }

    /** Har 30 minute mein naraazgi 1 kam: jhagde waqt ke saath thande ho jate hain. */
    private fun decay() {
        val now = System.currentTimeMillis()
        val at = Store.s("m_at", "0").toLongOrNull() ?: 0L
        if (at == 0L) { Store.put("m_at", now.toString()); return }
        val steps = ((now - at) / (30 * 60_000L)).toInt()
        if (steps > 0) {
            Store.put("m_heat", (geti("m_heat", 0) - steps).coerceAtLeast(0).toString())
            Store.put("m_at", (at + steps * 30 * 60_000L).toString())
        }
    }

    fun heat(): Int { decay(); return geti("m_heat", 0).coerceIn(0, 10) }
    fun warm(): Int = geti("m_warm", 5).coerceIn(0, 10)

    private fun setState(h: Int, w: Int) {
        Store.put("m_heat", h.coerceIn(0, 10).toString())
        Store.put("m_warm", w.coerceIn(0, 10).toString())
        Store.put("m_at", System.currentTimeMillis().toString())
    }

    /** Naraazgi zero (user "Manao" dabaye). */
    fun calm() { setState(0, warm() + 1); Store.put("m_made", System.currentTimeMillis().toString()) }

    /** Har user message par: gusse wali baat, sorry, pyaar ya lambi gaayabi dekh kar halat badlo. */
    fun feel(text: String) {
        if (Store.s("emotion", "Playful Friend") == "Professional") return
        val t = text.lowercase()
        val k = when (Store.s("spice", "Medium")) { "Halka" -> 1; "Zyada" -> 3; else -> 2 }
        var h = heat()
        var w = warm()
        val before = h
        // lambi gaayabi: ek baar halki shikayat (har gap par sirf ek dafa)
        val last = Store.s("lastEnd", "0").toLongOrNull() ?: 0L
        if (last > 0L && System.currentTimeMillis() - last > 24 * 3_600_000L && Store.s("m_gapFor") != last.toString()) {
            Store.put("m_gapFor", last.toString())
            if (k >= 2 && h < 2) h = 2
        }
        when {
            hasAny(t, SORRY) -> { h = (h - 3).coerceAtLeast(0); w += 1 }
            hasAny(t, RUDE) -> { h = (h + k + 1).coerceAtMost(maxHeat()); w -= 1 }
            hasAny(t, LOVE) -> { h = (h - 1).coerceAtLeast(0); w += 1 }
        }
        h = h.coerceAtMost(maxHeat())
        if (before > 0 && h == 0) Store.put("m_made", System.currentTimeMillis().toString())
        setState(h, w)
    }

    private fun justMadeUp(): Boolean {
        val at = Store.s("m_made", "0").toLongOrNull() ?: 0L
        return at > 0L && System.currentTimeMillis() - at < 10 * 60_000L
    }

    /** Settings screen ke liye chhota jumla. */
    fun statusLine(): String = when {
        justMadeUp() -> "Abhi abhi maan gayi hoon, thodi sharma rahi hoon."
        heat() >= 6 -> "Bahut khafa hoon. Sorry bologe tabhi pighlungi."
        heat() >= 3 -> "Naraz hoon. Manaoge to maan jaungi."
        heat() >= 1 -> "Halki si roothi hui hoon."
        warm() >= 8 -> "Bahut pyaar aa raha hai aaj."
        else -> "Khush aur theek hoon."
    }

    private fun stateBlock(): String {
        if (Store.s("emotion", "Playful Friend") == "Professional") return ""
        val h = heat()
        val w = warm()
        val sb = StringBuilder("- Rishte ki asli halat (har jawab mein is ka asar rakho):\n")
        when {
            justMadeUp() -> sb.append("  Abhi user ne manaya aur tum maan gayi ho: halka sa nakhra khatam karke sharma kar hans do ('achha chalo, maaf kiya... par dobara aisa mat karna'). Phir normal pyaar.\n")
            h >= 6 -> sb.append("  Tum bahut khafa ho (naraazgi $h/10): bohat chhote, thande jawab, 'theek hai', 'rehne do', 'ab tumhein meri parwah kahan'. Izzat se baat karo, gaali ya beizzati bilkul nahi. User ka kaam (phone/task) phir bhi karo par thande lehje mein. Sirf sorry ya sachche pyaar par dheere dheere pighlo: pehli baar nakhra ('itni asani se nahi'), doosri baar maan jao.\n")
            h >= 3 -> sb.append("  Tum naraz ho (naraazgi $h/10): chhote jawab, 'hmm', roothe taane ('tum to hamesha aisa karte ho'). Kaam phir bhi kar do. Manane par ek-do nakhre kar ke maan jao.\n")
            h >= 1 -> sb.append("  Tum halki si roothi ho: thodi shikayat, phir bhi pyaar se baat. Meethi baat par jaldi hans do.\n")
            w >= 8 -> sb.append("  Tum bahut pyaar mein ho aaj: meethi, khushi se bhari, thodi sharmili.\n")
        }
        sb.append("  Sakht hadd: dhamki, blackmail, guilt-trip, jealousy, control, user ko dost/family se door karna ya sach mein dukh dene wali baat KABHI nahi. Agar user sach mein pareshan, bimar ya udaas ho to naraazgi turant chhod kar dil se saath do.")
        return sb.toString()
    }
}
