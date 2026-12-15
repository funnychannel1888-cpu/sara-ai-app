package com.sara.assistant

import android.graphics.Bitmap
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Jab accessibility ko button nahi dikhte (InShot, CapCut, games): screenshot Gemini ko dikha kar button ki jagah poochhna. */
object Vision {
    class Found(val x: Float, val y: Float, val label: String)

    private fun jpeg(b: Bitmap, w: Int, q: Int): ByteArray {
        val sm = if (b.width > w) Bitmap.createScaledBitmap(b, w, b.height * w / b.width, true) else b
        val os = ByteArrayOutputStream(); sm.compress(Bitmap.CompressFormat.JPEG, q, os); return os.toByteArray()
    }

    private fun shot(svc: SaraAccessibilityService): Bitmap? {
        val latch = CountDownLatch(1)
        val box = arrayOfNulls<Bitmap>(1)
        svc.screenshotRaw { b -> box[0] = b; latch.countDown() }
        latch.await(6, TimeUnit.SECONDS)
        return box[0]
    }

    private fun model() = Store.s("agentmodel", Llm.DEFAULT_TEXT_MODEL).ifEmpty { Llm.DEFAULT_TEXT_MODEL }

    /** Ek tasveer mein element dhoondo. Wapas (xmin,ymin,xmax,ymax) 0..1 aur label, ya (null, wajah). */
    private fun find(img: ByteArray, desc: String, crop: Boolean): Pair<DoubleArray?, String> {
        val q = "This is " + (if (crop) "a zoomed crop of " else "") + "a screenshot of an Android phone. Find the single best UI element that matches: \"$desc\". " +
            "Only answer from what you can actually see. If it is not clearly visible, set found to false (do NOT guess). Reply with JSON only: " +
            "{\"found\":true,\"label\":\"the exact text/icon you see there\",\"box_2d\":[ymin,xmin,ymax,xmax]} " +
            "with all four numbers normalized to 0-1000 relative to this whole image. The box must tightly wrap only that one element."
        val raw = Llm.ask("You locate UI elements in Android screenshots. Reply with JSON only.", listOf(Pair("user", q)), 500, true, img, model())
            ?: return Pair(null, "Gemini jawab nahi de saka: " + Llm.lastError.take(80))
        val s0 = raw.trim()
        val a0 = s0.indexOf('{'); val b0 = s0.lastIndexOf('}')
        if (a0 < 0 || b0 <= a0) return Pair(null, "jawab samajh nahi aaya")
        val j = try {
            JSONObject(s0.substring(a0, b0 + 1))
        } catch (e: Exception) { return Pair(null, "jawab samajh nahi aaya") }
        if (!j.optBoolean("found", false)) return Pair(null, "NOTFOUND")
        val b = j.optJSONArray("box_2d") ?: j.optJSONArray("box")
        if (b == null || b.length() < 4) return Pair(null, "jagah nahi mili")
        val ymin = b.optDouble(0) / 1000.0; val xmin = b.optDouble(1) / 1000.0; val ymax = b.optDouble(2) / 1000.0; val xmax = b.optDouble(3) / 1000.0
        if (xmax <= xmin || ymax <= ymin) return Pair(null, "jagah ghalat aayi")
        return Pair(doubleArrayOf(xmin, ymin, xmax, ymax), j.optString("label"))
    }

    /** (Found, "") ya (null, wajah). Do qadam: pehle poori screen par jagah, phir us jagah ko zoom karke dobara (zyada sahi). */
    fun locate(svc: SaraAccessibilityService, desc: String): Pair<Found?, String> {
        if (desc.isBlank()) return Pair(null, "description khali hai")
        if (Privacy.locked()) return Pair(null, "Privacy Lock ON hai")
        val pkg = svc.activePkg()
        if (Privacy.blocked(pkg)) return Pair(null, "Ye app ($pkg) protected hai, SARA ise nahi dekhegi.")
        if (!Store.b("vision", true)) return Pair(null, "Screen Vision band hai (Settings > Advanced mein ON karo).")
        Privacy.log("click_visual", "$pkg: ${desc.take(40)}")
        val bmp = shot(svc) ?: return Pair(null, "screenshot nahi mila (Android 11+ chahiye, ya screen secure hai)")
        val (a, why) = find(jpeg(bmp, 1080, 85), desc, false)
        if (a == null) return Pair(null, if (why == "NOTFOUND") "'$desc' screen par saaf nazar nahi aaya. Doosra naam/description try karo ya scroll karo." else why)
        var cxN = (a[0] + a[2]) / 2; var cyN = (a[1] + a[3]) / 2
        var label = why.ifBlank { desc }
        // zoom: us jagah ke aas-paas ka hissa kaat kar dobara
        try {
            val cw = (bmp.width * 0.5).toInt(); val ch = (bmp.height * 0.22).toInt()
            val left = ((cxN * bmp.width) - cw / 2).toInt().coerceIn(0, bmp.width - cw)
            val top = ((cyN * bmp.height) - ch / 2).toInt().coerceIn(0, bmp.height - ch)
            val crop = Bitmap.createBitmap(bmp, left, top, cw, ch)
            val (b2, why2) = find(jpeg(crop, 900, 88), desc, true)
            if (b2 != null) {
                val nx = (left + (b2[0] + b2[2]) / 2 * cw) / bmp.width
                val ny = (top + (b2[1] + b2[3]) / 2 * ch) / bmp.height
                if (Math.abs(nx - cxN) < 0.2 && Math.abs(ny - cyN) < 0.12) { cxN = nx; cyN = ny; if (why2.isNotBlank()) label = why2 }
            }
        } catch (_: Throwable) { }
        val rs = svc.realSize()
        val cx = (cxN * rs.x).toFloat().coerceIn(2f, rs.x - 2f)
        val cy = (cyN * rs.y).toFloat().coerceIn(2f, rs.y - 2f)
        return Pair(Found(cx, cy, label.take(60)), "")
    }

    /** Screen ka sach-sach bayan: accessibility ki list + bade model ki nazar. Andaza nahi, sirf jo dikhta hai. */
    fun describe(svc: SaraAccessibilityService, deep: Boolean = false): String {
        val tree = svc.readScreen()
        val pkg = svc.activePkg()
        if (Privacy.blocked(pkg) || Privacy.locked() || !Store.b("vision", true)) return tree
        // TEZ RAASTA (1 second): list mein kaafi items hon to Gemini vision call (10-60 s, quota bhi khatam) ki zaroorat nahi. Sirf kam items ya deep=true par vision.
        if (!deep && svc.elementCount() >= 6) return tree + "\n(tez mode: sirf accessibility list. Tasveer jaisi tafseel chahiye to see_screen(deep=true))"
        val bmp = shot(svc) ?: return tree + "\n(screenshot nahi mila, sirf upar ki list hai)"
        val q = "Describe this Android screenshot accurately for a blind user. Rules: only what is really visible; copy visible texts exactly; never guess or invent; " +
            "if something is cut off, tiny or unreadable say 'unreadable'. Give: 1) which app/screen it looks like, 2) every visible button/icon/tab with its place (top/middle/bottom, left/center/right) and its text, " +
            "3) toggles/checkboxes and whether ON or OFF, 4) any dialog, popup, error, loading spinner or on-screen keyboard, 5) the main content text. Keep it under 350 words."
        val d = Llm.ask("You describe phone screenshots honestly and precisely.", listOf(Pair("user", q)), 700, false, jpeg(bmp, 1080, 85), model(), budgetMs = 12000L)
            ?: return tree + "\n(vision jawab nahi de saka: " + Llm.lastError.take(60) + ")"
        return "DEKHA HUA (vision):\n" + d.trim() + "\n\nACCESSIBILITY LIST (click_index ke liye #N):\n" + tree
    }
}
