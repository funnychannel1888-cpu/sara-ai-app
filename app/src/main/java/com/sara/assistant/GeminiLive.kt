package com.sara.assistant

import android.util.Base64
import okhttp3.*
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class GeminiLive(private val key: String, private val model: String, private val voice: String,
                 private val prompt: String, private val phone: Boolean, private val vision: Boolean,
                 private val extras: Boolean, private val resume: String?,
                 private val cb: Callback) {
    interface Callback {
        fun onUserText(t: String)
        fun onSaraText(t: String)
        fun onAudio(pcm: ByteArray)
        fun onToolCall(id: String, name: String, args: JSONObject)
        fun onState(s: String)
        fun onTurnEnd()
        fun onInterrupted()
        fun onResume(handle: String)
    }

    private var ws: WebSocket? = null
    @Volatile private var dead = false

    /** p: "naam:TYPE" ya "naam:TYPE?" (optional) */
    private fun fn(name: String, desc: String, vararg p: String): JSONObject {
        val props = JSONObject(); val req = JSONArray()
        for (x in p) {
            val parts = x.split(":")
            val opt = parts[1].endsWith("?")
            props.put(parts[0], JSONObject().put("type", parts[1].removeSuffix("?")))
            if (!opt) req.put(parts[0])
        }
        val o = JSONObject().put("name", name).put("description", desc)
        if (p.isNotEmpty()) {
            val ps = JSONObject().put("type", "OBJECT").put("properties", props)
            if (req.length() > 0) ps.put("required", req)
            o.put("parameters", ps)
        }
        return o
    }

    private fun decls(): JSONArray {
        val a = JSONArray()
        a.put(fn("remember", "Save a lasting fact about the user (name, likes, family, work)", "fact:STRING"))
        a.put(fn("recall", "SARA's total long-term memory (brain): every chat, WhatsApp message received and reply sent (who/what/when), every tool action, website/app builds, tasks, documents, images, daily summaries. Analyzes in the backend and returns a ready answer. ALWAYS call this first when the user asks about anything that happened before: 'when did I say', 'what did you reply to X on WhatsApp', 'what did we do yesterday', 'do you remember'. Include names, day words and topic in the query.", "query:STRING"))
        a.put(fn("permission_status", "Real status of SARA's permissions and services (accessibility, notification access, mic, overlay, battery, Google, Hey Sara). Use before telling the user a feature is unavailable"))
        a.put(fn("share_text", "Open Android's share sheet with some text so the USER picks the app and presses send. Nothing is sent automatically", "text:STRING", "title:STRING?"))
        a.put(fn("search_web", "FAST web search done in the backend (2-5 s), returns a short sourced answer WITHOUT opening any browser. Use for facts, news, prices, definitions, 'what is / who is / latest'", "query:STRING"))
        a.put(fn("deep_research", "DEEP RESEARCH in the backend: splits the topic into many angles, searches the web in parallel, cross-checks gaps and contradictions, writes a full sourced report. Runs in the background (quick 1-2 min, deep 3-5, max 6-10). Use when the user says research / pata lagao / poori jaankari / deeply study. You will be told when it finishes", "topic:STRING", "depth:STRING?"))
        a.put(fn("research_status", "Progress of the running (or last) deep research"))
        a.put(fn("research_report", "Read the finished research report part by part (part=1,2,...) to the user", "part:INTEGER?"))
        a.put(fn("research_stop", "Stop the running deep research"))
        a.put(fn("google_status", "Is Google (Gmail, Calendar, Drive) connected? Returns the connected account"))
        if (GoogleAuth.connected()) {
            a.put(fn("gmail_search", "Search the user's Gmail (Gmail search syntax: is:unread, from:ali, subject:invoice, newer_than:2d). Returns id, sender, subject, date, snippet. Empty query = inbox", "query:STRING?", "max:INTEGER?"))
            a.put(fn("gmail_read", "Read one email in full by id (from gmail_search)", "id:STRING"))
            a.put(fn("gmail_draft", "Create an email DRAFT (does NOT send). Then read it to the user and ask for confirmation", "to:STRING", "subject:STRING", "body:STRING", "thread_id:STRING?"))
            a.put(fn("gmail_send", "Send a draft made by gmail_draft. ONLY after the user clearly said yes to sending; then user_confirmed=true", "draft_id:STRING", "user_confirmed:BOOLEAN"))
            a.put(fn("calendar_list", "List upcoming Google Calendar events for the next N days (default 7)", "days:INTEGER?"))
            a.put(fn("calendar_create", "Create a Google Calendar event. start/end local time like 2026-12-08T15:00 (end optional = +1h), or a date 2026-12-08 for all-day", "title:STRING", "start:STRING", "end:STRING?", "description:STRING?", "location:STRING?"))
            a.put(fn("drive_search", "Search the user's Google Drive files by name/content. Returns name, type, date, link", "query:STRING"))
        }
        if (!phone) return a
        a.put(fn("find_on_screen", "FAST: find a word/label on the current screen and get only the matching items (with #numbers for click_index and positions). Much cheaper than read_screen when you know what you look for", "text:STRING"))
        a.put(fn("type_in", "FAST: type text into the input field whose label/hint contains 'field' in ONE call (no read_screen needed). submit=true presses send/search/enter afterwards. Replaces the old text", "field:STRING", "text:STRING", "submit:BOOLEAN?"))
        a.put(fn("scroll_read", "FAST: auto-scroll the current screen and read everything on the way (feeds, lists, comments, emails, articles). Returns all unique text in one call. until=text to stop at when it appears", "pages:INTEGER?", "direction:STRING?", "until:STRING?"))
        a.put(fn("do_steps", "FAST: run up to 10 phone steps in ONE call. steps is a JSON array string, each item {\"do\":\"open_app|click_text|click_index|type_text|scroll|swipe|press_key|wait|tap|click_visual\", ...same arguments as that tool}. Example: [{\"do\":\"open_app\",\"name\":\"WhatsApp\"},{\"do\":\"click_text\",\"text\":\"Search\"},{\"do\":\"type_text\",\"text\":\"Ali\"}]. Stops at the first failure and returns the current screen", "steps:STRING"))
        a.put(fn("run_task", "Start a long autonomous TASK on the phone (e.g. create a YouTube channel with logo and banner, upload a video to TikTok with hashtags, edit a video in CapCut). SARA's task agent does all steps in the background by itself. Describe the full goal in detail", "goal:STRING"))
        a.put(fn("task_status", "Get progress of the running task"))
        a.put(fn("stop_task", "Stop the running task"))
        a.put(fn("make_image", "Create a logo (square) or banner (wide) image and save it to the gallery (Pictures/SARA)", "kind:STRING", "title:STRING", "subtitle:STRING?", "prompt:STRING?"))
        a.put(fn("list_media", "List recent gallery videos or images (name, date, duration)", "kind:STRING", "limit:NUMBER?", "oldest_first:BOOLEAN?"))
        if (Store.b("unlockon", false)) a.put(fn("unlock_phone", "Unlock the locked phone using the user's saved PIN/password (the user has enabled this). Never ask for or say the PIN"))
        if (Store.b("termuxon", true)) a.put(fn("termux_run", "Run a shell command in Termux. Normal commands run at once and return the real output; only dangerous ones need the user's Allow tap (then do NOT call again, wait). Returns the output", "command:STRING"))
        if (Store.b("owner_on", false)) {
            a.put(fn("verify_owner", "Check the secret word a person said to prove they are the owner. Call it whenever someone says the secret word or claims to be the owner", "word:STRING"))
            a.put(fn("show_guest_log", "Owner only: list the questions strangers asked while the owner was away", "q:STRING?"))
        }
        a.put(fn("create_website", "Create a NEW small one-page website (only if it does not exist yet; for big / multi-page / admin / app requests use build_project instead). Give a short name and the COMPLETE self-contained HTML (ONE file with inline CSS and JS, good looking, mobile friendly). SARA saves it, opens it in Chrome via a local server and copies it to Termux (~/sara_sites) and Documents/SARA. If a site with that name exists it refuses: then use read_website + update_website / patch_website", "name:STRING", "html:STRING"))
        a.put(fn("build_website", "BEST way to make a NEW website (business, shop, portfolio, landing page, restaurant, school, event, personal site). Runs in the background (2-5 min): thinks about the visitors, picks a professional design style, writes the full responsive site, checks it and publishes it. Put EVERYTHING the owner said in goal (what, for whom, pages/sections, colours, language, phone/WhatsApp, anything they like). style is optional: aurora (tech/AI/portfolio), clean (business), warm (shop/food), luxe (luxury/real estate), fresh (health/education), pop (kids/events/creative)", "goal:STRING", "name:STRING?", "style:STRING?"))
        a.put(fn("build_project", "Build a BIG, COMPLETE multi-page website / web app / admin panel (like Google AI Studio). Use this for any serious request: business site, shop, portfolio, dashboard, admin page, booking, blog, tool, 'bada app/website'. Runs in the background for 10-30 minutes: plans, researches unknown things on the web, writes every file fully with working buttons, checks and fixes its own errors (also through Termux), then publishes and opens it. Put EVERY detail the user said in goal (pages, features, colours, language, business info). backend=true adds a Node.js server in Termux with saved data", "goal:STRING", "name:STRING?", "backend:BOOLEAN?"))
        a.put(fn("improve_project", "Change, extend or FIX ERRORS of a project made by build_project (or any multi-file site): add features/pages/colours, repair broken buttons or bugs. Leave request empty to only re-check and auto-fix errors. Never use build_project again for the same project", "name:STRING", "request:STRING?"))
        a.put(fn("build_native_app", "Build a REAL native Android APP (Kotlin, installable APK) such as a video editor, converter, cutter, effects tool, notes/utility/game app. Runs 30-90 minutes in the background: writes the whole project (all files), builds it with Gradle in Termux, reads compile errors and fixes them itself, then saves the APK in Downloads and notifies. Put EVERY detail the user said in goal (all screens, features, style). Needs Termux ready. For websites use build_project instead", "goal:STRING", "name:STRING?"))
        a.put(fn("fix_native_app", "Change a native app made by build_native_app: add a feature, fix a bug, or fix a CRASH (the app writes its crash report to Downloads and SARA reads it). Rebuilds a new APK. Leave request empty after a crash or to just rebuild/fix errors", "name:STRING", "request:STRING?"))
        a.put(fn("project_status", "Progress of the running project build (phase and last steps)"))
        a.put(fn("stop_project", "Stop the running project build"))
        a.put(fn("list_websites", "List the websites/apps SARA already built (name, date, images)"))
        a.put(fn("read_website", "Read the current HTML of an existing website so you can change it. Leave name empty for the latest one", "name:STRING?"))
        a.put(fn("update_website", "REPLACE the HTML of an EXISTING website with the improved complete HTML (same site, never a new one). Use after read_website when the user wants more features, colours, layout, text", "name:STRING", "html:STRING"))
        a.put(fn("patch_website", "Small edit of an EXISTING website: replace one unique piece of text/code (find) with new text. Good for colour, text, adding an <img>", "name:STRING", "find:STRING", "replace:STRING"))
        a.put(fn("site_add_image", "Add an image file to an EXISTING website (AI generated from a prompt, or newest gallery photo). Returns images/<file> to use in <img src>", "name:STRING", "prompt:STRING?", "source:STRING?", "size:STRING?", "index:INTEGER?"))
        a.put(fn("create_app", "Turn a website into an installable APP (PWA, offline, home-screen icon). Give html only if you also want to change the site", "name:STRING", "html:STRING?"))
        a.put(fn("build_apk", "Build a real Android APK from an existing website (runs in Termux terminal, takes minutes; APK lands in Downloads)", "name:STRING"))
        a.put(fn("click_visual", "Tap a button by LOOKING at the screen (screenshot + vision). Use when read_screen shows few items (InShot, CapCut, games, custom UI) or after a click did not change the screen. description: what the button looks like / says", "description:STRING"))
        a.put(fn("ask_document", "Ask a question about the user's latest added document (PDF/text/image). Leave name empty for the latest", "question:STRING", "name:STRING?"))
        a.put(fn("install_app", "Open Play Store search to install an app by name", "name:STRING"))
        a.put(fn("app_installed", "Check if an app is installed", "name:STRING"))
        a.put(fn("torch", "Turn phone torch on or off", "on:BOOLEAN"))
        a.put(fn("open_app", "Open an app by its name and wait until it is on screen", "name:STRING"))
        a.put(fn("close_app", "Close an app by its name", "name:STRING"))
        a.put(fn("whatsapp_message", "Send a WhatsApp message to a contact NAME or a phone number. If confirmation is enabled it only prepares a draft unless send=true (use send=true only after the user said yes)", "phone:STRING", "text:STRING", "send:BOOLEAN?"))
        a.put(fn("whatsapp_reply", "Reply to a WhatsApp chat that has a recent notification, without opening WhatsApp. Use only after the user approved the text", "contact:STRING", "text:STRING"))
        a.put(fn("whatsapp_read", "Open a WhatsApp chat (contact name or number) and read the visible messages", "contact:STRING"))
        a.put(fn("ask_ai_app", "Open an AI app (ChatGPT, Claude, Gemini, Copilot, Perplexity...), type a prompt, send it, then read the answer after wait_seconds", "app:STRING", "prompt:STRING", "wait_seconds:NUMBER?"))
        a.put(fn("copy_text", "Copy text to the phone clipboard", "text:STRING"))
        a.put(fn("set_pose", "Move your on-screen character. pose: wave (when greeting/hello/bye), sit, stand, portrait (close-up of face), nod, shake (no), jump (happy), bow. Call it when the user greets you or asks you to sit/stand/etc.", "pose:STRING"))
        a.put(fn("watch_screen", "LIVE SCREEN (no screenshot): wait until the screen changes (new page/dialog/message) or up to N seconds, then return the fresh numbered screen list. Use to keep watching the screen in real time", "seconds:INTEGER?"))
        a.put(fn("see_screen", "BEST way to know what is on screen: returns a careful visual description (texts, buttons, toggles, dialogs) plus the numbered list. Call it before telling the user what is on the screen and before clicking; never guess. It is FAST (about 1 second) by default; use deep=true only when you really need a picture-level look (icons, images, custom-drawn apps)", "deep:BOOLEAN?"))
        a.put(fn("read_screen", "Read the visible screen. Every item gets a number #N usable with click_index"))
        a.put(fn("type_text", "Type text into the focused or visible input field in any app. replace=true overwrites old text, submit=true presses enter/send/search afterwards", "text:STRING", "replace:BOOLEAN?", "submit:BOOLEAN?"))
        a.put(fn("press_key", "Press: back, home, recents, notifications, quick_settings, lock, screenshot, enter", "key:STRING"))
        a.put(fn("scroll", "Scroll the current screen: direction up, down, left or right", "direction:STRING"))
        a.put(fn("swipe", "Swipe a finger on screen: up (next reel / scroll down), down, left, right", "direction:STRING"))
        a.put(fn("click_text", "Click a button or item on screen by its visible text", "text:STRING"))
        a.put(fn("click_index", "Click item number N from the last read_screen list", "index:NUMBER"))
        a.put(fn("long_press", "Long press an item by its visible text", "text:STRING"))
        a.put(fn("tap", "Tap screen at fractional position x,y between 0 and 1", "x:NUMBER", "y:NUMBER"))
        a.put(fn("wait", "Wait some seconds (max 15) for an app or page to load", "seconds:NUMBER"))
        a.put(fn("open_url", "Open a website in Chrome", "url:STRING"))
        a.put(fn("web_search", "Google search in Chrome", "query:STRING"))
        if (Store.b("msgread", false)) a.put(fn("read_notifications", "Read recent WhatsApp/SMS message notifications"))
        if (vision) a.put(fn("analyze_screen", "Take a screenshot so you can see and analyse the screen visually"))
        return a
    }

    private fun setup(): String {
        val gen = JSONObject().put("responseModalities", JSONArray().put("AUDIO"))
            .put("speechConfig", JSONObject().put("voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice))))
        val s = JSONObject().put("model", "models/$model").put("generationConfig", gen)
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt))))
            .put("inputAudioTranscription", JSONObject()).put("outputAudioTranscription", JSONObject())
            .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", decls())))
        if (extras) {
            // lambi baat-cheet ka session band na ho aur toot jaye to wahin se jaari ho
            s.put("contextWindowCompression", JSONObject().put("slidingWindow", JSONObject()))
            val sr = JSONObject()
            if (!resume.isNullOrEmpty()) sr.put("handle", resume)
            s.put("sessionResumption", sr)
        }
        return JSONObject().put("setup", s).toString()
    }

    fun connect() {
        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$key"
        val client = OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).build()
        ws = client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(w: WebSocket, r: Response) { if (!dead) w.send(setup()) }
            override fun onMessage(w: WebSocket, text: String) { if (!dead) handle(text) }
            override fun onMessage(w: WebSocket, bytes: ByteString) { if (!dead) handle(bytes.utf8()) }
            override fun onFailure(w: WebSocket, t: Throwable, r: Response?) { if (!dead) cb.onState("error: " + LiveModels.describe(t, r)) }
            override fun onClosed(w: WebSocket, code: Int, reason: String) { if (!dead) cb.onState("closed " + LiveModels.explain(code, reason).ifBlank { "code $code" }) }
        })
    }

    private fun handle(s: String) {
        try {
            val j = JSONObject(s)
            if (j.has("setupComplete")) cb.onState("ready")
            if (j.has("goAway")) cb.onState("closed goAway (session ka waqt poora, dobara jud rahi hoon)")
            j.optJSONObject("sessionResumptionUpdate")?.let { u ->
                val h = u.optString("newHandle")
                if (h.isNotEmpty() && u.optBoolean("resumable", true)) cb.onResume(h)
            }
            j.optJSONObject("serverContent")?.let { sc ->
                sc.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { ps ->
                    for (i in 0 until ps.length()) {
                        val d = ps.getJSONObject(i).optJSONObject("inlineData")?.optString("data")
                        if (!d.isNullOrEmpty()) cb.onAudio(Base64.decode(d, Base64.DEFAULT))
                    }
                }
                sc.optJSONObject("inputTranscription")?.optString("text")?.let { if (it.isNotEmpty()) cb.onUserText(it) }
                sc.optJSONObject("outputTranscription")?.optString("text")?.let { if (it.isNotEmpty()) cb.onSaraText(it) }
                if (sc.optBoolean("interrupted")) cb.onInterrupted()
                if (sc.optBoolean("turnComplete")) cb.onTurnEnd()
            }
            j.optJSONObject("toolCall")?.optJSONArray("functionCalls")?.let { fc ->
                for (i in 0 until fc.length()) {
                    val c = fc.getJSONObject(i)
                    cb.onToolCall(c.optString("id"), c.optString("name"), c.optJSONObject("args") ?: JSONObject())
                }
            }
        } catch (e: Exception) {
            // ek kharab message poori session ko na girae
        }
    }

    fun sendAudio(b: ByteArray) {
        val d = Base64.encodeToString(b, Base64.NO_WRAP)
        ws?.send("""{"realtimeInput":{"audio":{"mimeType":"audio/pcm;rate=16000","data":"$d"}}}""")
    }

    fun sendImage(b: ByteArray) {
        val d = Base64.encodeToString(b, Base64.NO_WRAP)
        ws?.send("""{"realtimeInput":{"video":{"mimeType":"image/jpeg","data":"$d"}}}""")
    }

    fun sendText(t: String) {
        ws?.send(JSONObject().put("realtimeInput", JSONObject().put("text", t)).toString())
    }

    fun sendToolResponse(id: String, name: String, result: String) {
        val r = JSONObject().put("id", id).put("name", name).put("response", JSONObject().put("result", result))
        ws?.send(JSONObject().put("toolResponse", JSONObject().put("functionResponses", JSONArray().put(r))).toString())
    }

    fun close() { dead = true; try { ws?.close(1000, "bye") } catch (_: Exception) { }; ws = null }
}
