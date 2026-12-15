package com.sara.assistant

import android.Manifest
import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.provider.ContactsContract
import android.telephony.TelephonyManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.TimeZone

object Actions {
    private const val NOSVC = "Accessibility OFF hai. Settings > Permissions se SARA ko ON karo."
    private fun settle() = Thread.sleep(250)
    private val journaled = setOf("open_app", "whatsapp_message", "whatsapp_reply", "ask_ai_app", "open_url", "web_search",
        "install_app", "make_image", "run_task", "unlock_phone", "create_website", "update_website", "patch_website", "create_app", "build_apk", "build_project", "improve_project", "build_native_app", "fix_native_app")

    /** Worker thread par chalta hai. done() result Gemini ko bhejta hai (ek hi baar). */
    fun run(ctx: Context, name: String, a: JSONObject, done0: (String) -> Unit) {
        val done: (String) -> Unit = { r -> try { Work.result(name, r) } catch (_: Exception) { }; done0(r) }
        try { Work.tool(name, a) } catch (_: Exception) { }
        try {
            val svc = SaraAccessibilityService.inst
            Guest.guard(name)?.let { done(it); return }
            Privacy.guard(name)?.let { done(it); return }
            Privacy.record(name, a)
            if (name in journaled) Memory.journal("kaam", name + " " + a.toString().take(160))
            when (name) {
                "set_pose" -> done(Pose.set(a.optString("pose")))
                "verify_owner" -> done(Guest.verify(a.optString("word")))
                "show_guest_log" -> done(if (Guest.guestMode()) "Ye sirf owner ke liye hai." else Guest.summary())
                "copy_text" -> {
                    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("sara", a.optString("text")))
                    done("clipboard mein copy ho gaya")
                }
                "recall" -> done(Memory.search(a.optString("query")))
                "search_web" -> done(Research.quick(a.optString("query")))
                "deep_research" -> done(Research.start(ctx, a.optString("topic"), a.optString("depth")))
                "research_status" -> done(Research.status())
                "research_report" -> done(Research.report(a.optInt("part", 1)))
                "research_stop" -> done(Research.stop())
                "google_status" -> done(Google.status())
                "share_text" -> done(shareText(ctx, a.optString("text"), a.optString("title")))
                "permission_status" -> done(permissionStatus(ctx))
                "gmail_search" -> done(Google.gmailSearch(a.optString("query"), a.optInt("max", 8)))
                "gmail_read" -> done(Google.gmailRead(a.optString("id")))
                "gmail_draft" -> done(Google.gmailDraft(a.optString("to"), a.optString("subject"), a.optString("body"), a.optString("thread_id")))
                "gmail_send" -> done(Google.gmailSend(a.optString("draft_id"), a.optBoolean("user_confirmed", false)))
                "calendar_list" -> done(Google.calList(a.optInt("days", 7)))
                "calendar_create" -> done(Google.calCreate(a.optString("title"), a.optString("start"), a.optString("end"), a.optString("description"), a.optString("location")))
                "drive_search" -> done(Google.driveSearch(a.optString("query")))
                "find_on_screen" -> done(if (svc == null) NOSVC else svc.find(a.optString("text")))
                "type_in" -> done(if (svc == null) NOSVC else typeIn(svc, a.optString("field"), a.optString("text"), a.optBoolean("submit", false)))
                "scroll_read" -> done(if (svc == null) NOSVC else scrollRead(svc, a))
                "do_steps" -> done(if (svc == null) NOSVC else doSteps(ctx, svc, a.optString("steps")))
                "unlock_phone" -> done(PinVault.unlock(ctx))
                "create_website" -> done(createWebsite(ctx, a.optString("name"), a.optString("html")))
                "build_website" -> done(Studio.start(ctx, a.optString("goal"), a.optString("name"), a.optString("style")))
                "build_project" -> done(Builder.start(ctx, a.optString("goal"), a.optString("name"), a.optBoolean("backend", false)))
                "improve_project" -> done(Builder.improve(ctx, a.optString("name"), a.optString("request")))
                "build_native_app" -> done(NativeApps.start(ctx, a.optString("goal"), a.optString("name")))
                "fix_native_app" -> done(NativeApps.fix(ctx, a.optString("name"), a.optString("request")))
                "project_status" -> done(Builder.statusText())
                "stop_project" -> { Builder.stop(); done("project build rok rahi hoon") }
                "list_websites" -> done(listWebsites(ctx))
                "read_website" -> done(readWebsite(ctx, a.optString("name")))
                "update_website" -> done(updateWebsite(ctx, a.optString("name"), a.optString("html")))
                "patch_website" -> done(patchWebsite(ctx, a.optString("name"), a.optString("find"), a.optString("replace")))
                "site_add_image" -> done(siteAddImage(ctx, a.optString("name"), a.optString("prompt"), a.optString("source", "generate"), a.optString("size", "wide"), a.optInt("index", 1)))
                "create_app" -> done(createApp(ctx, a.optString("name"), a.optString("html")))
                "build_apk" -> done(buildApk(ctx, a.optString("name")))
                "click_visual" -> done(if (svc == null) NOSVC else clickVisual(svc, a.optString("description")))
                "termux_run" -> done(Termux.request(ctx, a.optString("command")))
                "ask_document" -> done(Docs.ask(ctx, a.optString("name"), a.optString("question")).removePrefix("ERR: "))
                "run_task" -> done(Tasks.start(ctx, a.optString("goal")))
                "task_status" -> done(Tasks.statusText())
                "stop_task" -> { Tasks.stop(); done("task rok rahi hoon") }
                "make_image" -> done(Img.make(ctx, a.optString("kind", "logo"), a.optString("title"), a.optString("subtitle"), a.optString("prompt")))
                "list_media" -> done(Img.listMedia(ctx, a.optString("kind", "video"), a.optInt("limit", 8), a.optBoolean("oldest_first", false)))
                "install_app" -> done(installApp(ctx, a.optString("name")))
                "app_installed" -> done(if (findPkg(ctx, a.optString("name")) != null) "haan, ${a.optString("name")} installed hai" else "nahi, ${a.optString("name")} installed nahi hai")
                "torch" -> done(torch(ctx, a.optBoolean("on", true)))
                "open_app" -> done(openApp(ctx, a.optString("name")))
                "close_app" -> done(closeApp(ctx, a.optString("name")))
                "whatsapp_message" -> done(whatsapp(ctx, a.optString("phone"), a.optString("text"), a.optBoolean("send", false)))
                "whatsapp_reply" -> done(waReply(ctx, a.optString("contact"), a.optString("text")))
                "whatsapp_read" -> done(waRead(ctx, a.optString("contact")))
                "ask_ai_app" -> done(askAi(ctx, a.optString("app"), a.optString("prompt"), a.optInt("wait_seconds", 12)))
                "open_url" -> { val r = openUrl(ctx, a.optString("url")); settle(); done(r) }
                "web_search" -> { val r = openUrl(ctx, "https://www.google.com/search?q=" + Uri.encode(a.optString("query"))); settle(); done(r) }
                "remember" -> { if (Store.b("memory", true)) { Store.addFact(a.optString("fact")); done("saved") } else done("memory off hai") }
                "read_screen" -> done(svc?.readScreen() ?: NOSVC)
                "watch_screen" -> done(if (svc == null) NOSVC else svc.watchScreen(a.optDouble("seconds", 3.0).toInt()))
                "see_screen", "analyze_screen" -> if (svc == null) done(NOSVC) else done(Vision.describe(svc, a.optBoolean("deep", false)))
                "type_text" -> done(if (svc == null) NOSVC else typeIt(svc, a.optString("text"), a.optBoolean("replace", false), a.optBoolean("submit", false)))
                "read_notifications" -> done(SaraNotificationListener.snapshot())
                "press_key" -> done(if (a.optString("key") == "lock" && !Store.b("lockauto", true)) "Screen Lock Automation OFF hai" else if (svc == null) NOSVC else { val ok = svc.pressKey(a.optString("key")); settle(); if (ok) "done" else "failed" })
                "scroll" -> done(if (svc == null) NOSVC else { val ok = svc.scroll(a.optString("direction", "down")); settle(); if (ok) "scrolled" else "failed" })
                "swipe" -> done(if (svc == null) NOSVC else { val ok = svc.swipe(a.optString("direction", "up")); settle(); if (ok) "swiped" else "failed" })
                "click_text" -> done(if (svc == null) NOSVC else { val t = a.optString("text"); verified(svc, "click '$t'") { f -> svc.clickText(t, false, f) } })
                "click_index" -> done(if (svc == null) NOSVC else { val i = a.optDouble("index", 0.0).toInt(); verified(svc, "click #$i") { f -> svc.clickIndex(i, f) } })
                "long_press" -> done(if (svc == null) NOSVC else { val t = a.optString("text"); verified(svc, "long press '$t'", false) { _ -> svc.longClickText(t) } })
                "tap" -> done(if (svc == null) NOSVC else { val x = a.optDouble("x", 0.5).toFloat(); val y = a.optDouble("y", 0.5).toFloat(); verified(svc, "tap (${(x * 100).toInt()}%, ${(y * 100).toInt()}%)", true) { _ -> svc.tap(x, y) } })
                "wait" -> {
                    val ms = (a.optDouble("seconds", 1.0) * 1000).toLong().coerceIn(200L, 7000L)
                    if (svc == null) { Thread.sleep(ms); done("waited") } else {
                        val before = svc.snapFast(); val ev = svc.evCount
                        val changed = svc.waitChange(before, ev, ms)
                        done(if (changed) "screen badal gayi (intezaar khatam)" else "waited")
                    }
                }
                else -> done("unknown function")
            }
        } catch (e: Exception) { done("error: ${e.message}") }
    }

    private fun starter(ctx: Context): Context = SaraAccessibilityService.inst ?: ctx

    /** Field ka naam + text + (submit): ek hi call mein. Pehle read_screen ki zaroorat nahi. */
    private fun typeIn(svc: SaraAccessibilityService, field: String, text: String, submit: Boolean): String {
        if (text.isEmpty()) return "text do"
        if (field.isNotBlank() && !svc.focusField(field)) return "'$field' naam ka field nahi mila. find_on_screen('$field') ya read_screen se dekho."
        return typeIt(svc, text, true, submit)
    }

    private fun typeIt(svc: SaraAccessibilityService, t: String, replace: Boolean, submit: Boolean): String {
        if (t.isEmpty()) return "text khali hai"
        if (!svc.typeText(t, replace)) {
            val why = svc.lastTypeNote.ifBlank { "input field nahi mila ya app ne text nahi liya" }
            return "type NAHI hua: $why. Sahi field par pehle click_text / click_index / tap karo, phir type_text dobara; ya type_in(field, text, submit) use karo. User ko 'likh diya' mat kaho."
        }
        if (!submit) return "typed (" + svc.lastTypeNote.ifBlank { "ok" } + ")"
        Thread.sleep(120)
        return if (svc.submit()) "typed aur enter/send ho gaya" else "typed, par send button nahi mila (click_text('Send') ya press_key('enter') try karo)"
    }

    private fun torch(ctx: Context, on: Boolean): String {
        if (ctx.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            return "Torch ke liye Camera permission Settings > Permissions mein allow karo"
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            ?: return "is phone mein torch (flash) nahi mila"
        cm.setTorchMode(id, on)
        return if (on) "torch on" else "torch off"
    }

    // ---------------- apps ----------------
    private fun alias(l: String): String = when (l.trim()) {
        "واٹس ایپ", "واٹسایپ", "व्हाट्सएप" -> "WhatsApp"
        "کروم" -> "Chrome"
        "یوٹیوب" -> "YouTube"
        "کلاؤڈ", "کلاڈ", "کلود" -> "Claude"
        "چیٹ جی پی ٹی", "چیٹ جی پیٹی" -> "ChatGPT"
        "جیمنائی", "جمنی" -> "Gemini"
        else -> l.trim()
    }

    private fun findPkg(ctx: Context, label0: String): String? {
        val label = alias(label0)
        val pm = ctx.packageManager
        val l = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        val hit = l.firstOrNull { it.loadLabel(pm).toString().equals(label, true) }
            ?: l.firstOrNull { it.loadLabel(pm).toString().contains(label, true) }
            ?: l.firstOrNull { it.activityInfo.packageName.contains(label.replace(" ", ""), true) }
        return hit?.activityInfo?.packageName
    }

    /** App kholta hai, package wapas deta hai (nahi mila to null). */
    private fun launch(ctx: Context, label: String): String? {
        val pkg = findPkg(ctx, label) ?: return null
        val it = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return null
        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        starter(ctx).startActivity(it)
        return pkg
    }

    private fun waitApp(svc: SaraAccessibilityService, part: String, ms: Long): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (svc.activePkg().contains(part, true)) return true
            Thread.sleep(250)
        }
        return false
    }

    private fun openApp(ctx: Context, label: String): String {
        val pkg = launch(ctx, label) ?: return "app nahi mila: $label"
        SaraAccessibilityService.inst?.let { waitApp(it, pkg, 6000) }
        settle()
        return "$label khul gaya"
    }


    /** Android ki share sheet kholta hai: user khud app chunta hai aur Send dabata hai (kuch khud nahi bhejta) */
    private fun shareText(ctx: Context, text: String, title: String): String {
        if (text.isBlank()) return "share karne ke liye text do"
        return try {
            val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            val ch = Intent.createChooser(i, title.ifBlank { "SARA se share" }).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(ch)
            "Share sheet khul gayi. User khud app chun kar Send dabayega (maine kuch bheja nahi)."
        } catch (e: Exception) { "Share sheet nahi khul saki: ${e.message}" }
    }

    /** Asli halat (andaza nahi): kaun si permission / service on hai */
    internal fun permissionStatus(ctx: Context): String {
        fun g(p: String) = ctx.checkSelfPermission(p) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val nl = try { android.provider.Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners")?.contains(ctx.packageName) == true } catch (_: Exception) { false }
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        val sb = StringBuilder()
        sb.append("Accessibility (phone control): ").append(if (SaraAccessibilityService.inst != null) "ON" else "OFF").append('\n')
        sb.append("Notification access (WhatsApp assistant): ").append(if (nl) "ON" else "OFF").append('\n')
        sb.append("Mic: ").append(if (g(android.Manifest.permission.RECORD_AUDIO)) "ON" else "OFF").append('\n')
        sb.append("Overlay (edge glow): ").append(if (android.provider.Settings.canDrawOverlays(ctx)) "ON" else "OFF").append('\n')
        sb.append("Battery unrestricted: ").append(if (pm.isIgnoringBatteryOptimizations(ctx.packageName)) "ON" else "OFF (Hey Sara aur background kaam ke liye ON karo)").append('\n')
        sb.append("Google: ").append(if (GoogleAuth.connected()) "connected ${GoogleAuth.email()}" else "connect nahi").append('\n')
        sb.append("Hey Sara: ").append(if (WakeWord.enabled()) "ON" else "OFF")
        return sb.toString()
    }

    // ---------------- tez kaam: auto-scroll padhna aur ek call mein kai qadam ----------------
    private val lineNoise = Regex("^#\\d+\\s*|\\s@\\d+,\\d+$")

    /** Screen padho, scroll karo, dobara padho: jab tak kuch naya aaye (ya pages poore / "until" lafz mil jaye). Sab unique text ek saath. */
    private fun scrollRead(svc: SaraAccessibilityService, a: JSONObject): String = svc.watching { scrollReadInner(svc, a) }

    private fun scrollReadInner(svc: SaraAccessibilityService, a: JSONObject): String {
        val pages = a.optInt("pages", 6).coerceIn(1, 20)
        val dir = a.optString("direction", "down").ifBlank { "down" }
        val until = a.optString("until", "").trim()
        val seen = LinkedHashSet<String>()
        val sb = StringBuilder()
        var app = ""
        var ended = false
        var found = false
        for (i in 0 until pages) {
            val r = svc.readScreen()
            val lines = r.lines()
            if (i == 0) app = lines.firstOrNull() ?: ""
            if (r.startsWith("Ye app") || r.startsWith("screen padh nahi")) { if (sb.isEmpty()) return r; break }
            for (ln in lines.drop(2)) {
                val t = lineNoise.replace(ln.trim(), "").trim()
                if (t.isNotEmpty() && !t.startsWith("(") && seen.add(t)) sb.append(t).append('\n')
            }
            if (until.isNotEmpty() && r.contains(until, true)) { found = true; break }
            if (sb.length > 14_000) break
            if (i == pages - 1) break
            val before = svc.snapFast(); val ev = svc.evCount
            if (!svc.scroll(dir)) { ended = true; break }
            if (!svc.waitChange(before, ev, 800)) { ended = true; break }       // scroll ke baad kuch nahi badla = aakhir
        }
        val head = "$app | ${seen.size} items" + (if (found) " | '$until' mil gaya (ye screen abhi khuli hai, click_text se dabao)" else if (ended) " | aakhir tak pahunch gayi" else " | aur bhi hai (dobara scroll_read bulao)") + "\n"
        return (head + sb.toString()).take(15_000)
    }

    private val stepTools = setOf("find_on_screen", "type_in", "open_app", "click_text", "click_index", "type_text", "scroll", "swipe", "press_key", "wait", "tap", "long_press", "click_visual", "read_screen", "watch_screen")

    /** Ek hi call mein 10 tak qadam (har qadam apni jaanch ke saath). Pehli galti par ruk kar ab ki screen deti hai. */
    private fun doSteps(ctx: Context, svc: SaraAccessibilityService, raw: String): String {
        val arr = try { JSONArray(raw) } catch (e: Exception) { return "steps JSON array hona chahiye, jaise [{\"do\":\"open_app\",\"name\":\"WhatsApp\"}]" }
        if (arr.length() == 0) return "steps khali"
        val sb = StringBuilder()
        var stopped = false
        for (i in 0 until minOf(arr.length(), 10)) {
            val s = arr.optJSONObject(i) ?: continue
            val name = s.optString("do")
            if (name !in stepTools) { sb.append("${i + 1}. '$name' is call mein allowed nahi\n"); stopped = true; break }
            var res = ""
            try { run(ctx, name, s) { r -> res = r } } catch (e: Throwable) { res = "error: ${e.message}" }
            sb.append("${i + 1}. $name: ").append(res.replace('\n', ' ').take(150)).append('\n')
            if (res.startsWith("WARNING") || res.contains("NAHI hua") || res.contains("nahi mila") || res.startsWith("error") || res.contains("failed")) { stopped = true; break }
        }
        if (stopped) sb.append("RUK GAYI: aage ke qadam nahi chale. Neeche ab ki screen dekh kar khud agla qadam chuno.\n")
        sb.append("\nAb ki screen:\n").append(svc.readScreen().take(3500))
        return sb.toString()
    }

    // ---------------- click verification ----------------
    /** Aise button dobara dabana nuksan de sakta hai (send/post/pay...): inpar khud dobara click nahi. */
    private val risky = Regex("send|post|upload|pay|buy|delete|remove|submit|publish|confirm|order|bhej|\\u062d\\u0630\\u0641", RegexOption.IGNORE_CASE)

    /**
     * Click karo aur DEKHO ke screen sach mein badli. Jhoota "ho gaya" nahi.
     * Tez: accessibility event aate hi faisla (pehle har click par ~2-3 second jate the).
     * thumb=true: custom-drawn app (tap / click_visual / kam items) mein tasveer se bhi jaanch.
     */
    private fun verified(svc: SaraAccessibilityService, what: String, thumb: Boolean = false, attempt: (Boolean) -> Boolean): String {
        svc.lastClickNote = ""
        svc.lastClickPath = ""
        svc.lastClickLabel = ""
        svc.lastClickCheckable = false
        return svc.watching { verifiedInner(svc, what, thumb, attempt) }
    }

    private fun verifiedInner(svc: SaraAccessibilityService, what: String, thumb: Boolean, attempt: (Boolean) -> Boolean): String {
        val needThumb = thumb || svc.elementCount() in 1..7
        val before = if (needThumb) svc.snap() else svc.snapFast()
        val ev = svc.evCount
        val ok = attempt(false)
        if (!ok) return "$what NAHI hua: ${svc.lastClickNote.ifEmpty { "item nahi mila ya click nahi laga" }}. User ko 'ho gaya' mat kaho; read_screen karke dobara dekho."
        if (svc.waitChange(before, ev, 1500)) return "$what kiya, screen badal gayi (kaam hua). Ab read_screen se agla qadam dekho."
        // dobara sirf tab jab dobara dabana bekhatar ho (toggle / send / delete jaise button par kabhi nahi)
        if (svc.lastClickPath == "action" && !svc.lastClickCheckable && !risky.containsMatchIn(svc.lastClickLabel)) {
            val ev2 = svc.evCount
            val ok2 = attempt(true)
            if (ok2 && svc.waitChange(before, ev2, 1200)) return "$what kiya (asli ungli-tap se), screen badal gayi."
        }
        return "WARNING: $what bheja par screen NAHI badli, shayad click nahi laga ya app ko waqt chahiye. User ko 'ho gaya' mat kaho. wait(1) ke baad see_screen karo, ya click_visual(description) try karo, ya doosra text/button chuno."
    }

    private fun clickVisual(svc: SaraAccessibilityService, desc: String): String {
        val (f, err) = Vision.locate(svc, desc)
        if (f == null) return err
        svc.lastClickNote = ""
        val before = svc.snap()
        val ev = svc.evCount
        if (!svc.tapPx(f.x, f.y)) return "tap nahi chala: ${svc.lastClickNote.ifEmpty { "gesture fail" }}"
        val changed = svc.waitChange(before, ev, 1500)
        val rs = svc.realSize()
        val pos = "(${(f.x / rs.x * 100).toInt()}%, ${(f.y / rs.y * 100).toInt()}%)"
        return if (changed) "'${f.label}' par tap kiya $pos, screen badal gayi."
        else "WARNING: '${f.label}' par tap kiya $pos par screen NAHI badli. User ko 'ho gaya' mat kaho; dobara dekho."
    }

    // ---------------- websites / apps ----------------
    private fun siteReload(ctx: Context, n: String) {
        val port = Sites.ensureServer(ctx)
        if (port > 0) openUrl(ctx, Sites.url(n) + "?v=" + System.currentTimeMillis())
    }

    private fun mirror(ctx: Context, n: String, html: String): String {
        if (Privacy.locked() || !Store.b("termuxon", true) || !Termux.installed(ctx) || !Termux.permitted(ctx)) return "(Termux mein copy nahi hui: Termux ready nahi)"
        val err = Termux.putFile(ctx, "\$HOME/sara_sites/$n/index.html", html.toByteArray(Charsets.UTF_8))
        return if (err.isEmpty()) "Termux mein: ~/sara_sites/$n/index.html" else "Termux copy nahi hui: ${err.take(100)}"
    }

    /** Nayi website. Naam pehle se ho to NAYI nahi banti: update_website / patch_website se wahi badlo. */
    private fun createWebsite(ctx: Context, name: String, html: String): String {
        if (html.isBlank()) return "html khali hai"
        if (html.length > 150_000) return "HTML bahut bara hai (150 KB se kam chahiye)"
        val n = Sites.clean(name)
        if (Sites.read(ctx, n) != null) return "Website '$n' pehle se maujood hai. Naya mat banao: usi ko badalne ke liye read_website phir update_website ya patch_website use karo."
        try { Sites.save(ctx, n, html) } catch (e: Exception) { return "file save nahi hui: ${e.message}" }
        val sb = StringBuilder("Website '$n' ban gayi.\nAsli file (SARA ke andar): sites/$n/index.html\n")
        val pub = Sites.savePublic(ctx, n, html)
        if (pub.isNotEmpty()) sb.append("Files app mein: $pub\n")
        sb.append(mirror(ctx, n, html)).append('\n')
        val port = Sites.ensureServer(ctx)
        if (port > 0) {
            openUrl(ctx, Sites.url(n))
            sb.append("Chrome mein khola: ${Sites.url(n)} (server SARA ke andar chalta hai)")
        } else sb.append("Local server start nahi hua; Files app se Documents/SARA/$n.html kholo.")
        Memory.journal("kaam", "website bani: $n")
        return sb.toString()
    }

    private fun listWebsites(ctx: Context): String {
        val l = Sites.list(ctx)
        if (l.isEmpty()) return "abhi koi website nahi hai"
        val f = java.text.SimpleDateFormat("dd MMM HH:mm", java.util.Locale.getDefault())
        return l.joinToString("\n") { d ->
            val imgs = File(d, "images").listFiles()?.size ?: 0
            "${d.name} | ${f.format(java.util.Date(d.lastModified()))} | images: $imgs | app(PWA): ${if (File(d, "manifest.webmanifest").exists()) "haan" else "nahi"}"
        }
    }

    private fun readWebsite(ctx: Context, name: String): String {
        val n = Sites.resolve(ctx, name) ?: return "website nahi mili. list_websites se naam dekho."
        val h = Sites.read(ctx, n) ?: return "website '$n' ki file nahi mili"
        return "Website '$n' ka HTML (isi ko badalna hai, nayi mat banao):\n" + h.take(60_000)
    }

    private fun updateWebsite(ctx: Context, name: String, html: String): String {
        if (html.isBlank()) return "html khali hai"
        if (html.length > 150_000) return "HTML bahut bara hai (150 KB se kam chahiye)"
        val n = Sites.resolve(ctx, name) ?: return "website nahi mili. list_websites dekho; nayi banani ho to create_website."
        Sites.update(ctx, n, html)?.let { return it }
        Sites.savePublic(ctx, n, html)
        val m = mirror(ctx, n, html)
        if (File(File(Sites.dir(ctx), n), "manifest.webmanifest").exists()) Sites.makePwa(ctx, n, n)
        siteReload(ctx, n)
        Memory.journal("kaam", "website update: $n")
        return "Website '$n' wahi update ho gayi (nayi nahi bani; purani copy index.prev.html mein). $m. Chrome mein dobara khol di: ${Sites.url(n)}"
    }

    private fun patchWebsite(ctx: Context, name: String, find: String, repl: String): String {
        val n = Sites.resolve(ctx, name) ?: return "website nahi mili. list_websites dekho."
        val r = Sites.patch(ctx, n, find, repl)
        if (r != "OK") return r
        val html = Sites.read(ctx, n) ?: ""
        mirror(ctx, n, html)
        siteReload(ctx, n)
        Memory.journal("kaam", "website patch: $n")
        return "Website '$n' mein badlav ho gaya (wahi website). Chrome mein dobara khol di."
    }

    private fun siteAddImage(ctx: Context, name: String, prompt: String, source: String, size: String, index: Int): String {
        val n = Sites.resolve(ctx, name) ?: return "website nahi mili. Pehle create_website."
        val (w, h) = when (size.lowercase()) { "square" -> Pair(1024, 1024); "tall" -> Pair(720, 1280); else -> Pair(1280, 720) }
        val bmp: android.graphics.Bitmap
        val how: String
        if (source.equals("gallery", true)) {
            if (Privacy.locked()) return "Privacy Lock ON hai"
            bmp = Img.galleryImage(ctx, index) ?: return "gallery se tasveer nahi mili (Gallery permission ya khali gallery)"
            how = "gallery ki tasveer #$index"
        } else {
            val g = if (prompt.isNotBlank()) Img.generate(prompt, w, h) else null
            bmp = g ?: Img.fallback(prompt.ifBlank { n }, w, h)
            how = if (g != null) "AI se bani tasveer" else "SARA ka apna design (AI image nahi chali)"
        }
        val rel = Sites.saveImage(ctx, n, bmp, prompt.ifBlank { "img" })
        Memory.journal("kaam", "site image: $n $rel")
        return "Tasveer website '$n' mein jud gayi ($how): $rel. Ab update_website ya patch_website se HTML mein <img src=\"$rel\" alt=\"...\"> lagao (wahi website)."
    }

    /** Website ko installable app (PWA) banana. HTML diya ho to pehle wahi website update. */
    private fun createApp(ctx: Context, name: String, html: String): String {
        var n = Sites.resolve(ctx, name)
        if (n == null) {
            if (html.isBlank()) return "website nahi mili aur html bhi nahi diya"
            val r = createWebsite(ctx, name, html)
            n = Sites.resolve(ctx, name) ?: return r
        } else if (html.isNotBlank()) {
            Sites.update(ctx, n, html)?.let { return it }
        }
        Sites.makePwa(ctx, n, n)
        val h = Sites.read(ctx, n) ?: ""
        mirror(ctx, n, h)
        siteReload(ctx, n)
        Memory.journal("kaam", "app (PWA) bani: $n")
        return "'$n' ab installable app hai (PWA). Chrome menu (teen nuqte) > 'Install app' ya 'Add to Home screen' dabao, to home screen par icon aa jayega. Pehli baar SARA chalti ho; baad mein offline bhi khulegi. Asli APK chahiye to build_apk('$n')."
    }

    /** Website ko asli APK banana: project Termux mein jata hai aur terminal mein build chalti hai. */
    private fun buildApk(ctx: Context, name: String): String {
        val n = Sites.resolve(ctx, name) ?: return "website nahi mili. list_websites dekho."
        if (!Store.b("termuxon", true) || !Termux.installed(ctx) || !Termux.permitted(ctx))
            return "Termux ready nahi (Settings > Phone & Messaging > Termux mein setup karo)."
        val id = ApkBuilder.idOf(n)
        val zip = ApkBuilder.buildZip(ctx, n, n) ?: return "website bahut bari hai (3 MB se kam chahiye)"
        val err = Termux.putFile(ctx, "\$HOME/sara_apps/$id/p.zip", zip)
        if (err.isNotEmpty()) return "Termux ko files nahi bhej saki: ${err.take(120)}"
        Termux.run(ctx, "cd \"\$HOME/sara_apps/$id\" && unzip -oq p.zip && rm -f p.zip && bash build_app.sh", true)
        Memory.journal("kaam", "APK build shuru: $n")
        return "APK ki build Termux ke terminal session mein shuru ho gayi (pehli baar 5-15 minute). Khatam hone par file: Downloads/$id.apk. Files app se kholkar install karo (unknown apps ki ijazat deni pad sakti hai). Termux kholkar progress dekh sakte ho."
    }

    /** Play Store mein app search kholta hai (Install button agent/user dabata hai). */
    private fun installApp(ctx: Context, label: String): String {
        if (label.isBlank()) return "app ka naam batao"
        if (findPkg(ctx, label) != null) return "$label pehle se installed hai, open_app se kholo"
        val c = starter(ctx)
        try {
            c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=" + Uri.encode(label) + "&c=apps"))
                .setPackage("com.android.vending").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/search?q=" + Uri.encode(label) + "&c=apps"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        settle()
        Thread.sleep(600)
        return "Play Store mein '$label' ki search khul gayi. read_screen karo, sahi app ka result kholo aur Install dabao; phir 10 second ke wait ke saath app_installed se check karo."
    }

    private fun closeApp(ctx: Context, label: String): String {
        val pkg = findPkg(ctx, label) ?: return "app nahi mila: $label"
        SaraAccessibilityService.inst?.home()
        (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).killBackgroundProcesses(pkg)
        return "$label band kiya"
    }

    private fun openUrl(ctx: Context, url: String): String {
        val u = if (url.startsWith("http")) url else "https://$url"
        // v9.21: LIVE BROWSER - SARA ki site dashboard ke Live Workspace card mein bhi dikhe (Chrome waisa hi khulta hai)
        try { if (Store.b("livebrowser", true)) LiveBrowser.open(u) } catch (_: Throwable) { }
        val c = starter(ctx)
        try {
            c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).setPackage("com.android.chrome").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        return "Chrome mein khola: $u"
    }

    // ---------------- AI app (ChatGPT / Claude / Gemini ...) ----------------
    private fun askAi(ctx: Context, app: String, prompt: String, waitSec: Int): String {
        val svc = SaraAccessibilityService.inst ?: return NOSVC
        if (prompt.isBlank()) return "prompt khali hai"
        val pkg = launch(ctx, app) ?: return "app nahi mila: $app"
        waitApp(svc, pkg, 7000)
        Thread.sleep(700)
        var typed = false
        for (i in 0 until 8) {
            if (svc.typeText(prompt, true)) { typed = true; break }
            Thread.sleep(400)
        }
        if (!typed) {
            for (h in listOf("Message", "Ask", "Chat", "Type", "Prompt", "Reply", "Write")) {
                if (svc.clickText(h, true)) {
                    Thread.sleep(500)
                    if (svc.typeText(prompt, true)) { typed = true; break }
                }
            }
        }
        if (!typed) return "$app mein text box nahi mila. Shayad login ya koi popup hai, read_screen karke dekho."
        Thread.sleep(250)
        var sent = false
        for (s in listOf("Send message", "Send prompt", "Send", "Submit")) {
            if (svc.clickText(s, true)) { sent = true; break }
        }
        if (!sent) sent = svc.submit()
        if (!sent) return "prompt likh diya par send button nahi mila. click_index se send dabao."
        if (waitSec <= 0) return "prompt bhej diya"
        Thread.sleep(waitSec.coerceIn(3, 40) * 1000L)
        return "prompt bhej diya. Screen par ab ye hai (jawab adhoora ho to wait karke read_screen karo):\n" + svc.readScreen()
    }

    // ---------------- WhatsApp ----------------
    private val isoCc = mapOf("PK" to "92", "IN" to "91", "AE" to "971", "SA" to "966", "GB" to "44", "US" to "1",
        "CA" to "1", "BD" to "880", "AF" to "93", "QA" to "974", "OM" to "968", "KW" to "965", "TR" to "90", "AU" to "61")

    private fun cc(ctx: Context): String {
        val s = Store.s("cc").filter { it.isDigit() }
        if (s.isNotEmpty()) return s
        try {
            val tm = ctx.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
            val c = isoCc[tm.simCountryIso.uppercase()]
            if (c != null) return c
        } catch (e: Exception) { }
        return when (TimeZone.getDefault().id) {
            "Asia/Karachi" -> "92"
            "Asia/Kolkata", "Asia/Calcutta" -> "91"
            "Asia/Dubai" -> "971"
            "Asia/Riyadh" -> "966"
            "Europe/London" -> "44"
            else -> ""
        }
    }

    private fun normalize(ctx: Context, raw: String): String? {
        val d = raw.filter { it.isDigit() }
        if (d.length < 7) return null
        if (raw.trim().startsWith("+")) return d
        if (d.startsWith("00")) return d.substring(2)
        val c = cc(ctx)
        if (d.startsWith("0")) return if (c.isNotEmpty()) c + d.substring(1) else d.trimStart('0')
        if (d.length <= 10 && c.isNotEmpty() && !d.startsWith(c)) return c + d
        return d
    }

    private fun contactNumber(ctx: Context, name: String): String? {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        val cur = ctx.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME),
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?", arrayOf("%" + name.trim() + "%"), null) ?: return null
        var first: String? = null
        cur.use {
            while (it.moveToNext()) {
                val num = it.getString(0) ?: continue
                val nm = it.getString(1) ?: ""
                if (nm.equals(name.trim(), true)) return num
                if (first == null) first = num
            }
        }
        return first
    }

    private fun resolvePhone(ctx: Context, to: String): String? {
        if (to.none { it.isLetter() }) return normalize(ctx, to)
        val n = contactNumber(ctx, to) ?: return null
        return normalize(ctx, n)
    }

    private fun openWa(ctx: Context, url: String?) {
        val c = starter(ctx)
        for (p in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            try {
                val i = if (url != null) Intent(Intent.ACTION_VIEW, Uri.parse(url)) else ctx.packageManager.getLaunchIntentForPackage(p)
                if (i == null) continue
                i.setPackage(p)
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                c.startActivity(i)
                return
            } catch (e: Exception) { }
        }
    }

    /** WhatsApp ki search se naam wali chat kholta hai (contact number na mile to). */
    private fun openChat(ctx: Context, svc: SaraAccessibilityService, name: String): Boolean {
        openWa(ctx, null)
        waitApp(svc, "whatsapp", 6000)
        Thread.sleep(500)
        var opened = false
        for (i in 0 until 3) {
            if (svc.clickText("Search", true)) {
                Thread.sleep(300)
                if (svc.typeText(name, true)) {
                    Thread.sleep(700)
                    opened = svc.clickText(name, true)
                }
            }
            if (opened) break
            svc.pressKey("back")
            Thread.sleep(400)
        }
        if (opened) Thread.sleep(400)
        return opened
    }

    private fun clickSend(svc: SaraAccessibilityService, tries: Int): Boolean {
        for (i in 0 until tries) {
            if (svc.clickText("Send", true) || svc.clickText("भेजें", true)) return true
            Thread.sleep(400)
        }
        return false
    }

    private fun whatsapp(ctx: Context, to: String, text: String, send: Boolean): String {
        val svc = SaraAccessibilityService.inst
        if (to.isBlank() || text.isBlank()) return "naam ya number aur message dono chahiye"
        // confirmation ON ho to pehle sirf draft; user ki haan ke baad send=true ke saath dobara bulao
        val draftOnly = Store.b("confirm", true) && !send
        val num = resolvePhone(ctx, to)
        if (num == null) {
            if (svc == null) return NOSVC
            if (!openChat(ctx, svc, to)) return "WhatsApp mein '$to' ki chat nahi mili. Naam ya number check karo."
            if (!svc.typeText(text, true)) return "chat khuli par message box nahi mila"
            Thread.sleep(400)
            if (draftOnly) return "draft '$to' ki chat mein likha hai, bheja nahi. User se poochho; haan kahe to whatsapp_message dobara send=true ke saath bulao."
            return if (clickSend(svc, 5)) "message bhej diya: $to" else "message likha par Send button nahi mila"
        }
        openWa(ctx, "https://wa.me/$num?text=" + Uri.encode(text))
        if (draftOnly) return "WhatsApp mein draft tayyar hai, bheja nahi. User se poochho; haan kahe to whatsapp_message dobara send=true ke saath bulao."
        if (svc == null) return "WhatsApp draft khul gaya, par khud bhejne ke liye Accessibility ON karo. User Send khud dabaye."
        return if (clickSend(svc, 14)) "message bhej diya: $to" else "WhatsApp khula par Send button nahi mila"
    }

    private fun waReply(ctx: Context, contact: String, text: String): String {
        val key = WaAuto.find(contact) ?: return "is contact ki koi recent WhatsApp notification nahi, whatsapp_message use karo"
        return if (WaAuto.send(ctx, key, text)) "jawab bhej diya: $key" else "reply fail hua, whatsapp_message use karo"
    }

    private fun waRead(ctx: Context, to: String): String {
        val svc = SaraAccessibilityService.inst ?: return NOSVC
        val num = resolvePhone(ctx, to)
        if (num != null) {
            openWa(ctx, "https://wa.me/$num")
            waitApp(svc, "whatsapp", 6000)
            Thread.sleep(600)
        } else if (!openChat(ctx, svc, to)) return "WhatsApp mein '$to' ki chat nahi mili"
        return svc.readScreen()
    }
}
