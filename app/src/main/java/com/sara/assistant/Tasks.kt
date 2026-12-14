package com.sara.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Task system: user ek bada kaam deta hai ("YouTube channel banao", "TikTok par video upload karo"),
 * SARA khud screen padh kar step-by-step phone chalati hai jab tak kaam poora na ho.
 * Gemini (text) har step mein agla action chunta hai; action Actions.run se chalta hai.
 */
object Tasks {
    class Task(val id: Long, val goal: String, var status: String, var summary: String,
               val start: Long, var end: Long, val steps: ArrayList<String>)

    @Volatile var current: Task? = null
    @Volatile var listener: (() -> Unit)? = null
    @Volatile private var stopFlag = false
    @Volatile private var paused = false
    @Volatile private var userPause = false
    @Volatile private var thread: Thread? = null
    private val notes = ArrayList<String>()
    private const val MAX_STEPS = 90

    val running: Boolean get() = thread?.isAlive == true

    private fun file() = File(Store.dir(), "tasks.json")

    fun history(): List<Task> {
        val out = ArrayList<Task>()
        try {
            val a = JSONArray(file().readText())
            for (i in a.length() - 1 downTo 0) {
                val o = a.getJSONObject(i)
                val st = ArrayList<String>()
                val sa = o.optJSONArray("steps")
                if (sa != null) for (k in 0 until sa.length()) st.add(sa.optString(k))
                out.add(Task(o.optLong("id"), o.optString("goal"), o.optString("status"), o.optString("summary"),
                    o.optLong("start"), o.optLong("end"), st))
            }
        } catch (e: Exception) { }
        return out
    }

    @Synchronized private fun saveTask(t: Task) {
        try {
            val a = try { JSONArray(file().readText()) } catch (e: Exception) { JSONArray() }
            val n = JSONArray()
            for (i in 0 until a.length()) if (a.getJSONObject(i).optLong("id") != t.id) n.put(a.get(i))
            val st = JSONArray()
            for (s in t.steps.takeLast(120)) st.put(s)
            n.put(JSONObject().put("id", t.id).put("goal", t.goal).put("status", t.status).put("summary", t.summary)
                .put("start", t.start).put("end", t.end).put("steps", st))
            val m = JSONArray()
            for (i in maxOf(0, n.length() - 30) until n.length()) m.put(n.get(i))
            file().writeText(m.toString())
        } catch (e: Exception) { }
    }

    fun deleteAll() { try { file().delete() } catch (e: Exception) { } }

    private fun changed() { try { listener?.invoke() } catch (e: Exception) { } }

    private fun addStep(t: Task, s: String) {
        synchronized(t.steps) { t.steps.add(s.take(300)); while (t.steps.size > 150) t.steps.removeAt(0) }
        changed()
        updateNote(t)
    }

    // ---------------- control ----------------
    fun start(ctx: Context, goal: String): String {
        val g = goal.trim()
        if (g.isEmpty()) return "task khali hai"
        if (running) return "Pehle se ek task chal raha hai: ${current?.goal?.take(60)}. Pehle usse roko ya khatam hone do."
        if (SaraAccessibilityService.inst == null) return "Phone control (Accessibility) OFF hai. Settings > Permissions se ON karo."
        if (Store.s("key").isBlank()) return "Pehle Gemini API key daalo"
        val app = ctx.applicationContext
        val t = Task(System.currentTimeMillis(), g, "running", "", System.currentTimeMillis(), 0L, ArrayList())
        current = t
        stopFlag = false; paused = false; userPause = false
        synchronized(notes) { notes.clear() }
        saveTask(t)
        Memory.journal("task", "shuru: $g")
        try { app.startForegroundService(Intent(app, TaskService::class.java)) } catch (e: Exception) { Brain.logd("task service: ${e.message}") }
        val th = Thread { try { loop(app, t) } catch (e: Throwable) { finish(app, t, "failed", "error: ${e.message ?: e.javaClass.simpleName}") } }
        thread = th
        th.start()
        changed()
        return "Task shuru ho gaya: $g. Main background mein karti rahungi; phone ko haath mat lagana jab tak zaroori na ho."
    }

    fun stop() { stopFlag = true; paused = false; userPause = false }

    /** Dashboard ka Pause button: task agle step par ruk jata hai (Resume se chalta hai). */
    fun pause() { if (running) { userPause = true; changed() } }
    val isUserPaused: Boolean get() = userPause
    fun maxSteps(): Int = MAX_STEPS

    fun resume() { paused = false; userPause = false; changed() }

    fun statusText(): String {
        val t = current ?: return "koi task nahi chal raha"
        val last = synchronized(t.steps) { t.steps.takeLast(4).joinToString("\n") }
        return "Task: ${t.goal}\nStatus: ${t.status}${if (t.summary.isNotBlank()) " - " + t.summary else ""}\nAakhri steps:\n$last"
    }

    private fun finish(ctx: Context, t: Task, status: String, summary: String) {
        t.status = status; t.summary = summary; t.end = System.currentTimeMillis()
        saveTask(t)
        Memory.journal("task", "$status: ${t.goal} - $summary")
        thread = null
        changed()
        notifyUser(ctx, if (status == "done") "Task poora hua" else "Task ruka", t.goal + "\n" + summary)
        Brain.tell("[Task update] Task '${t.goal.take(80)}' $status. $summary . User ko chhota sa batao." + (if (Store.b("autothink", true)) " Phir socho agla munasib qadam kya ho sakta hai, ek chhoti raay do aur ijazat maango; bina 'haan' ke kuch mat karo." else ""))
        try { ctx.stopService(Intent(ctx, TaskService::class.java)) } catch (e: Exception) { }
    }

    // ---------------- notifications ----------------
    private fun nm(ctx: Context): NotificationManager {
        val m = ctx.getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel("sara_task", "SARA tasks", NotificationManager.IMPORTANCE_HIGH))
        return m
    }

    private fun notifyUser(ctx: Context, title: String, text: String) {
        try {
            val n = Notification.Builder(ctx, "sara_task").setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title).setContentText(text.take(100))
                .setStyle(Notification.BigTextStyle().bigText(text.take(600))).setAutoCancel(true).build()
            nm(ctx).notify(7001, n)
        } catch (e: Exception) { }
    }

    private fun updateNote(t: Task) { TaskService.update(t.goal.take(60), synchronized(t.steps) { t.steps.lastOrNull() ?: "" }) }

    // ---------------- agent loop ----------------
    private fun system(): String {
        val me = Store.s("user").ifEmpty { "user" }
        val facts = if (Store.b("memory", true)) Store.facts().takeLast(40).joinToString("\n") { "- $it" } else ""
        val ask = if (Store.b("taskconfirm", true))
            "FINAL PUBLISH RULE: Public ya na-wapas-hone wali aakhri action (Post, Publish, Upload, Create channel, Send, Submit, Save changes) dabane se PEHLE ek baar need_user se poochho ('X kar doon?') aur resume ke baad hi dabao. Us ke baad dobara mat poochho."
        else "User ne final confirm band kiya hai: publish/post/upload seedha kar sakti ho."
        return """You are SARA's task agent. You operate an Android phone for $me through an accessibility tool. You work step by step toward the GOAL.
Each turn you receive: GOAL, NOTES, recent STEP history and the current SCREEN as a numbered list ("#N [kind] text @x,y"). Answer with ONE JSON object only:
{"thought":"short reason","action":"<name>","args":{...}}
ACTIONS:
- open_app {name} - open an installed app by label (YouTube, TikTok, CapCut, ChatGPT, Claude, Chrome, Gallery, Play Store...)
- read_screen {} - re-read the screen (you already get it every turn; use after wait)
- click_index {index} - click item #N of the CURRENT screen list (preferred)
- click_text {text} - click by visible text; long_press {text}
- type_text {text, replace?, submit?} - type into the focused/visible input field (focus it first with click_index)
- scroll {direction: up|down|left|right}; swipe {direction}; tap {x,y 0..1}; press_key {key: back|home|recents|enter|notifications}
- wait {seconds} (max 15) - for loading
- open_url {url}; web_search {query}
- ask_ai_app {app, prompt, wait_seconds?} - ask ChatGPT/Claude/Gemini app (types prompt, sends, returns screen text of the answer)
- make_image {kind: logo|banner, title, subtitle?, prompt?} - create a logo (square) or banner image, saved to gallery Pictures/SARA
- list_media {kind: video|image, limit?, oldest_first?} - list gallery files (name/date/duration) so you can pick the right one
- install_app {name} - open Play Store search for an app; then click "Install", wait, and check with app_installed
- app_installed {name}
- recall {query} - search SARA's saved memory/chats/journal
- click_visual {description} - tap a button by looking at a screenshot (use when the screen list has few items or a click did not change anything)
- list_websites {}, read_website {name?}, update_website {name, html}, patch_website {name, find, replace}, site_add_image {name, prompt?, source?}, create_app {name, html?}, build_apk {name}
- build_project {goal, name?, backend?} - BIG multi-page website/web app/admin panel built in background (use for any serious site/app); improve_project {name, request?} - change/fix such a project; project_status; stop_project
- build_native_app {goal, name?} - real Android APK app built via Termux gradle (30-90 min); fix_native_app {name, request?} - features/bugs/crash of such an app
- create_website {name, html} - build a website: name + COMPLETE single-file HTML (inline CSS/JS); saved, opened in Chrome via local server, copied to Termux
- termux_run {command} - run a command in Termux (read-only commands at once, others need user approval)
- copy_text {text}
- note {text} - save a fact for later steps (names, hashtags, chosen file, handle)
- look {} - next turn you also get a screenshot (use when the screen list is empty/unclear)
- need_user {message} - pause and ask the user for help (login, captcha, OTP, phone verification, payment, permission dialogs you cannot pass, or the final-confirm rule)
- done {summary} - goal fully achieved; fail {reason} - impossible even with help
RULES:
- One action per turn. Use the CURRENT screen numbers only; after any action the screen changes.
- Never type passwords, PINs, OTP, card numbers. Never pay or buy. If a login, captcha or verification appears, use need_user.
- If an app is not installed: install_app, wait, click Install, poll app_installed (wait 10s between), then open_app.
- Action results beginning with NAHI hua or WARNING mean the click did NOT work: never assume it did. Use click_visual or another way.
- If you repeat the same action without progress twice, try another way (scroll, other button, back, different text).
- Dismiss harmless popups (Not now, Skip, Later, Allow notifications = Not now). Allow media access if needed for the task.
- Keep text user-facing in the user's language (Urdu/Hinglish ok). Captions, titles and hashtags should fit the content.
- $ask
PLAYBOOKS (adapt to what the screen really shows; labels vary by app version/language):
* YouTube channel: open YouTube -> tap You/profile icon (bottom right) -> if no channel: "Create channel" -> enter channel name (and handle if asked) -> Create. Then branding: open "YouTube Studio" app (or YouTube > profile > Your channel > Edit/pencil) -> Customization/Branding -> change Profile picture with the logo and Banner image from gallery (picker: Photos/Recent, choose the newest picture named like <name>_logo / <name>_banner) -> Save/Done. First: pick channel name (from goal, else ask_ai_app ChatGPT or invent a short fitting name), note it. Logo/banner: if the user wants ChatGPT, try ask_ai_app ChatGPT with an image-generation prompt and save the image via its download/save button; otherwise (or if that fails) use make_image logo and banner with a good prompt.
* TikTok upload: open TikTok -> "+" (Create) at bottom centre -> Upload -> choose the video (use list_media video; "first/pehli video" = oldest_first, otherwise newest) -> Next -> Next -> write description with 5-8 fitting hashtags (type_text) -> check privacy -> Post (see final confirm rule).
* YouTube/Instagram/Facebook upload: same idea - Create/+ -> pick video from gallery -> title/description/hashtags -> publish.
* Video editing (CapCut by default; if the user names another app use that): ensure installed (install_app if not) -> open -> New project -> pick the video(s) via gallery picker -> Add -> then use bottom toolbar: Captions/Text -> Auto captions (generate, pick language) ; Filters -> choose a fitting filter ; Effects/Adjust if useful ; Audio/Sounds only if asked or clearly useful ; trim bad parts with Split/Delete when asked -> Export (1080p) -> wait until export finished and note the saved file. Re-read the toolbar labels each step; scroll the bottom toolbar sideways to find tools.
* Any other app task: open the app, explore with read_screen, act step by step.
$me's saved facts:
$facts"""
    }

    private fun parse(raw: String): JSONObject? {
        var s = raw.trim()
        if (s.startsWith("```")) s = s.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val a = s.indexOf('{')
        val b = s.lastIndexOf('}')
        if (a < 0 || b <= a) return null
        return try { JSONObject(s.substring(a, b + 1)) } catch (e: Exception) { null }
    }

    private fun runAction(ctx: Context, name: String, args: JSONObject): String {
        val latch = CountDownLatch(1)
        val res = arrayOf("")
        try {
            Actions.run(ctx, name, args) { r -> res[0] = r; latch.countDown() }
        } catch (e: Throwable) { return "error: ${e.message}" }
        if (!latch.await(150, TimeUnit.SECONDS)) return "action ne bahut der laga di (timeout)"
        return res[0]
    }

    private fun shot(svc: SaraAccessibilityService): ByteArray? {
        val latch = CountDownLatch(1)
        val res = arrayOfNulls<ByteArray>(1)
        svc.screenshotBytes { b -> res[0] = b; latch.countDown() }
        latch.await(6, TimeUnit.SECONDS)
        return res[0]
    }

    private fun sleep(ms: Long) { try { Thread.sleep(ms) } catch (e: InterruptedException) { } }

    private fun waitUser(ctx: Context, t: Task, msg: String): Boolean {
        t.status = "paused"; t.summary = msg
        saveTask(t); changed()
        addStep(t, "MADAD CHAHIYE: $msg")
        notifyUser(ctx, "SARA ko madad chahiye", msg)
        Brain.tell("[Task update] Task rukha hua hai, user ki madad chahiye: $msg . User ko batao aur kaho ke kaam hone par Tasks screen mein Resume dabaye.")
        paused = true
        val end = System.currentTimeMillis() + 20 * 60_000L
        while (paused && !stopFlag && System.currentTimeMillis() < end) sleep(700)
        if (stopFlag || paused) { paused = false; return false }
        t.status = "running"; t.summary = ""
        saveTask(t); changed()
        return true
    }

    private fun loop(ctx: Context, t: Task) {
        val hist = ArrayList<String>()
        var needLook = false
        var lastSig = ""
        var same = 0
        var badLlm = 0
        var blankScreen = 0
        for (step in 1..MAX_STEPS) {
            if (stopFlag) { finish(ctx, t, "stopped", "user ne roka"); return }
            if (userPause) {
                t.status = "paused"; t.summary = "Pause (dashboard se)"
                saveTask(t); changed()
                while (userPause && !stopFlag) sleep(500)
                if (stopFlag) { finish(ctx, t, "stopped", "user ne roka"); return }
                t.status = "running"; t.summary = ""
                saveTask(t); changed()
            }
            val svc = SaraAccessibilityService.inst
            if (svc == null) { finish(ctx, t, "failed", "Accessibility band ho gayi"); return }
            val screen = svc.readScreen()
            if (screen.startsWith("screen padh nahi paa rahi")) {
                blankScreen++
                if (blankScreen >= 4) {
                    blankScreen = 0
                    if (!waitUser(ctx, t, "Screen nahi padh pa rahi. Phone unlock karke screen on rakho, phir Resume dabao.")) { finish(ctx, t, "stopped", "user ne roka"); return }
                } else sleep(2000)
                continue
            }
            blankScreen = 0
            val itemCount = screen.count { it == '#' }
            var img: ByteArray? = null
            if (needLook || itemCount < 8) { img = shot(svc); needLook = false }
            val noteText = synchronized(notes) { notes.joinToString("\n") }
            val user = "GOAL: ${t.goal}\nSTEP: $step/$MAX_STEPS\nNOTES:\n${noteText.ifEmpty { "(none)" }}\nRECENT STEPS:\n${hist.takeLast(10).joinToString("\n").ifEmpty { "(none)" }}\n" +
                (if (same >= 2) "WARNING: same action repeated $same times without change. Try a different approach.\n" else "") +
                "SCREEN NOW:\n$screen\nNext action JSON:"
            val model = Store.s("agentmodel", Llm.DEFAULT_TEXT_MODEL).ifEmpty { Llm.DEFAULT_TEXT_MODEL }
            val raw = Llm.ask(system(), listOf(Pair("user", user)), 1800, true, img, model)
            if (raw == null) {
                badLlm++
                addStep(t, "AI jawab nahi de saka (${Llm.lastError.take(80)}), dobara koshish")
                if (badLlm >= 5) { finish(ctx, t, "failed", "Gemini se jawab nahi aa raha: ${Llm.lastError.take(100)}"); return }
                sleep(2500L * badLlm)
                continue
            }
            val j = parse(raw)
            if (j == null) { badLlm++; addStep(t, "JSON samajh nahi aaya"); if (badLlm >= 5) { finish(ctx, t, "failed", "AI ka format kharab"); return }; continue }
            badLlm = 0
            val action = j.optString("action").trim()
            val args = j.optJSONObject("args") ?: JSONObject()
            val thought = j.optString("thought").take(120)
            when (action) {
                "done" -> { addStep(t, "$step. DONE: ${args.optString("summary")}"); finish(ctx, t, "done", args.optString("summary").ifBlank { "kaam poora" }); return }
                "fail" -> { addStep(t, "$step. FAIL: ${args.optString("reason")}"); finish(ctx, t, "failed", args.optString("reason").ifBlank { "nahi ho saka" }); return }
                "need_user" -> {
                    hist.add("$step. need_user")
                    if (!waitUser(ctx, t, args.optString("message").ifBlank { "Madad chahiye" })) { finish(ctx, t, "stopped", "user ne roka"); return }
                    same = 0
                    continue
                }
                "note" -> {
                    synchronized(notes) { notes.add(args.optString("text").take(300)) }
                    hist.add("$step. note")
                    addStep(t, "$step. note: ${args.optString("text").take(80)}")
                    continue
                }
                "look" -> { needLook = true; hist.add("$step. look"); continue }
                "" -> { addStep(t, "$step. khali action"); continue }
            }
            val sig = action + args.toString()
            same = if (sig == lastSig) same + 1 else 0
            lastSig = sig
            if (same >= 6) { finish(ctx, t, "failed", "Ek hi jagah atak gayi (${action})"); return }
            addStep(t, "$step. $action ${args.toString().take(90)}" + (if (thought.isNotEmpty()) "  # $thought" else ""))
            val result = runAction(ctx, action, args)
            hist.add("$step. $action ${args.toString().take(80)} -> ${result.take(140).replace('\n', ' ')}")
            sleep(500)
        }
        finish(ctx, t, "failed", "$MAX_STEPS step mein poora nahi hua")
    }
}
