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
}
