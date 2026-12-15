package com.sara.assistant

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

object Th {
    var dark = true
    val text: Int get() = if (dark) 0xFFFFFFFF.toInt() else 0xFF1B1633.toInt()
    val mut: Int get() = if (dark) 0xFFA9A4C8.toInt() else 0xFF6B6788.toInt()
    val ac: Int = 0xFF8B5CF6.toInt()
}

class MainActivity : Activity(), Brain.UI {
    private class Row(val icon: String, val title: String, val sub: String = "", val sw: Boolean? = null,
                      val onSw: ((Boolean) -> Unit)? = null, val badge: String? = null, val danger: Boolean = false,
                      val del: (() -> Unit)? = null, val act: (() -> Unit)? = null)
    private class Tile(val icon: String, val title: String, val sub: String, val dest: String)

    private val hd = Handler(Looper.getMainLooper())
    private val apiHttp by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(35, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
    private var cur = "home"
    private val stack = ArrayList<String>()
    private var chatBox: LinearLayout? = null
    private var chatScroll: ScrollView? = null
    private var ringAnim: ObjectAnimator? = null
    private var viewIdx = -1
    private var recallQ = ""
    private var taskViewId = 0L
    private var micHolder: FrameLayout? = null
    private var dashView: DashView? = null

    private val tiles = listOf(
        Tile("chat", "AI Chat", "Smart conversations", "chat"),
        Tile("mic", "Voice Talk", "Natural voice chat", "voicetalk"),
        Tile("brain", "Memory Core", "Remember & recall", "memory"),
        Tile("sparkle", "AI Personality", "Choose your style", "persona"),
        Tile("user", "Customize Avatar", "Personalize your AI", "avatar"),
        Tile("clock", "History", "View past chats", "history"),
        Tile("globe", "Language", "Multi-language support", "language"),
        Tile("volume", "Voice Settings", "Manage voice", "voice"),
        Tile("bolt", "AI Interaction", "Advanced controls", "interaction"),
        Tile("play", "Auto Tasks", "Phone khud kaam kare", "tasks"),
        Tile("search", "Recall", "Purani baat dhoondo", "recall"))

    private val voices = listOf("Zephyr", "Puck", "Charon", "Kore", "Fenrir", "Leda", "Orus", "Aoede", "Callirrhoe",
        "Autonoe", "Enceladus", "Iapetus", "Umbriel", "Algieba", "Despina", "Erinome", "Algenib", "Rasalgethi",
        "Laomedeia", "Achernar", "Alnilam", "Schedar", "Gacrux", "Pulcherrima", "Achird", "Zubenelgenubi",
        "Vindemiatrix", "Sadachbia", "Sadaltager", "Sulafat")
    private val emotions = listOf("Friendly & Caring", "Playful Friend", "Girlfriend", "Caring", "Professional")
    private val bgNames = listOf("Purple Fantasy", "Deep Space", "Midnight Blue", "Sakura Night", "SARA Night")

    private val bgD = arrayOf(
        intArrayOf(0xFF0A0420.toInt(), 0xFF1E0B5C.toInt(), 0xFF05030F.toInt()),
        intArrayOf(0xFF12002B.toInt(), 0xFF3A0CA3.toInt(), 0xFF0A0118.toInt()),
        intArrayOf(0xFF020617.toInt(), 0xFF0B3A6E.toInt(), 0xFF020617.toInt()),
        intArrayOf(0xFF2A0A1F.toInt(), 0xFF7A2E5E.toInt(), 0xFF1A0615.toInt()),
        intArrayOf(0xFF060913.toInt(), 0xFF0C1122.toInt(), 0xFF060913.toInt()))
    private val bgL = arrayOf(
        intArrayOf(0xFFF6F3FF.toInt(), 0xFFE4DAFF.toInt(), 0xFFF6F3FF.toInt()),
        intArrayOf(0xFFF1E8FF.toInt(), 0xFFD6C2FF.toInt(), 0xFFF1E8FF.toInt()),
        intArrayOf(0xFFEFF6FF.toInt(), 0xFFCFE3FF.toInt(), 0xFFEFF6FF.toInt()),
        intArrayOf(0xFFFFF1F7.toInt(), 0xFFFFD6E8.toInt(), 0xFFFFF1F7.toInt()),
        intArrayOf(0xFFF3F6FC.toInt(), 0xFFDDE6F7.toInt(), 0xFFF3F6FC.toInt()))

    // ---------------- helpers ----------------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    private fun name() = Store.s("name", "SARA")

    private fun shape(fill: Int, r: Int = 16, stroke: Int = Th.ac, sw: Int = 1) = GradientDrawable().apply {
        setColor(fill); cornerRadius = dp(r).toFloat(); if (sw > 0) setStroke(dp(sw), stroke)
    }

    /** 3D glass card: bahar ki glow + gradient body + upar chamak */
    private fun glass(r: Int = 16, tint: Int = Th.ac): Drawable {
        val top = if (Th.dark) 0xF0141B33.toInt() else 0xFFFFFFFF.toInt()
        val bot = if (Th.dark) 0xF00C1122.toInt() else 0xFFEDE6FF.toInt()
        val glow = GradientDrawable().apply { cornerRadius = dp(r + 1).toFloat(); setStroke(dp(3), (tint and 0x00FFFFFF) or 0x33000000) }
        val body = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bot)).apply { cornerRadius = dp(r).toFloat(); setStroke(dp(1), tint) }
        val gloss = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(if (Th.dark) 0x30FFFFFF else 0x55FFFFFF, 0x00FFFFFF, 0x00FFFFFF)).apply { cornerRadius = dp(r).toFloat() }
        return LayerDrawable(arrayOf(glow, body, gloss)).apply {
            setLayerInset(1, dp(1), dp(1), dp(1), dp(1)); setLayerInset(2, dp(3), dp(3), dp(3), dp(3))
        }
    }

    private fun tv(t: String, sz: Float = 14f, col: Int = Th.text, bold: Boolean = false) = TextView(this).apply {
        text = t; textSize = sz; setTextColor(col); if (bold) setTypeface(Typeface.DEFAULT_BOLD)
    }

    private fun lin(vert: Boolean = true) = LinearLayout(this).apply {
        orientation = if (vert) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        clipChildren = false; clipToPadding = false
    }

    private fun LinearLayout.put(v: View, w: Int = -1, h: Int = -2, wt: Float = 0f,
                                 t: Int = 0, b: Int = 0, l: Int = 0, r: Int = 0): LinearLayout {
        addView(v, LinearLayout.LayoutParams(w, h, wt).apply { setMargins(dp(l), dp(t), dp(r), dp(b)) })
        return this
    }

    private fun iv(n: String, col: Int = 0xFFD8B4FE.toInt()): View = IconView(this, n, col)

    private fun glassOval(): Drawable = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(0xF03A2480.toInt(), 0xF0170C45.toInt())).apply { shape = GradientDrawable.OVAL; setStroke(dp(1), Th.ac) }

    private fun circleIcon(n: String, sz: Int = 40, click: () -> Unit): View {
        val f = FrameLayout(this).apply { background = glassOval(); elevation = dp(3).toFloat(); setOnClickListener { click() } }
        f.addView(iv(n, 0xFFE9D5FF.toInt()), FrameLayout.LayoutParams(dp(sz * 5 / 9), dp(sz * 5 / 9), Gravity.CENTER))
        return f
    }

    private fun badgeIcon(n: String, size: Int = 40, danger: Boolean = false): View {
        val f = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0x66A855F7, 0x334F46E5)).apply {
                shape = GradientDrawable.OVAL; setStroke(dp(1), 0x66A78BFA)
            }
        }
        f.addView(iv(n, if (danger) 0xFFEF4444.toInt() else 0xFFE9D5FF.toInt()),
            FrameLayout.LayoutParams(dp(size * 11 / 20), dp(size * 11 / 20), Gravity.CENTER))
        return f
    }

    private fun ask(title: String, cur: String, multi: Boolean = false, ok: (String) -> Unit) {
        val e = EditText(this).apply { imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI; setText(cur); if (multi) { minLines = 3; maxLines = 8; gravity = Gravity.TOP } else setSingleLine() }
        AlertDialog.Builder(this).setTitle(title).setView(e)
            .setPositiveButton("Save") { _, _ -> ok(e.text.toString().trim()) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun confirm(msg: String, ok: () -> Unit) {
        AlertDialog.Builder(this).setMessage(msg).setPositiveButton("Haan") { _, _ -> ok() }
            .setNegativeButton("Nahi", null).show()
    }

    private fun hasMic() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    private fun hasNotif() = Build.VERSION.SDK_INT < 33 ||
        checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED
    private fun listenerOn() = (Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: "").contains(packageName)

    private fun fmt(t: Long) = SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()).format(Date(t))

    private fun titleOf(s: String) = when (s) {
        "features" -> "AI Features"
        "explore" -> "Explore"
        "profile" -> "My Profile"
        "memory" -> "Memory Core"
        "display" -> "Display Settings"
        "settings" -> "Settings"
        "history" -> "History"
        "chat" -> "AI Chat"
        "viewchat" -> "Chat History"
        "persona" -> "AI Personality"
        "avatar" -> "Customize Avatar"
        "characters" -> "Character Library"
        "charedit" -> "Adjust Character"
        "mood" -> "Mood & Emotions"
        "wa" -> "WhatsApp Assistant"
        "google" -> "Google Account"
        "hub_brain" -> "AI Brain & Research"
        "hub_voice" -> "Voice & Language"
        "hub_conn" -> "Connections"
        "hub_look" -> "Appearance"
        "hub_mods" -> "Updates & Modules"
        "update" -> "SARA AI Update Center"
        "advanced" -> "Advanced"
        "diag" -> "Diagnostics"
        "openrouter" -> "OpenRouter API"
        "keys" -> "API Keys"
        "language" -> "Language"
        "voice" -> "Voice"
        "themes" -> "Themes"
        "emotion" -> "Emotion style"
        "interaction" -> "AI Interaction"
        "general" -> "General Settings"
        "chatpref" -> "Chat Preferences"
        "privacy" -> "Privacy & Security"
        "perms" -> "Permissions"
        "about" -> "About"
        "facts" -> "Saved Preferences"
        "personal" -> "Personalization"
        "tasks" -> "Auto Tasks"
        "set_ai" -> "AI & Accounts"
        "set_char" -> "Character & Conversation"
        "set_look" -> "Appearance & Animation"
        "set_phone" -> "Phone & Messaging"
        "set_priv" -> "Privacy & Security"
        "unlock" -> "Phone Unlock"
        "termux" -> "Termux"
        "owner" -> "Owner & Mehmaan"
        "work" -> "Kaam ki screen"
        "sites" -> "Meri Websites"
        "docs" -> "Documents"
        "privlog" -> "Activity Log"
        "privinfo" -> "Kab kya dekhti hai"
        "taskview" -> "Task Details"
        "recall" -> "Recall"
        else -> ""
    }

    // ---------------- lifecycle ----------------
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Store.init(this)
        if (Store.s("id").isEmpty()) {
            Store.put("id", "#SARA" + (100000..999999).random())
            Store.put("since", SimpleDateFormat("MMM yyyy", Locale.getDefault()).format(Date()))
        }
        Brain.ui = this
        Updater.onChange = { updateChanged() }
        Tasks.listener = { hd.post { if (cur == "tasks" || cur == "taskview") render(false) else if (jOn()) jRefresh() } }
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        render()
        askPerms()
        showCrash()
        try { WakeWord.revive(this) } catch (_: Throwable) { }
        try { Mind.warm() } catch (_: Throwable) { }
    }

    override fun onPause() { super.onPause(); App.foreground = false }
    override fun onResume() { super.onResume(); App.foreground = true; if (OverlayService.running) { try { startService(Intent(this, OverlayService::class.java).setAction("stop")) } catch (_: Exception) { } }; if (Store.b("upd_auto", true)) Updater.check(this, false); if (jOn()) { hd.removeCallbacks(jTick); hd.post(jTick) }; try { WakeWord.revive(this) } catch (_: Throwable) { }; if (cur == "perms" || cur == "settings" || cur == "wa" || cur == "termux" || cur == "unlock" || cur == "set_phone") render(false) }

    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); render(false) }

    private fun showCrash() {
        val t = CrashLog.read(this) ?: return
        AlertDialog.Builder(this).setTitle("Pichli baar app band hui thi")
            .setMessage(t.take(1200))
            .setPositiveButton("Copy") { _, _ ->
                (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("crash", t))
                CrashLog.clear(this)
            }
            .setNegativeButton("Theek hai") { _, _ -> CrashLog.clear(this) }.show()
    }
    override fun onDestroy() { hd.removeCallbacks(jTick); if (Brain.ui === this) Brain.ui = null; super.onDestroy() }
    override fun onBackPressed() { back() }

    private fun askPerms() {
        val l = ArrayList<String>()
        if (!hasMic()) l.add(Manifest.permission.RECORD_AUDIO)
        if (!hasNotif()) l.add("android.permission.POST_NOTIFICATIONS")
        if (l.isNotEmpty()) requestPermissions(l.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) {
        if (cur == "perms" || cur == "wa" || cur == "termux" || cur == "unlock") render(false)
    }

    override fun onActivityResult(rq: Int, rs: Int, d: Intent?) {
        super.onActivityResult(rq, rs, d)
        val u = d?.data
        if (rq == 7 && rs == RESULT_OK && u != null) {
            try {
                val o = BitmapFactory.Options().apply { inSampleSize = 2 }
                val folder = File(filesDir, "characters").apply { mkdirs() }
                val saved = File(folder, "character_${System.currentTimeMillis()}.jpg")
                contentResolver.openInputStream(u).use { ins ->
                    val bm = BitmapFactory.decodeStream(ins, null, o) ?: throw IllegalStateException("Image decode failed")
                    val scale = minOf(1f, 1400f / maxOf(bm.width, bm.height))
                    val resized = if (scale < 1f) Bitmap.createScaledBitmap(bm, (bm.width * scale).toInt(), (bm.height * scale).toInt(), true) else bm
                    saved.outputStream().use { os -> resized.compress(Bitmap.CompressFormat.JPEG, 90, os) }
                }
                Chars.select(saved.name)
                render()
            } catch (e: Exception) { toast("Image load nahi hui") }
        } else if (rq == 10 && rs == RESULT_OK && u != null) {
            Thread {
                val r = Docs.add(applicationContext, u)
                hd.post { toast(if (Docs.list(applicationContext).any { it.name == r }) "Jud gaya: $r" else r); render(false) }
            }.start()
        } else if ((rq == 8 || rq == 9) && rs == RESULT_OK && d != null) {
            try {
                val bm = if (rq == 8) {
                    val uri = d.data ?: throw IllegalStateException("Photo nahi mili")
                    contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it) }
                } else {
                    @Suppress("DEPRECATION")
                    (d.extras?.get("data") as? Bitmap)
                } ?: throw IllegalStateException("Image nahi mili")
                Brain.sendImage(this, bm)
                toast("Tasveer SARA ko bhej di. Ab sawal pooch sakte ho.")
            } catch (_: Exception) { toast("Tasveer process nahi hui") }
        }
    }

    // ---------------- navigation ----------------
    private fun go(d: String) { stack.add(cur); cur = d; render() }
    private fun tab(d: String) { stack.clear(); cur = d; render() }
    private fun back() {
        if (stack.isNotEmpty()) { cur = stack.removeAt(stack.size - 1); render() }
        else if (cur != "home") { cur = "home"; render() }
        else finish()
    }
    private fun openDest(d: String) {
        if (d == "voicetalk") { tab("home"); power() }
        else if (d == "recall") ask("Kya dhoondhna hai? (jaise: kal maine kya kaha tha)", recallQ) { recallQ = it; go("recall") }
        else go(d)
    }

    private fun power() {
        if (Brain.active) { Brain.stop(); return }
        if (!hasMic()) { askPerms(); return }
        val e = Brain.start(this, true)
        if (e != null) { toast(e); if (e.contains("API")) keyDialog() }
    }

    private fun sendChat(t: String): Boolean {
        val e = Brain.sendText(applicationContext, t)
        if (e != null) { toast(e); if (e.contains("API")) keyDialog() else if (e.contains("Mic")) askPerms(); return false }
        return true
    }

    private fun suggest(p: String) { if (sendChat(p) && cur != "chat") go("chat") }

    // ---------------- Brain.UI ----------------
    override fun changed() { hd.post { jReplyAt = System.currentTimeMillis(); if (cur == "chat") refreshChat(); if (jOn()) jRefresh() } }
    override fun state() { hd.post {
        if (isFinishing) return@post
        if (jOn()) { jRefresh(); return@post }
        if (cur != "home") return@post
        if (dashView != null) { dashView?.invalidate(); return@post }
        val h = micHolder
        if (h == null) { render(false); return@post }
        // poori screen dobara nahi banate (isse flash hota tha): sirf mic button badalta hai
        ringAnim?.cancel(); ringAnim = null
        h.removeAllViews()
        h.addView(micButton(), FrameLayout.LayoutParams(-1, -1))
    } }
    override fun status(t: String) { hd.post {
        if (!isFinishing && t != "Ready" && !t.startsWith("Kaam:") && t.isNotBlank()) toast(t)
    } }
    override fun pulse() {}

    // ---------------- frame ----------------
    private fun render(anim: Boolean = true) {
        ringAnim?.cancel(); ringAnim = null
        chatBox = null; chatScroll = null; micHolder = null; dashView = null
        jReset()
        val want = if (jOn()) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        if (requestedOrientation != want) requestedOrientation = want
        jImmersive()
        val v = build()
        val barCol = if (jOn()) 0xFF0B0820.toInt() else if (Th.dark) 0xFF060913.toInt() else 0xFFF3F6FC.toInt()
        window.statusBarColor = barCol
        window.navigationBarColor = barCol
        setContentView(v)
        if (jOn()) { jRefresh(); hd.removeCallbacks(jTick); hd.postDelayed(jTick, 1500) }
        if (anim && Store.b("anim", true)) {
            v.alpha = 0f
            v.translationY = dp(7).toFloat()
            v.animate().alpha(1f).translationY(0f).setDuration(210).start()
        }
        val br = Store.i("bright", -1)
        if (br >= 0) window.attributes = window.attributes.apply { screenBrightness = maxOf(br, 5) / 100f }
    }

    private fun build(): View {
        Th.dark = when (Store.s("theme", "Dark")) {
            "Dark" -> true
            "Light" -> false
            else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
        if (jOn()) { Th.dark = true; return jBuild() }
        val root = FrameLayout(this).apply { background = bgDrawable() }
        val dash = dashMode()
        if (cur == "home" && !dash) root.addView(CharView(this).apply { topPx = dp(80).toFloat() }, FrameLayout.LayoutParams(-1, -1))
        val col = lin().apply { fitsSystemWindows = true }
        if (!dash && cur != "settings") col.addView(header())
        if (cur != "home" && cur != "settings") col.addView(titleBar())
        col.addView(screen(), LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        if (!dash && Store.b("edgeglow", true) && !SaraService.glowActive) root.addView(EdgeGlowView(this), FrameLayout.LayoutParams(-1, -1))
        return root
    }

    private fun bgDrawable(): GradientDrawable {
        val i = Store.i("bg", 4).coerceIn(0, 4)
        return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, if (Th.dark) bgD[i] else bgL[i])
    }

    private fun header(): View {
        val r = lin(false).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(6), dp(16), dp(6)) }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.sara_logo)
            scaleType = ImageView.ScaleType.CENTER_CROP
            elevation = dp(4).toFloat()
            background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setStroke(dp(1), 0xFFB78CFF.toInt()) }
            clipToOutline = true
            contentDescription = "SARA AI logo"
        }
        r.put(logo, dp(42), dp(42), r = 10)
        val t = lin()
        t.put(tv(name().uppercase(), 22f, Th.text, true).apply { letterSpacing = 0.15f })
        t.put(tv("Your AI Companion", 11f, Th.mut))
        r.put(t, 0, -2, 1f)
        // Keep the home header uncluttered; Explore, Features and Display now live in Settings.
        r.put(circleIcon("gear", 38) { tab("settings") }, dp(38), dp(38))
        return r
    }

    private fun titleBar(): View {
        val f = FrameLayout(this).apply { setPadding(dp(16), dp(4), dp(16), dp(8)) }
        f.addView(circleIcon("back", 36) { back() }, FrameLayout.LayoutParams(dp(36), dp(36), Gravity.START or Gravity.CENTER_VERTICAL))
        f.addView(tv(titleOf(cur), 18f, Th.text, true), FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        return f
    }

    private var gridMode = false
    private val jGridPages = setOf("hub_brain", "hub_voice", "voicepage", "hub_conn", "hub_look", "hub_mods", "set_phone", "set_priv", "about", "keys")

    private fun screen(): View {
        gridMode = jOn() && cur in jGridPages
        try { return screenRaw() } finally { gridMode = false }
    }

    private fun screenRaw(): View = when (cur) {
        "home" -> home()
        "chat" -> chat()
        "features" -> features()
        "explore" -> explore()
        "profile" -> profile()
        "memory" -> memory()
        "display" -> display()
        "settings" -> if (jOn()) settingsMock() else settingsScreen()
        "history" -> history()
        "viewchat" -> viewChat()
        "persona" -> choiceView(listOf("Elegant & Caring", "Playful & Sweet", "Calm & Wise", "Energetic & Fun", "Professional"), "persona", "Elegant & Caring")
        "language" -> choiceView(listOf("Urdu", "Hinglish", "Hindi", "English"), "lang", "Urdu")
        "voice" -> choiceView(voices, "voice", "Aoede")
        "emotion" -> choiceView(emotions, "emotion", "Playful Friend")
        "themes" -> rowsView(bgNames.mapIndexed { i, n -> Row(if (Store.i("bg", 4) == i) "check" else "circle", n, act = { Store.put("bg", i); render() }) })
        "interaction" -> interaction()
        "general" -> general()
        "chatpref" -> chatPref()
        "privacy" -> privacy()
        "perms" -> perms()
        "about" -> about()
        "facts" -> facts()
        "personal" -> personal()
        "avatar" -> avatarScreen()
        "characters" -> charactersScreen()
        "charedit" -> charEdit()
        "mood" -> if (jOn()) feelingsPage() else moodScreen()
        "wa" -> waScreen()
        "google" -> googleScreen()
        "hub_brain" -> hubBrain()
        "hub_voice" -> hubVoice()
        "hub_conn" -> hubConn()
        "hub_look" -> hubLook()
        "hub_mods" -> hubMods()
        "advanced" -> advanced()
        "diag" -> diagScreen()
        "openrouter" -> openRouterScreen()
        "keys" -> keysPage()
        "tasks" -> tasksScreen()
        "set_ai" -> setAi()
        "set_char" -> setChar()
        "set_look" -> setLook()
        "set_phone" -> setPhone()
        "set_priv" -> setPriv()
        "unlock" -> unlockScreen()
        "termux" -> termuxScreen()
        "owner" -> ownerScreen()
        "work" -> workScreen()
        "sites" -> sitesScreen()
        "docs" -> docsScreen()
        "privlog" -> privLog()
        "privinfo" -> privInfo()
        "taskview" -> taskView()
        "recall" -> recallScreen()
        "update" -> updatePage()
        "voicepage" -> voicePage()
        "browser" -> browserPage()
        "schedule" -> schedulePage()
        "projects" -> projectsPage()
        "files" -> filesPage()
        else -> home()
    }

    // ---------------- avatar ----------------
    private fun avatarView(round: Boolean): View {
        val bm = Chars.activeFile(this)?.let { Chars.thumb(it) }
        return ImageView(this).apply {
            if (bm != null) setImageBitmap(bm) else setImageResource(R.drawable.face)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                if (round) shape = GradientDrawable.OVAL else cornerRadius = dp(20).toFloat()
                setColor(0xFF2A1560.toInt()); setStroke(dp(2), Th.ac)
            }
            outlineProvider = ViewOutlineProvider.BACKGROUND; clipToOutline = true
        }
    }

    // ---------------- home: sirf mic button ----------------
    private fun micButton(): View {
        val on = Brain.active
        val f = FrameLayout(this)
        val ring = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setStroke(dp(3), if (on) 0xFF34D399.toInt() else 0xFFA78BFA.toInt()) }
            alpha = 0f
        }
        f.addView(ring, FrameLayout.LayoutParams(dp(76), dp(76), Gravity.CENTER))
        val btn = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                if (on) intArrayOf(0xFF34D399.toInt(), 0xFF047857.toInt()) else intArrayOf(0xFFC084FC.toInt(), 0xFF6D28D9.toInt())
            ).apply { shape = GradientDrawable.OVAL; setStroke(dp(2), 0xFFE9D5FF.toInt()) }
            elevation = dp(10).toFloat()
            setOnClickListener { power() }
        }
        btn.addView(iv(if (on) "wave" else "mic", -1), FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))
        f.addView(btn, FrameLayout.LayoutParams(dp(76), dp(76), Gravity.CENTER))
        if (on) {
            ringAnim = ObjectAnimator.ofPropertyValuesHolder(ring,
                PropertyValuesHolder.ofFloat("scaleX", 1f, 1.5f), PropertyValuesHolder.ofFloat("scaleY", 1f, 1.5f),
                PropertyValuesHolder.ofFloat("alpha", 0.8f, 0f)).apply {
                duration = 1400; repeatCount = ObjectAnimator.INFINITE; start()
            }
        }
        return f
    }

    private fun dashMode(): Boolean = cur == "home" && !Store.b("classic", false) && Chars.activeName().isBlank() && !File(filesDir, "avatar.png").exists()

    private fun dashAction(a: String) {
        when (a) {
            "settings" -> tab("settings")
            "mic" -> power()
            "camera" -> try { startActivityForResult(Intent("android.media.action.IMAGE_CAPTURE"), 9) } catch (_: Exception) { toast("Camera app nahi mili") }
            "gallery" -> startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), 8)
            "chat" -> go("chat")
            "profile" -> go("profile")
            "features" -> go("features")
            "diag" -> runDiag()
        }
    }

    private fun home(): View {
        if (dashMode()) { val d = DashView(this) { a -> dashAction(a) }; dashView = d; return d }
        val f = FrameLayout(this)
        val controls = lin(false).apply { gravity = Gravity.CENTER; setPadding(dp(12), dp(8), dp(12), dp(8)) }
        controls.put(circleIcon("camera", 44) {
            try { startActivityForResult(Intent("android.media.action.IMAGE_CAPTURE"), 9) }
            catch (_: Exception) { toast("Camera app nahi mili") }
        }, dp(48), dp(48), r = 24)
        val holder = FrameLayout(this)
        holder.addView(micButton(), FrameLayout.LayoutParams(-1, -1))
        micHolder = holder
        controls.put(holder, dp(92), dp(92), l = 8, r = 8)
        controls.put(circleIcon("image", 44) {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), 8)
        }, dp(48), dp(48), l = 24)
        f.addView(controls, FrameLayout.LayoutParams(-1, dp(108), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(12) })
        // "Kaam ki screen" ka seedha button (SARA piche kya kar rahi hai, files)
        f.addView(circleIcon("monitor", 40) { go("work") }, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.END).apply { topMargin = dp(92); rightMargin = dp(12) })
        return f
    }

    // ---------------- chat ----------------
    private fun bubble(into: LinearLayout, mine: Boolean, t: String) {
        val v = tv(t, 15f, if (mine) -1 else Th.text).apply {
            setPadding(dp(12), dp(8), dp(12), dp(8)); maxWidth = dp(290)
            background = if (mine) shape(0xFF7C3AED.toInt(), 16, Th.ac, 0) else glass(16)
        }
        into.addView(v, LinearLayout.LayoutParams(-2, -2).apply { gravity = if (mine) Gravity.END else Gravity.START; topMargin = dp(8) })
    }

    private fun inputBar(): View {
        val ib = lin(false).apply { background = glass(28); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(4), dp(8), dp(4)) }
        val et = EditText(this).apply {
            hint = "Type a message to ${name()}..."; setHintTextColor(Th.mut); setTextColor(Th.text)
            background = null; minLines = 1; maxLines = 4
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setPadding(dp(4), dp(8), dp(4), dp(8))
        }
        ib.put(et, 0, -2, 1f)
        val send = { val t = et.text.toString().trim(); if (t.isNotEmpty() && sendChat(t)) et.setText("") }
        et.setOnEditorActionListener { _, _, _ -> send(); true }
        ib.put(circleIcon("send", 44) { send() }, dp(44), dp(44))
        return ib
    }

    private fun chat(): View {
        val col = lin()
        val sc = ScrollView(this)
        val box = lin().apply { setPadding(dp(14), dp(6), dp(14), dp(6)) }
        sc.addView(box); chatBox = box; chatScroll = sc
        col.put(sc, -1, 0, 1f)
        refreshChat()
        col.put(inputBar(), l = 14, r = 14, b = 10)
        return col
    }

    private fun refreshChat() {
        val b = chatBox ?: return
        b.removeAllViews()
        if (Brain.msgs.isEmpty()) bubble(b, false, "Hello! I'm ${name()}. Bolo, kya karna hai?")
        else for (m in Brain.msgs) bubble(b, m.r == "u", m.t)
        chatScroll?.post { chatScroll?.fullScroll(View.FOCUS_DOWN) }
    }

    // ---------------- generic rows ----------------
    private fun rowsView(rows: List<Row>, header: View? = null, compact: Boolean = false): View {
        if (gridMode && header == null && rows.size <= 25) return jRowsGrid(rows)
        val sc = ScrollView(this).apply { clipChildren = false; clipToPadding = false }
        val col = lin().apply { setPadding(dp(14), dp(4), dp(14), dp(20)) }
        if (header != null) col.put(header, b = 12)
        rows.forEachIndexed { index, r ->
            val pad = if (compact) 8 else 12
            val iconSize = if (compact) 34 else 42
            val c = lin(false).apply {
                background = glass(if (compact) 13 else 16)
                setPadding(dp(pad), dp(pad), dp(pad), dp(pad))
                gravity = Gravity.CENTER_VERTICAL
                elevation = dp(if (compact) 2 else 3).toFloat()
            }
            c.put(badgeIcon(r.icon, iconSize, r.danger), dp(iconSize), dp(iconSize), r = if (compact) 8 else 12)
            val t = lin()
            t.put(tv(r.title, if (compact) 14f else 15f, if (r.danger) 0xFFEF4444.toInt() else Th.text, true))
            if (r.sub.isNotEmpty()) t.put(tv(r.sub, if (compact) 10.5f else 12f, Th.mut))
            c.put(t, 0, -2, 1f)
            if (r.badge != null) {
                val onB = r.badge == "ON"
                c.put(tv(r.badge, 10f, if (onB) 0xFF22C55E.toInt() else Th.mut, true).apply {
                    background = shape(if (onB) 0x3322C55E else 0x33888888, 9, 0, 0)
                    setPadding(dp(7), dp(3), dp(7), dp(3))
                }, -2, -2, r = 6)
            }
            if (r.sw != null) c.put(Switch(this).apply { isChecked = r.sw == true; setOnCheckedChangeListener { _, v -> r.onSw?.invoke(v) } }, -2, -2)
            else if (r.act != null) c.put(iv("chev", Th.ac), dp(16), dp(16))
            r.act?.let { action -> c.setOnClickListener { action() } }
            r.del?.let { action -> c.setOnLongClickListener { action(); true } }
            col.put(c, b = if (compact) 6 else 9)
            if (Store.b("anim", true)) {
                c.alpha = 0f
                c.translationY = dp(8).toFloat()
                c.animate().alpha(1f).translationY(0f).setDuration(190).setStartDelay((index * 24L).coerceAtMost(180L)).start()
            }
        }
        sc.addView(col)
        return sc
    }

    private fun choiceView(opts: List<String>, key: String, def: String): View =
        rowsView(opts.map { o -> Row(if (Store.s(key, def) == o) "check" else "circle", o, act = { Store.put(key, o); render() }) } +
            Row("info", "Badlav agli baar baat shuru hone par lagu hoga"))

    // ---------------- features / explore ----------------
    private fun features(): View {
        val sc = ScrollView(this).apply { clipChildren = false; clipToPadding = false }
        val col = lin().apply { setPadding(dp(14), 0, dp(14), dp(20)) }
        val hero = lin(false).apply { background = glass(18); setPadding(dp(16), dp(16), dp(16), dp(16)); gravity = Gravity.CENTER_VERTICAL; elevation = dp(4).toFloat() }
        val ht = lin()
        ht.put(tv("Unlock the Power of ${name()}", 18f, Th.text, true))
        ht.put(tv("Explore amazing features with your AI companion", 12f, Th.mut), t = 4, b = 8)
        ht.put(tv("Explore All", 13f, -1, true).apply {
            gravity = Gravity.CENTER; background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFF8B5CF6.toInt(), 0xFF6D28D9.toInt())).apply { cornerRadius = dp(20).toFloat() }
            setPadding(dp(16), dp(8), dp(16), dp(8)); setOnClickListener { tab("explore") }
        }, -2)
        hero.put(ht, 0, -2, 1f)
        hero.put(avatarView(true), dp(76), dp(76))
        col.put(hero, b = 12)
        for (i in tiles.indices step 3) {
            val row = lin(false)
            for (j in i until minOf(i + 3, tiles.size)) {
                val t = tiles[j]
                val c = lin().apply { gravity = Gravity.CENTER; background = glass(16); setPadding(dp(4), dp(10), dp(4), dp(10)); elevation = dp(3).toFloat(); setOnClickListener { openDest(t.dest) } }
                c.put(badgeIcon(t.icon, 46), dp(46), dp(46), b = 6)
                c.addView(tv(t.title, 13f, Th.text, true).apply { gravity = Gravity.CENTER })
                c.addView(tv(t.sub, 10f, Th.mut).apply { gravity = Gravity.CENTER })
                row.put(c, 0, dp(112), 1f, l = 4, r = 4)
            }
            col.put(row, b = 10)
        }
        sc.addView(col)
        return sc
    }

    private fun section(col: LinearLayout, title: String, all: () -> Unit) {
        val r = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
        r.put(tv(title, 17f, Th.text, true), 0, -2, 1f)
        r.put(tv("View All", 12f, Th.ac, true).apply { setOnClickListener { all() }; setPadding(dp(8), dp(4), dp(8), dp(4)) })
        col.put(r, t = 16, b = 8)
    }

    private fun explore(): View {
        val sc = ScrollView(this).apply { clipChildren = false; clipToPadding = false }
        val col = lin().apply { setPadding(dp(14), 0, dp(14), dp(20)) }
        val res = lin()
        val sb = lin(false).apply { background = glass(24); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(2), dp(14), dp(2)) }
        sb.put(iv("search", Th.ac), dp(20), dp(20), r = 8)
        val et = EditText(this).apply { hint = "Search features..."; setHintTextColor(Th.mut); setTextColor(Th.text); background = null; setSingleLine() }
        et.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                res.removeAllViews()
                val q = s.toString().trim()
                if (q.isEmpty()) return
                for (t in tiles) if (t.title.contains(q, true) || t.sub.contains(q, true))
                    res.put(tv("${t.title} - ${t.sub}", 14f).apply {
                        background = glass(12); setPadding(dp(12), dp(10), dp(12), dp(10)); setOnClickListener { openDest(t.dest) }
                    }, t = 6)
            }
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
        })
        sb.put(et, 0, -2, 1f)
        col.put(sb, b = 6)
        col.put(res)

        section(col, "Discover ${name()}") { tab("features") }
        val hero = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFF2B0F6B.toInt(), 0xFF6D28D9.toInt())).apply { cornerRadius = dp(18).toFloat(); setStroke(dp(1), Th.ac) }
            setPadding(dp(16), dp(22), dp(16), dp(22)); minimumHeight = dp(140); elevation = dp(4).toFloat()
        }
        val hl = lin()
        hl.put(tv("Meet Your AI Companion", 17f, -1, true))
        hl.put(tv("A smarter, kinder\nand more helpful AI", 12f, 0xFFD8CCFF.toInt()), t = 4)
        hero.addView(hl, FrameLayout.LayoutParams(-2, -2, Gravity.START or Gravity.CENTER_VERTICAL))
        hero.addView(ImageView(this).apply { setImageResource(R.drawable.bust); scaleType = ImageView.ScaleType.FIT_END },
            FrameLayout.LayoutParams(dp(150), dp(120), Gravity.END or Gravity.BOTTOM))
        hero.addView(circleIcon("play", 52) { tab("home"); power() }, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.END or Gravity.CENTER_VERTICAL))
        col.put(hero)

        section(col, "Suggested Interactions") { tab("features") }
        val chips = lin(false)
        val sug = listOf(Triple("book", "Tell me a story", "Mujhe ek chhoti si kahani sunao"),
            Triple("bolt", "Give me advice", "Mujhe zindagi ke liye ek achhi salah do"),
            Triple("star", "Show me more", "Batao tum mere phone mein kya-kya kar sakti ho?"))
        for ((ic, lab, p) in sug) {
            val chip = lin().apply { gravity = Gravity.CENTER; background = glass(14); setPadding(dp(4), dp(12), dp(4), dp(12)); setOnClickListener { suggest(p) } }
            chip.put(iv(ic, Th.ac), dp(22), dp(22), b = 4)
            chip.addView(tv(lab, 11f, Th.text, true).apply { gravity = Gravity.CENTER })
            chips.put(chip, 0, -2, 1f, l = 3, r = 3)
        }
        col.put(chips)

        section(col, "Featured Experiences") { tab("features") }
        val feat = lin(false)
        val fe = listOf(
            Triple("Fantasy World", intArrayOf(0xFF1E3A8A.toInt(), 0xFF7C3AED.toInt()), "Chalo ek Fantasy World role-play adventure shuru karte hain. Tum meri guide bano."),
            Triple("Battle Arena", intArrayOf(0xFF450A0A.toInt(), 0xFFDC2626.toInt()), "Chalo ek Battle Arena wala role-play khelte hain. Tum arena ki commentator bano."),
            Triple("Dream Journey", intArrayOf(0xFF4C1D95.toInt(), 0xFFEC4899.toInt()), "Chalo ek Dream Journey par chalte hain, ek sapno wali kahani banate hain."))
        for ((n, cs, p) in fe) feat.put(tv(n, 13f, -1, true).apply {
            gravity = Gravity.BOTTOM; setPadding(dp(8), 0, dp(8), dp(8)); elevation = dp(3).toFloat()
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, cs).apply { cornerRadius = dp(14).toFloat(); setStroke(dp(1), 0x66FFFFFF) }
            setOnClickListener { suggest(p) }
        }, 0, dp(96), 1f, l = 3, r = 3)
        col.put(feat)
        sc.addView(col)
        return sc
    }

    // ---------------- profile ----------------
    private fun profile(): View {
        val head = lin().apply { gravity = Gravity.CENTER_HORIZONTAL }
        head.put(avatarView(true), dp(104), dp(104), t = 4)
        head.put(tv("${name()}", 22f, Th.text, true).apply { gravity = Gravity.CENTER }, t = 8)
        head.put(tv("Your AI Companion", 13f, Th.mut).apply { gravity = Gravity.CENTER })
        head.put(tv("Edit Profile", 13f, Th.text, true).apply {
            gravity = Gravity.CENTER; background = glass(16); setPadding(dp(22), dp(7), dp(22), dp(7)); setOnClickListener { editProfile() }
        }, -2, t = 8, b = 12)
        val info = lin().apply { background = glass(16); setPadding(dp(14), dp(12), dp(14), dp(2)) }
        fun cell(ic: String, l: String, v: String): LinearLayout {
            val r = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
            r.put(badgeIcon(ic, 30), dp(30), dp(30), r = 8)
            val t = lin(); t.put(tv(l, 13f, Th.text, true)); t.put(tv(v, 11f, Th.mut))
            r.put(t, 0, -2, 1f)
            return r
        }
        fun pair(a: LinearLayout, b: LinearLayout) { val r = lin(false); r.put(a, 0, -2, 1f); r.put(b, 0, -2, 1f); info.put(r, b = 10) }
        pair(cell("key", "Account ID", Store.s("id")), cell("sparkle", "AI Personality", Store.s("persona", "Elegant & Caring")))
        pair(cell("clock", "Member Since", Store.s("since")), cell("globe", "Language", Store.s("lang", "Urdu")))
        pair(cell("check", "Status", "Active"), cell("info", "Version", "v5.0"))
        head.put(info)
        return rowsView(listOf(
            Row("sparkle", "Personalization", "Customize your experience", act = { go("personal") }),
            Row("shield", "Privacy & Security", "Manage your data", act = { go("privacy") }),
            Row("gear", "Account Management", "Settings & Control", act = { go("settings") }),
            Row("power", "Reset App", "Sab local data mitao", danger = true, act = {
                confirm("Saari memory, chats aur settings mit jayengi. Pakka?") {
                    Brain.stop(); Store.resetAll(); stack.clear(); cur = "home"; render()
                }
            })), head)
    }

    private fun editProfile() {
        val box = lin().apply { setPadding(dp(20), dp(8), dp(20), 0) }
        val a = EditText(this).apply { hint = "Tumhara naam"; setText(Store.s("user")) }
        val b = EditText(this).apply { hint = "Assistant ka naam"; setText(name()) }
        box.addView(a); box.addView(b)
        AlertDialog.Builder(this).setTitle("Edit Profile").setView(box)
            .setPositiveButton("Save") { _, _ ->
                Store.put("user", a.text.toString().trim())
                val n = b.text.toString().trim(); if (n.isNotEmpty()) Store.put("name", n)
                render()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun avatarScreen(): View {
        val head = lin().apply { gravity = Gravity.CENTER_HORIZONTAL }
        head.put(avatarView(true), dp(120), dp(120), t = 4, b = 6)
        head.put(tv("${name()} ka look", 13f, Th.mut).apply { gravity = Gravity.CENTER })
        return rowsView(listOf(
            Row("user", "Add / Change Character", "Gallery se apna character import karo", act = {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), 7)
            }),
            Row("grid", "Character Library", "Saved characters mein se select karo", act = { go("characters") }),
            Row("sliders", "Adjust Character", "Zoom, jagah, hont aur background hatana", act = { go("charedit") }),
            Row("smile", "Aankhen jhapakna", "Default character par eye blink", sw = Store.b("blink", true), onSw = { Store.put("blink", it) }),
            Row("volume", "Lip sync", "Awaaz ke saath hont ki harkat", sw = Store.b("lip", true), onSw = { Store.put("lip", it) }),
            Row("back", "Default character", "Original SARA character wapas", act = {
                Chars.select("")
                File(filesDir, "avatar.png").delete()
                render()
            })), head)
    }

    private fun charactersScreen(): View {
        val rows = ArrayList<Row>()
        val none = Chars.activeName().isBlank() && !File(filesDir, "avatar.png").exists()
        rows.add(Row("smile", "Default SARA Character", "Original built-in character", badge = if (none) "ON" else null,
            act = { Chars.select(""); File(filesDir, "avatar.png").delete(); render() }))
        val files = Chars.list(this)
        files.forEachIndexed { index, file ->
            val selected = Chars.activeName() == file.name
            val date = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(file.lastModified()))
            rows.add(Row("user", "Custom Character ${index + 1}", date, badge = if (selected) "ON" else null,
                act = { Chars.select(file.name); render() },
                del = { confirm("Is character ko library se delete karun?") { Chars.delete(this, file); render() } }))
        }
        if (files.isEmpty()) rows.add(Row("info", "Abhi koi custom character nahi", "Add / Change Character se gallery image import karo"))
        rows.add(Row("info", "Character images", "Long press karke custom character delete karo"))
        return rowsView(rows, compact = true)
    }

    private fun charEdit(): View {
        val sc = ScrollView(this).apply { clipChildren = false; clipToPadding = false }
        val col = lin().apply { setPadding(dp(14), dp(4), dp(14), dp(24)) }
        sc.addView(col)
        val f = Chars.activeFile(this)
        if (f == null) {
            col.put(tv("Abhi default SARA character chuna hua hai. Pehle Add / Change Character se apna character import karo ya Library se chuno.", 13f, Th.mut))
            return sc
        }
        val c = Chars.cfg()
        val pv = FrameLayout(this).apply {
            background = shape(0x22000000, 16, Th.ac, 1)
            outlineProvider = ViewOutlineProvider.BACKGROUND; clipToOutline = true
        }
        pv.addView(CharView(this), FrameLayout.LayoutParams(-1, -1))
        col.put(pv, -1, dp(300), b = 10)

        fun slider(label: String, lo: Int, hi: Int, cur: Int, show: (Int) -> String, set: (Int) -> Unit) {
            val lab = tv("$label: ${show(cur)}", 12f, Th.text, true)
            col.put(lab, t = 4)
            col.put(SeekBar(this).apply {
                this.max = hi - lo; progress = (cur - lo).coerceIn(0, hi - lo)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, p: Int, u: Boolean) {
                        if (!u) return
                        set(p + lo); Chars.saveCfg(c)
                        lab.text = "$label: ${show(p + lo)}"
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {}
                })
            }, b = 4)
        }
        fun btn(t: String, click: () -> Unit) {
            col.put(tv(t, 13f, Th.text, true).apply {
                gravity = Gravity.CENTER; background = glass(14); setPadding(dp(12), dp(11), dp(12), dp(11))
                setOnClickListener { click() }
            }, t = 6)
        }
        slider("Zoom", 50, 250, (c.zoom * 100).toInt(), { "$it%" }) { c.zoom = it / 100f }
        slider("Left / Right", -50, 50, (c.ox * 100).toInt(), { "$it" }) { c.ox = it / 100f }
        slider("Up / Down", -50, 50, (c.oy * 100).toInt(), { "$it" }) { c.oy = it / 100f }
        col.put(tv("Hont (optional): agar character ke hont awaaz ke saath hilane hain to ON karo aur hont ki jagah set karo.", 11f, Th.mut), t = 10, b = 2)
        val sw = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
        sw.put(tv("Hont awaaz ke saath hilen", 13f, Th.text, true), 0, -2, 1f)
        sw.put(Switch(this).apply { isChecked = c.mouth; setOnCheckedChangeListener { _, v -> c.mouth = v; Chars.saveCfg(c) } })
        col.put(sw, b = 4)
        slider("Hont: Left / Right", 0, 100, (c.mx * 100).toInt(), { "$it" }) { c.mx = it / 100f }
        slider("Hont: Upar / Neeche", 0, 100, (c.my * 100).toInt(), { "$it" }) { c.my = it / 100f }
        slider("Hont: Size", 1, 15, (c.ms * 200).toInt().coerceIn(1, 15), { "$it" }) { c.ms = it / 200f }
        btn("Background hatao (ek rang wala background)") {
            toast("Ho raha hai, thoda intezar karo...")
            Thread {
                val r = try { Chars.removeBg(this, f) } catch (_: Throwable) { null }
                hd.post { if (r == null) toast("Background nahi hat saka") else render(false) }
            }.start()
        }
        if (Chars.hasOrig(f)) btn("Asli image wapas") {
            val r = try { Chars.restoreOrig(this, f) } catch (_: Throwable) { null }
            if (r == null) toast("Asli image nahi mili") else render(false)
        }
        btn("Adjustment reset") { Chars.saveCfg(Chars.C()); render(false) }
        return sc
    }

    // ---------------- memory ----------------
    private fun memory(): View {
        val head = lin()
        val on = Store.b("memory", true)
        val top = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
        top.put(iv("brain", 0xFFA78BFA.toInt()), dp(70), dp(70), r = 14)
        val t = lin()
        t.put(tv("Memory Status", 13f, Th.mut))
        val r = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
        r.put(tv(if (on) "Enabled" else "Disabled", 22f, if (on) 0xFF22C55E.toInt() else 0xFFEF4444.toInt(), true), 0, -2, 1f)
        r.put(Switch(this).apply { isChecked = on; setOnCheckedChangeListener { _, v -> Store.put("memory", v); render() } })
        t.put(r)
        t.put(tv(if (on) "Your memories are active and secure." else "Naye chats save nahi honge.", 12f, Th.mut))
        top.put(t, 0, -2, 1f)
        head.put(top, b = 10)
        val st = lin(false).apply { background = glass(16); setPadding(dp(14), dp(14), dp(14), dp(14)) }
        fun stat(v: String, l: String): LinearLayout = lin().apply { gravity = Gravity.CENTER; addView(tv(v, 20f, Th.text, true).apply { gravity = Gravity.CENTER }); addView(tv(l, 11f, Th.mut).apply { gravity = Gravity.CENTER }) }
        st.put(stat(Store.chatCount().toString(), "Conversations"), 0, -2, 1f)
        st.put(stat(Store.facts().size.toString(), "Memories"), 0, -2, 1f)
        st.put(stat("${Store.bytes() / 1024} KB", "Used"), 0, -2, 1f)
        head.put(st)
        return rowsView(listOf(
            Row("search", "Yaaddasht mein dhoondo", "Kab kya kaha / kya kaam kiya", act = { openDest("recall") }),
            Row("play", "Task History", "Pichle tasks aur unke steps", act = { go("tasks") }),
            Row("star", "Saved Preferences", "Tumhari yaad rakhi baatein", act = { go("facts") }),
            Row("chat", "Conversation Memory", "Past chats & context", act = { go("history") }),
            Row("sparkle", "Personalization Memory", "Your preferences", act = { go("personal") }),
            Row("trash", "Clear Memory", "Erase all saved data", danger = true, act = {
                confirm("Saari yaaddasht aur chats mit jayengi. Pakka?") { Store.clearMemory(); render() }
            })), head)
    }

    private fun facts(): View {
        val rows = ArrayList<Row>()
        rows.add(Row("plus", "Nayi baat jodo", "Khud yaad karwao", act = { ask("Kya yaad rakhun?", "") { if (it.isNotEmpty()) { Store.addFact(it); render() } } }))
        Store.facts().forEachIndexed { i, f -> rows.add(Row("star", f, "Delete ke liye tap karo", act = { confirm("Ye hata dun?\n\n$f") { Store.delFact(i); render() } })) }
        return rowsView(rows)
    }

    private fun personal(): View = rowsView(listOf(
        Row("sparkle", "AI Personality", Store.s("persona", "Elegant & Caring"), act = { go("persona") }),
        Row("heart", "Emotion style", Store.s("emotion", "Playful Friend"), act = { go("emotion") }),
        Row("globe", "Language", Store.s("lang", "Urdu"), act = { go("language") }),
        Row("chat", "Reply style", Store.s("style", "Short"), act = { go("chatpref") }),
        Row("smile", "Tumhara naam", Store.s("user").ifEmpty { "Set nahi" }, act = { ask("Tumhara naam", Store.s("user")) { Store.put("user", it); render() } })))

    // ---------------- history ----------------
    private fun history(): View {
        val a = Store.chats()
        val rows = ArrayList<Row>()
        for (i in a.length() - 1 downTo 0) {
            val c = a.getJSONObject(i)
            val n = c.getJSONArray("msgs").length()
            if (n == 0) continue
            rows.add(Row("chat", c.optString("title", "Chat"), "${fmt(c.optLong("time"))} | $n messages",
                del = { confirm("Ye chat delete karun?") { Store.delChat(i); render() } },
                act = { viewIdx = i; go("viewchat") }))
        }
        if (rows.isEmpty()) rows.add(Row("clock", "Abhi koi chat nahi", "Baat shuru karo, yahan dikhegi"))
        else rows.add(Row("info", "Delete ke liye chat ko dabake rakho"))
        return rowsView(rows)
    }

    private fun viewChat(): View {
        val sc = ScrollView(this)
        val box = lin().apply { setPadding(dp(14), dp(6), dp(14), dp(14)) }
        sc.addView(box)
        val m = Store.chats().optJSONObject(viewIdx)?.optJSONArray("msgs")
        if (m != null) for (i in 0 until m.length()) { val o = m.getJSONObject(i); bubble(box, o.getString("r") == "u", o.getString("t")) }
        return sc
    }

    // ---------------- display ----------------
    private fun display(): View {
        val sc = ScrollView(this).apply { clipChildren = false; clipToPadding = false }
        val col = lin().apply { setPadding(dp(14), 0, dp(14), dp(20)) }
        col.put(tv("Appearance Theme", 14f, Th.text, true), b = 8)
        val tr = lin(false)
        for ((n, ic) in listOf("Dark" to "moon", "Light" to "sun", "Auto" to "auto")) {
            val on = Store.s("theme", "Dark") == n
            val c = lin().apply {
                gravity = Gravity.CENTER; background = glass(14, if (on) 0xFFE9D5FF.toInt() else Th.ac)
                setPadding(0, dp(14), 0, dp(14)); elevation = dp(3).toFloat(); setOnClickListener { Store.put("theme", n); render() }
            }
            c.put(iv(ic, if (on) 0xFFFFFFFF.toInt() else 0xFFD8B4FE.toInt()), dp(28), dp(28), b = 4)
            c.addView(tv(n, 13f, Th.text, on).apply { gravity = Gravity.CENTER })
            tr.put(c, 0, -2, 1f, l = 4, r = 4)
        }
        col.put(tr, b = 16)

        col.put(tv("Background Style", 14f, Th.text, true), b = 8)
        val br = lin(false)
        for (i in 0..4) {
            val on = Store.i("bg", 4) == i
            br.put(View(this).apply {
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR, bgD[i]).apply { cornerRadius = dp(14).toFloat(); setStroke(dp(if (on) 3 else 1), if (on) 0xFFFFFFFF.toInt() else Th.ac) }
                elevation = dp(3).toFloat(); setOnClickListener { Store.put("bg", i); render() }
            }, 0, dp(70), 1f, l = 4, r = 4)
        }
        col.put(br, b = 16)

        val bv = Store.i("bright", 70).let { if (it < 0) 70 else it }
        val bl = tv("$bv%", 13f, Th.mut)
        val bRow = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
        bRow.put(tv("Brightness", 14f, Th.text, true), -2)
        val sb = SeekBar(this).apply {
            max = 100; progress = bv
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                    Store.put("bright", p); bl.text = "$p%"
                    window.attributes = window.attributes.apply { screenBrightness = maxOf(p, 5) / 100f }
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        bRow.put(sb, 0, -2, 1f, l = 8, r = 8)
        bRow.put(bl)
        col.put(bRow, b = 12)

        val an = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
        an.put(tv("Animation Effects", 14f, Th.text, true), 0, -2, 1f)
        an.put(Switch(this).apply { isChecked = Store.b("anim", true); setOnCheckedChangeListener { _, v -> Store.put("anim", v) } })
        col.put(an, b = 12)

        col.put(tv("Background Animation Style", 14f, Th.text, true), b = 8)
        for (modeSet in AnimModes.all.chunked(2)) {
            val modeRow = lin(false)
            for (mode in modeSet) {
                val selected = Store.s("animMode", "Particles") == mode
                val chip = lin(false).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    background = glass(12, if (selected) 0xFFC084FC.toInt() else Th.ac)
                    setPadding(dp(9), dp(9), dp(9), dp(9))
                    setOnClickListener { Store.put("animMode", mode); render() }
                }
                chip.put(iv(if (selected) "check" else "sparkle", Th.ac), dp(18), dp(18), r = 7)
                chip.put(tv(mode, 12f, Th.text, selected), 0, -2, 1f)
                modeRow.put(chip, 0, dp(42), 1f, l = 4, r = 4)
            }
            col.put(modeRow, b = 6)
        }

        col.put(tv("Preview", 14f, Th.text, true), t = 8, b = 8)
        val pv = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, if (Th.dark) bgD[Store.i("bg", 4).coerceIn(0, 4)] else bgL[Store.i("bg", 4).coerceIn(0, 4)]).apply { cornerRadius = dp(16).toFloat(); setStroke(dp(1), Th.ac) }
        }
        pv.addView(avatarView(true), FrameLayout.LayoutParams(dp(84), dp(84), Gravity.CENTER))
        col.put(pv, -1, dp(130))
        sc.addView(col)
        return sc
    }

    // ---------------- settings ----------------
    private fun onOff(b: Boolean) = if (b) "ON" else "OFF"

    private fun chooseSetting(title: String, key: String, current: String, options: List<String>, fallback: String = current) {
        val selected = options.indexOf(Store.s(key, fallback)).coerceAtLeast(0)
        AlertDialog.Builder(this).setTitle(title)
            .setSingleChoiceItems(options.toTypedArray(), selected) { dialog, which ->
                Store.put(key, options[which])
                dialog.dismiss()
                render()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun chooseBackground() {
        val selected = Store.i("bg", 4).coerceIn(0, bgNames.lastIndex)
        AlertDialog.Builder(this).setTitle("Background")
            .setSingleChoiceItems(bgNames.toTypedArray(), selected) { dialog, which ->
                Store.put("bg", which)
                dialog.dismiss()
                render()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun sectionsView(sections: List<Pair<String, List<Row>>>): View {
        if (gridMode) { val all = ArrayList<Row>(); sections.forEach { all.addAll(it.second) }; if (all.size <= 25) return jRowsGrid(all) }
        // One compact, wrap-content settings column. No weighted-height children or empty cards.
        val scroll = ScrollView(this).apply {
            clipChildren = false
            clipToPadding = false
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        val col = lin().apply { setPadding(dp(12), dp(2), dp(12), dp(14)) }
        var animationIndex = 0

        fun animateIn(view: View) {
            if (!Store.b("anim", true)) return
            view.alpha = 0f
            view.translationY = dp(4).toFloat()
            view.animate().alpha(1f).translationY(0f)
                .setDuration(135)
                .setStartDelay((animationIndex++ * 5L).coerceAtMost(80L))
                .start()
        }

        fun addSection(title: String, rows: List<Row>) {
            val card = lin().apply {
                background = glass(16)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                elevation = dp(2).toFloat()
            }
            val heading = lin(false).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(3), dp(4), dp(3))
            }
            heading.put(tv(title, 12f, Th.ac, true), 0, -2, 1f)
            heading.put(View(this).apply {
                setBackgroundColor(if (Th.dark) 0x667C3AED else 0x557C3AED)
            }, dp(24), dp(1))
            card.addView(heading, LinearLayout.LayoutParams(-1, dp(32)))

            rows.forEachIndexed { index, row ->
                val line = lin(false).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(3), 0, dp(2), 0)
                    minimumHeight = dp(46)
                    isFocusable = true
                    isClickable = row.act != null
                }
                line.put(badgeIcon(row.icon, 36, row.danger), dp(36), dp(36), r = 6)

                val labels = lin().apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                labels.put(tv(row.title, 14.5f, if (row.danger) 0xFFEF4444.toInt() else Th.text, true).apply {
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                if (row.sub.isNotBlank()) labels.put(tv(row.sub, 11.5f, Th.mut).apply {
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }, t = 1)
                line.put(labels, 0, -2, 1f, l = 10)

                if (row.sw != null) {
                    line.put(Switch(this).apply {
                        isChecked = row.sw == true
                        setOnCheckedChangeListener { _, checked -> row.onSw?.invoke(checked) }
                    }, -2, dp(40), l = 4)
                } else if (row.badge != null) {
                    val enabled = row.badge == "ON"
                    line.put(tv(row.badge, 11f, if (enabled) 0xFF22C55E.toInt() else Th.mut, true).apply {
                        background = shape(if (enabled) 0x3322C55E else 0x33888888, 7, 0, 0)
                        setPadding(dp(8), dp(3), dp(8), dp(3))
                    }, r = 4)
                    if (row.act != null) line.put(iv("chev", Th.ac), dp(16), dp(16), l = 4)
                } else if (row.act != null) {
                    line.put(iv("chev", Th.ac), dp(16), dp(16), l = 4)
                }

                row.act?.let { action ->
                    line.setOnClickListener {
                        if (Store.b("anim", true)) {
                            line.animate().cancel()
                            line.animate().scaleX(0.99f).scaleY(0.99f).alpha(0.88f)
                                .setDuration(55).withEndAction {
                                    line.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(75).start()
                                    action()
                                }.start()
                        } else action()
                    }
                }
                row.del?.let { action -> line.setOnLongClickListener { action(); true } }
                // Fixed compact row height prevents a single switch row from stretching into a blank panel.
                card.addView(line, LinearLayout.LayoutParams(-1, dp(if (row.sub.isBlank()) 56 else 66)))
                if (index != rows.lastIndex) {
                    card.addView(View(this).apply {
                        setBackgroundColor(if (Th.dark) 0x1E7A63B8 else 0x187A63B8)
                    }, LinearLayout.LayoutParams(-1, dp(1)).apply { leftMargin = dp(48) })
                }
            }
            col.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = dp(4)
                bottomMargin = dp(4)
            })
            animateIn(card)
        }

        for ((title, rows) in sections) addSection(title, rows)

        // Use the ViewGroup overload. ScrollView.LayoutParams is not publicly constructible in Kotlin.
        scroll.addView(col, -1, -2)
        return scroll
    }

    // ---------------- settings: 6 cards ----------------
    private fun bigCard(icon: String, title: String, sub: String, badge: String?, good: Boolean, thumb: Boolean, dest: String): View {
        val c = lin(false).apply {
            background = glass(18); gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10)); elevation = dp(3).toFloat(); minimumHeight = dp(66)
            setOnClickListener { go(dest) }
        }
        c.put(badgeIcon(icon, 46), dp(46), dp(46), r = 12)
        val t = lin()
        t.put(tv(title, 16f, Th.text, true))
        t.put(tv(sub, 11.5f, Th.mut), t = 2)
        c.put(t, 0, -2, 1f)
        if (thumb) c.put(avatarView(true), dp(40), dp(40), r = 8)
        if (badge != null) c.put(tv(badge, 11f, if (good) 0xFF22C55E.toInt() else Th.ac, true).apply {
            background = shape(if (good) 0x2222C55E else 0x228B5CF6, 12, if (good) 0x6622C55E else 0x668B5CF6, 1)
            setPadding(dp(9), dp(4), dp(9), dp(4))
        }, -2, -2, r = 6)
        c.put(iv("chev", Th.ac), dp(16), dp(16))
        return c
    }

    private fun runDiag() {
        toast("Jaanch chal rahi hai (10-20 sec), beep bhi bajegi...")
        Thread {
            val r = try { Diag.run(this) } catch (e: Throwable) { "Diagnostics error: ${e.message}" }
            runOnUiThread {
                AlertDialog.Builder(this).setTitle("SARA Diagnostics").setMessage(r)
                    .setPositiveButton("Copy") { _, _ ->
                        val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("sara", r)); toast("Copy ho gaya, mujhe bhej do")
                    }.setNegativeButton("Band", null).show()
            }
        }.start()
    }

    private fun googleGuide() {
        val txt = "Ek baar ka kaam (10-15 min, mufat):\n\n" +
            "1) console.cloud.google.com kholo, apne Google account se login, naya Project banao (naam: SARA).\n\n" +
            "2) APIs & Services > Library mein ye 3 Enable karo: Gmail API, Google Calendar API, Google Drive API.\n\n" +
            "3) Google Auth Platform (OAuth consent screen): User type = External. App name = SARA, apni email do. Audience / Test users mein apni Gmail add karo.\n\n" +
            "4) Zaroori: Audience mein 'Publish app' (In production) dabao. Testing mode mein Google ka token 7 din mein khatam ho jata hai aur dobara login karna padta hai. Production mein 'unverified app' ki warning aayegi, wo sirf aapka apna app hai: Advanced > Go to SARA.\n\n" +
            "5) Clients > Create client > Application type: DESKTOP APP. Naam SARA. Create dabao: Client ID aur Client Secret milenge.\n\n" +
            "6) Wo dono is screen mein paste karo, phir 'Google se jodo' dabao. Browser mein Google ka page khulega: apna account chuno, Allow dabao.\n\n" +
            "Password SARA ko kabhi nahi milta. Access kabhi bhi myaccount.google.com > Security > Third-party access se hata sakte ho."
        AlertDialog.Builder(this).setTitle("Google setup guide").setMessage(txt).setPositiveButton("Theek hai", null).show()
    }

    private fun googleScreen(): View {
        val conn = GoogleAuth.connected()
        val cid = Store.s("g_cid")
        return sectionsView(listOf(
            "STATUS" to listOf(
                Row("check", if (conn) "Connected" else "Connect nahi", if (conn) GoogleAuth.email().ifBlank { "Google account" } + " | Gmail, Calendar, Drive" else if (GoogleAuth.configured()) "Ab 'Google se jodo' dabao" else "Pehle neeche Setup karo", badge = onOff(conn))),
            "EK BAAR SETUP" to listOf(
                Row("info", "Setup guide (Urdu, qadam ba qadam)", "Google Cloud mein Client ID kaise banayen", act = { googleGuide() }),
                Row("key", "Client ID", if (cid.isBlank()) "Paste karo" else cid.take(14) + "...", act = { ask("Google Client ID (Desktop app)", cid) { Store.put("g_cid", it.trim()); render(false) } }),
                Row("lock", "Client Secret", if (GVault.has("g_secret")) "Saved (encrypted)" else "Paste karo", act = { ask("Google Client Secret", "") { GVault.save("g_secret", it.trim()); render(false) } })),
            "CONNECT" to listOf(
                Row("globe", if (conn) "Dobara jodo (naya login)" else "Google se jodo", "Browser mein Google ka page khulega, Allow dabao", act = {
                    val e = GoogleAuth.startLogin(this) { msg -> runOnUiThread { toast(msg); render(false) } }
                    if (e != null) toast(e) else toast("Browser mein Google par Allow dabao, phir yahan wapas aao")
                }),
                if (conn) Row("trash", "Disconnect", "SARA ki Google access hata do", danger = true, act = { GoogleAuth.disconnect(); toast("Disconnect ho gaya"); render(false) })
                else Row("info", "Kya kya hoga", "Email padhna/draft/bhejna (bhejne se pehle poochegi), Calendar dekhna/banana, Drive mein dhoondhna. YouTube agle step mein.")),
            "MISAAL" to listOf(Row("info", "Awaaz se", "\"Meri nayi emails batao\", \"Kal 3 baje meeting daalo\", \"Drive mein invoice dhoondo\"."))))
    }

    // ======================= naya Settings hub (tasveer ke mutabiq) =======================
    private class HubTile(val icon: String, val title: String, val sub: String, val c1: Int, val c2: Int, val edge: Int, val route: String)

    private fun netOnline(): Boolean = try {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val c = cm.getNetworkCapabilities(cm.activeNetwork)
        c != null && c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    } catch (_: Throwable) { true }

    private fun tileBg(c1: Int, c2: Int, edge: Int, r: Int): Drawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(c1, c2)).apply { cornerRadius = dp(r).toFloat(); setStroke(dp(2), edge) }

    private fun tileView(t: HubTile): View {
        val box = lin(false).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(13), dp(10), dp(10), dp(10))
            background = tileBg(t.c1, t.c2, t.edge, 26)
            isClickable = true; isFocusable = true
            setOnClickListener { go(t.route) }
        }
        box.put(iv(t.icon, t.edge), dp(34), dp(34), r = 10)
        val labels = lin()
        labels.put(tv(t.title, 15f, 0xFFFFFFFF.toInt(), true).apply { maxLines = 2 }, -2, -2)
        labels.put(tv(t.sub, 11.5f, 0xCCFFFFFF.toInt()).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, -2, -2, t = 2)
        box.put(labels, 0, -2, 1f)
        box.put(iv("chev", 0xFFFFFFFF.toInt()), dp(14), dp(14), l = 4)
        return box
    }

    private fun hubBanner(): View {
        val card = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFF1B1066.toInt(), 0xFF0A1030.toInt())).apply { cornerRadius = dp(30).toFloat(); setStroke(dp(2), 0xFF6D4CFF.toInt()) }
            clipToOutline = true
        }
        card.addView(android.widget.ImageView(this).apply { setImageResource(R.drawable.sara_banner); scaleType = android.widget.ImageView.ScaleType.CENTER_CROP },
            FrameLayout.LayoutParams(dp(190), -1, Gravity.END))
        card.addView(View(this).apply { background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFF0E1238.toInt(), 0x000E1238)) },
            FrameLayout.LayoutParams(dp(90), -1, Gravity.END).apply { rightMargin = dp(100) })
        val left = lin().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(10), dp(10), dp(10)) }
        val top = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
        top.put(iv("crown", 0xFFFFC857.toInt()), dp(40), dp(40), r = 8)
        val names = lin()
        names.put(tv("SARA AI", 26f, 0xFFFFFFFF.toInt(), true), -2, -2)
        names.put(tv("Always With You \u2661", 13f, 0xFFDDD6FE.toInt()), -2, -2)
        top.put(names, -2, -2)
        left.put(top, -2, -2)
        card.addView(left, FrameLayout.LayoutParams(-1, -1))
        val on = netOnline()
        val col = if (on) 0xFF22C55E.toInt() else 0xFFEF4444.toInt()
        val pill = lin(false).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(5), dp(14), dp(5))
            background = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(0xE6061A22.toInt()); setStroke(dp(2), col) }
        }
        pill.put(View(this).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(col) } }, dp(10), dp(10), r = 7)
        pill.put(tv(if (on) "Online" else "Offline", 13f, col, true), -2, -2)
        card.addView(pill, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.BOTTOM).apply { rightMargin = dp(12); bottomMargin = dp(10) })
        return card
    }

    private fun appVersion(): String = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (_: Exception) { "" }

    private fun hubBrain(): View {
        val reports = try { java.io.File(Store.dir(), "research").listFiles()?.size ?: 0 } catch (_: Exception) { 0 }
        return sectionsView(listOf(
            "API KEYS" to listOf(
                Row("key", "Gemini / Google AI Studio Key", Keys.gemText(), badge = onOff(Keys.gemSet()), act = { keyDialog() }),
                Row("brain", "OpenRouter API Key", Keys.orText(), badge = onOff(Keys.orSet()), act = { openRouterKeyDialog() }),
                Row("sparkle", "Extra key (kisi bhi provider ki — auto-detect)", Keys.extraText(), badge = onOff(Keys.extraSet()), act = { extraKeyDialog() }),
                Row("bolt", "Grok (xAI) Key", Keys.xaiText(), badge = onOff(Keys.xaiSet()), act = { xaiKeyDialog() }),
                Row("bolt", "API Keys manager (chaar keys + free models)", "Test, provider auto-detect, free models ki list, model ka haal, limit flags saaf", act = { go("keys") })),
            "MODELS (WEBSITE / APP / RESEARCH)" to listOf(
                Row("brain", "Models ki list", "Gemini ${Router.count("gem")} | OpenRouter ${Router.count("or")} | Grok ${Router.count("xai")} | Extra ${Router.count("ex")}  (tap = dobara analyze)", act = {
                    toast("Saari keys se models analyze ho rahe hain...")
                    Router.refreshAsync { r -> runOnUiThread { toast(r); render(false) } }
                }),
                Row("sliders", "Builder mode", Store.s("bmode", "Auto"), act = { chooseSetting("Builder models", "bmode", "Auto", listOf("Auto", "Gemini", "OpenRouter"), "Auto") }),
                Row("grid", "Apne pasandida models", Store.s("bmodels").ifBlank { "Khali = SARA khud behtareen chunti hai" }, act = {
                    ask("Models comma se alag. OpenRouter ke aage or: lagao. Misaal: gemini-2.5-pro, or:anthropic/claude-sonnet-4", Store.s("bmodels")) { Store.put("bmodels", it.trim()); render(false) }
                }),
                Row("lock", "Paid models ki ijazat", "OFF = sirf muft models (default). ON karne par OpenRouter ke paid models par paisa kat sakta hai", sw = Store.b("allowpaid", false), onSw = { Store.put("allowpaid", it); Router.refreshAsync() }),
                Row("check", "Doosra AI parakhe (review)", "Coder se alag model kaam check karke kamiyan theek karwata hai", sw = Store.b("buildreview", true), onSw = { Store.put("buildreview", it) })),
            "DEEP RESEARCH" to listOf(
                Row("search", "Deep Research", "Bolo: 'research karo ...' (quick / deep / max). Peechhe web par kai zaviyon se dhoondh kar sources ke saath report banati hai"),
                Row("book", "Research reports", "$reports save hui hain (SARA se kaho: research ki report padho)"),
                Row("globe", "Foran search", "Facts / khabrein 2-5 sec mein, browser khole baghair")),
            "PERSONALITY" to listOf(
                Row("smile", "AI Personality", Store.s("persona", "Elegant & Caring"), act = { go("persona") }),
                Row("heart", "Mood & Emotions", "Jazbaat aur andaz", act = { go("mood") }),
                Row("sliders", "Zyada AI settings", "Gemini Live model, text engine, language lock", act = { go("set_ai") }))))
    }

    private fun hubVoice(): View = sectionsView(listOf(
        "ZABAAN AUR AWAAZ" to listOf(
            Row("globe", "Zabaan", Store.s("lang", "Urdu"), act = { chooseSetting("Zabaan", "lang", "Urdu", listOf("Urdu", "Hinglish", "Hindi", "English"), "Urdu") }),
            Row("volume", "Awaaz (voice)", Store.s("voice", "Aoede"), act = { go("voice") }),
            Row("heart", "Emotion style", "Bolne ka andaz", act = { go("emotion") })),
        "HEY SARA" to listOf(
            Row("mic", "Hey Sara (awaaz se jagao)", "Background mein bhi \"Hey Sara\" sun kar jaag jati hai", sw = Store.b("wake", false), onSw = { on ->
                val e = WakeWord.setEnabled(this, on)
                if (e != null) { toast(e); render(false) } else if (on) toast("Chalu. Ab kabhi bhi \"Hey Sara\" bolo")
            }),
            Row("mic", "Wake phrase (apna lafz)", Store.s("wakephrase").ifBlank { "Auto: hey sara / sara ..." }, act = {
                ask("Wake phrase (khali = hey sara / sara). Misaal: ok jaan", Store.s("wakephrase")) { Store.put("wakephrase", it.trim().lowercase()); render(false) }
            }),
            Row("globe", "Wake sunne ki zabaan", Store.s("wakelang", "en-IN"), act = { chooseSetting("Wake zabaan", "wakelang", "en-IN", listOf("en-IN", "en-US", "ur-PK", "hi-IN"), "en-IN") })),
        "CHARACTER KI HARKATEIN" to listOf(
            Row("smile", "Hont awaaz ke saath hilen", "Bolte waqt lip-sync", sw = Store.b("lip", true), onSw = { Store.put("lip", it) }),
            Row("smile", "Aankhen jhapkana", "Qudrati blink", sw = Store.b("blink", true), onSw = { Store.put("blink", it) }),
            Row("sparkle", "Halki harkat (haath)", "Haath aaram se hilta hai", sw = Store.b("anim", true), onSw = { Store.put("anim", it) }))))

    private fun hubConn(): View {
        val waMode = Store.s("waauto", "Off")
        return sectionsView(listOf(
            "ACCOUNTS" to listOf(
                Row("globe", "Google", if (GoogleAuth.connected()) "Connected: ${GoogleAuth.email()} (Gmail, Calendar, Drive)" else "Gmail, Calendar, Drive jodo", badge = onOff(GoogleAuth.connected()), act = { go("google") }),
                Row("play", "YouTube", "Jald aayega (Google ke baad agla qadam). Abhi connect nahi."),
                Row("brain", "OpenRouter", if (Store.s("or_key").isNotBlank()) "Connected" else "Key daalo", badge = onOff(Store.s("or_key").isNotBlank()), act = { go("openrouter") })),
            "MESSAGING" to listOf(
                Row("chat", "WhatsApp Assistant", when (waMode) { "Ask" -> "Draft bana kar poochegi"; "Auto" -> "Khud jawab degi"; else -> "Band hai" }, badge = onOff(waMode != "Off"), act = { go("wa") })),
            "TOOLS" to listOf(
                Row("globe", "Meri Websites", "${Sites.list(this).size} bani hui | Chrome mein kholo", act = { go("sites") }),
                Row("gear", "Termux", if (Termux.installed(this) && Termux.permitted(this)) "Connected" else "Setup chahiye", act = { go("termux") }))))
    }

    private fun hubLook(): View = sectionsView(listOf(
        "CHARACTER" to listOf(
            Row("smile", "Character", "Tasveer badlo, zoom aur hont set karo", act = { go("avatar") }),
            Row("user", "Character Library", "Sab characters", act = { go("characters") }),
            Row("sliders", "Adjust Character", "Zoom, jagah, hont aur background", act = { go("charedit") }),
            Row("sparkle", "Naya Jarvis dashboard (landscape 16:9)", "ON = naya landscape dashboard. OFF = purana portrait SARA home", sw = Store.b("jarvis", true), onSw = { Store.put("jarvis", it); render(false) }),
            Row("monitor", "Live browser (Live Workspace)", "ON = Live Workspace card ke andar SARA ka apna browser. OFF = purani Live Workspace jaisi thi", sw = Store.b("livebrowser", true), onSw = { Store.put("livebrowser", it); jLiveTab = "live"; jLiveSig = ""; render(false) }),
            Row("user", "Dashboard ka naam", brand(), act = { ask("Dashboard ka naam (khali = Mehar Jarvis AI)", Store.s("brand")) { Store.put("brand", it.trim()); render(false) } }),
            Row("sparkle", "Purana (Classic) dashboard", "Sirf tab jab Jarvis dashboard OFF ho: purana blonde character wala home", sw = Store.b("classic", false), onSw = { Store.put("classic", it); render(false) })),
        "LOOK" to listOf(
            Row("palette", "Display & Theme", "Dark / Light / Auto, background", act = { go("display") }),
            Row("palette", "Themes", "Rang", act = { go("themes") }),
            Row("sliders", "Baqi look settings", "Animation, edge glow, background", act = { go("set_look") }))))

    private fun hubMods(): View = sectionsView(listOf(
        "MODULES" to listOf(
            Row("sparkle", "AI Features", "Sab tools ek jagah", act = { go("features") }),
            Row("compass", "Explore", "Nayi cheezein dekho", act = { go("explore") }),
            Row("auto", "Auto Tasks", "Bade kaam khud karti hai", act = { go("tasks") }),
            Row("monitor", "Kaam ki screen", "SARA kya kar rahi hai", act = { go("work") }),
            Row("globe", "Meri Websites", "Bani hui websites aur apps", act = { go("sites") }),
            Row("gear", "Termux", "Code chalane ke liye", act = { go("termux") })),
        "UPDATES" to listOf(
            Row("rocket", "SARA AI Update Center", "Version ${appVersion()} | Cloud se update", act = { go("update") }),
            Row("info", "About", "Version aur madad", act = { go("about") }),
            Row("play", "YouTube module", "Jald aayega")),
        "MADAD" to listOf(
            Row("bolt", "Diagnostics (masla dhoondo)", "Internet, key, awaaz, permissions ka asli test", act = { runDiag() }),
            Row("sliders", "Advanced (sab purani settings)", "Har chhoti setting yahan hai", act = { go("advanced") }))))

    private fun setAi(): View = sectionsView(listOf(
        "GEMINI" to listOf(
            Row("key", "Gemini API Key", Keys.gemText(), badge = onOff(Keys.gemSet()), act = { keyDialog() }),
            Row("globe", "Language", Store.s("lang", "Urdu"), act = { chooseSetting("Language", "lang", "Urdu", listOf("Urdu", "Hinglish", "Hindi", "English"), "Urdu") }),
            Row("lock", "Language Lock", "Hamesha isi zabaan mein jawab", sw = Store.b("langlock", false), onSw = { Store.put("langlock", it) }),
            Row("chat", "Reply style", Store.s("style", "Short"), act = { go("chatpref") })),
        "OPENROUTER" to listOf(
            Row("globe", "OpenRouter API Key", Keys.orText(), badge = onOff(Keys.orSet()), act = { openRouterKeyDialog() }),
            Row("grid", "OpenRouter Model", Store.s("or_model", "openai/gpt-4o-mini"), act = {
                ask("OpenRouter model ID", Store.s("or_model", "openai/gpt-4o-mini")) { if (it.isNotBlank()) Store.put("or_model", it.trim()); render(false) }
            }),
            Row("bolt", "Test OpenRouter", "Key aur model check", act = { testOpenRouter(Store.s("or_key")) })),
        "GROK (xAI) + EXTRA KEY" to listOf(
            Row("bolt", "Grok (xAI) Key", Keys.xaiText(), badge = onOff(Keys.xaiSet()), act = { xaiKeyDialog() }),
            Row("sparkle", "Extra key (auto-detect)", Keys.extraText(), badge = onOff(Keys.extraSet()), act = { extraKeyDialog() }),
            Row("bolt", "API Keys manager", "Chaar keys test + free models", act = { go("keys") })),
        "MADAD" to listOf(
            Row("info", "Connection Test", "Gemini, internet aur logs", act = { go("diag") }))))

    private fun setChar(): View = sectionsView(listOf(
        "CHARACTER" to listOf(
            Row("user", "Character", "Add, change, adjust", act = { go("avatar") }),
            Row("grid", "Character Library", "Saved characters", act = { go("characters") }),
            Row("sliders", "Adjust Character", "Zoom, jagah, hont", act = { go("charedit") })),
        "VOICE & EMOTION" to listOf(
            Row("volume", "Voice", Store.s("voice", "Aoede"), act = { go("voice") }),
            Row("heart", "Emotion & Mood", Store.s("emotion", "Playful Friend") + " | " + Store.s("mood", "Auto"), act = { go("mood") }),
            Row("sparkle", "AI Personality", Store.s("persona", "Elegant & Caring"), act = { go("persona") })),
        "PERSONALIZATION" to listOf(
            Row("smile", "Naam (tumhara aur SARA ka)", Store.s("user").ifEmpty { "Set nahi" } + " | " + name(), act = { editProfile() })),
        "MEMORY & DOCUMENTS" to listOf(
            Row("clock", "Conversations save karo", "Memory chalu", sw = Store.b("memory", true), onSw = { Store.put("memory", it) }),
            Row("brain", "Memory Core", "Yaadein, history", act = { go("memory") }),
            Row("search", "Recall", "Kab kya kaha, dhoondo", act = { openDest("recall") }),
            Row("book", "Documents", "PDF/text se sawal poochho", act = { go("docs") }))))

    private fun setLook(): View = sectionsView(listOf(
        "THEME & BACKGROUND" to listOf(
            Row("monitor", "Display & Theme", Store.s("theme", "Dark") + " | " + Store.s("animMode", "Particles"), act = { go("display") }),
            Row("palette", "Background", bgNames[Store.i("bg", 4).coerceIn(0, bgNames.lastIndex)], act = { chooseBackground() })),
        "ANIMATION & EFFECTS" to listOf(
            Row("sparkle", "Background Animation", "Character ke peeche effects", sw = Store.b("anim", true), onSw = { Store.put("anim", it) }),
            Row("sliders", "Animation Style", Store.s("animMode", "Particles"), act = { chooseSetting("Animation Style", "animMode", "Particles", AnimModes.all, "Particles") }),
            Row("bolt", "Edge Glow", "Sunte/bolte waqt screen ke kinare chamakte hain", sw = Store.b("edgeglow", true), onSw = { Store.put("edgeglow", it) }))))

    private fun setPhone(): View {
        val acc = SaraAccessibilityService.inst != null
        return sectionsView(listOf(
            "PHONE CONTROL" to listOf(
                Row("access", "Phone Control (Accessibility)", if (acc) "ON hai" else "OFF hai | Tap karke ON karo", badge = onOff(acc),
                    act = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }),
                Row("check", "Phone control use karna", "Apps, typing, scroll, tasks", sw = Store.b("phone", true), onSw = { Store.put("phone", it) }),
                Row("play", "Auto Tasks", "Bade kaam khud karna", act = { go("tasks") }),
                Row("lock", "Phone Unlock (awaaz se)", if (Store.b("unlockon", false)) "ON" else "OFF", badge = onOff(Store.b("unlockon", false)), act = { go("unlock") })),
            "WHATSAPP & NOTIFICATIONS" to listOf(
                Row("chat", "WhatsApp Assistant", when (Store.s("waauto", "Off")) { "Ask" -> "Draft bana kar poochegi"; "Auto" -> "Khud jawab degi"; else -> "OFF" }, act = { go("wa") }),
                Row("bell", "Message Reading", "Sirf poochne par padhti hai, kuch save nahi", badge = onOff(Store.b("msgread", false) && listenerOn()), act = {
                    if (!listenerOn()) { Store.put("msgread", true); startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                    else { Store.put("msgread", !Store.b("msgread", false)); if (!Store.b("msgread", false)) { Store.put("wahelper", false); Store.clearIncoming() }; render(false) }
                })),
            "WEBSITES" to listOf(
                Row("globe", "Meri Websites", "${Sites.list(this).size} bani hui | Chrome mein kholo", act = { go("sites") })),
            "TERMUX" to listOf(
                Row("gear", "Termux", if (Termux.installed(this) && Termux.permitted(this)) "Connected" else "Setup chahiye", badge = onOff(Termux.installed(this) && Termux.permitted(this)), act = { go("termux") }))))
    }

    private fun setPriv(): View = sectionsView(listOf(
        "PRIVACY LOCK" to listOf(
            Row("lock", "Privacy Lock", "ON = SARA phone, screen, messages ko bilkul nahi chhoo-ti", sw = Store.b("privlock", false),
                onSw = { Store.put("privlock", it); toast(if (it) "Privacy Lock ON: SARA phone ko haath nahi lagayegi" else "Privacy Lock OFF") })),
        "SARA KYA DEKHTI HAI" to listOf(
            Row("info", "Kab kya dekhti hai (padho)", "Sirf zaroorat par, peeche se kuch nahi", act = { go("privinfo") }),
            Row("clock", "Activity Log", "${Privacy.entries().size} entries | kab kya dekha ya kiya", act = { go("privlog") }),
            Row("shield", "Protected apps", if (Privacy.userList().isEmpty()) "Bank, payment, password apps (pehle se)" else "Pehle se + " + Store.s("privblock").take(30), act = {
                ask("Apni protected apps (package ka hissa, comma se alag). Bank/payment/password pehle se protected hain.", Store.s("privblock")) { Store.put("privblock", it.trim()); render(false) }
            })),
        "OWNER" to listOf(
            Row("shield", "Owner & Mehmaan mode", if (Guest.enabled()) "ON | secret word se owner pehchanti hai" else "Band (apni marzi se on karo)", badge = onOff(Guest.enabled()), act = { go("owner") })),
        "PERMISSIONS" to listOf(
            Row("bolt", "Saari Permissions", "Mic, camera, gallery, notification, battery", act = { go("perms") })),
        "CONFIRMATION" to listOf(
            Row("check", "Bhejne se pehle confirm", "Message bhejne se pehle poochna", sw = Store.b("confirm", true), onSw = { Store.put("confirm", it) }),
            Row("play", "Task: final publish se pehle poochna", "Post/Upload/Create se pehle ek confirm", sw = Store.b("taskconfirm", true), onSw = { Store.put("taskconfirm", it) })),
        "DATA" to listOf(
            Row("shield", "Privacy details", "Memory mitana, data kahan hai", act = { go("privacy") }))))

    private fun privInfo(): View = rowsView(listOf(
        Row("mic", "Microphone", "Sirf jab tum mic dabao (voice session). Chalte waqt upar notification dikhti hai. Band karte hi band."),
        Row("monitor", "Screen padhna", "Sirf jab tumne koi kaam kaha. Har baar Activity Log mein likha jata hai. Bank, payment aur password apps ki screen kabhi nahi padhti."),
        Row("bell", "Notifications", "WhatsApp/SMS sirf poochne par dekhi jati hain. Peeche se kuch jama nahi hota. WhatsApp Assistant ya Auto-Reply tabhi chalta hai jab tumne use khud ON kiya ho."),
        Row("grid", "Gallery, Contacts, Termux", "Sirf jab kaam mein chahiye (jaise 'meri nayi video upload karo' ya 'Ali ko message bhejo'). Kuch bhi bina wajah nahi."),
        Row("globe", "Gemini ko kya jata hai", "Voice session ki awaaz aur text, aur tool ke natije (jaise screen ka text). Screenshot sirf tab jab tasveer dekhni ho. Google Gemini ki apni policy lagu hoti hai."),
        Row("lock", "Tumhare haath mein", "Privacy Lock ON karo to SARA phone ko haath nahi lagati. Activity Log dekho. Poori tarah rokna ho to Settings > Permissions mein Accessibility aur Notification access band karo.")),
        compact = true)

    private fun privLog(): View {
        val l = Privacy.entries()
        val rows = ArrayList<Row>()
        if (l.isEmpty()) rows.add(Row("info", "Abhi koi entry nahi", "SARA ne kuch dekha ya kiya nahi")) else {
            rows.add(Row("trash", "Log saaf karo", danger = true, act = { Privacy.clearLog(); render(false) }))
            for (e in l.take(150)) rows.add(Row("chev", Privacy.label(e.kind) + (if (e.what.isNotEmpty()) " | " + e.what else ""), Privacy.stamp(e.t)))
        }
        return rowsView(rows, compact = true)
    }

    private fun checkUpdate() {
        val url = Store.s("updateurl")
        if (url.isBlank()) {
            ask("Update link (version.json ka URL, jaise GitHub raw link)", "") { if (it.isNotBlank()) { Store.put("updateurl", it.trim()); checkUpdate() } }
            return
        }
        toast("Check ho raha hai...")
        Thread {
            try {
                val body = apiHttp.newCall(Request.Builder().url(url).build()).execute().use { it.body?.string() ?: "" }
                val j = org.json.JSONObject(body)
                val v = j.optString("version")
                val link = j.optString("url")
                val curV = packageManager.getPackageInfo(packageName, 0).versionName ?: ""
                hd.post {
                    if (v.isNotBlank() && v != curV && link.isNotBlank())
                        AlertDialog.Builder(this).setTitle("Naya version $v").setMessage("Abhi $curV hai. Download karun?")
                            .setPositiveButton("Haan") { _, _ -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
                            .setNegativeButton("Baad mein", null).show()
                    else toast("Aap latest version ($curV) par hain")
                }
            } catch (e: Exception) { hd.post { toast("Update check nahi ho saka: " + networkError(e)) } }
        }.start()
    }

    // ---------------- phone unlock ----------------
    private fun savePinDialog() {
        val pin = Store.s("locktype", "PIN") == "PIN"
        val e = EditText(this).apply {
            hint = if (pin) "PIN (4-8 number)" else "Password"
            inputType = if (pin) android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val box = lin().apply { setPadding(dp(20), dp(8), dp(20), 0) }
        box.addView(e)
        AlertDialog.Builder(this).setTitle("Phone ka lock save karo").setView(box)
            .setPositiveButton("Save") { _, _ ->
                val t = e.text.toString()
                if (t.length < 4) toast("Kam az kam 4 character")
                else { toast(if (PinVault.save(t)) "Encrypted save ho gaya" else "Save nahi ho saka"); render(false) }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun unlockScreen(): View {
        val acc = SaraAccessibilityService.inst != null
        return rowsView(listOf(
            Row("access", "Step 1: Accessibility", if (acc) "ON hai" else "OFF | tap karke ON karo", badge = onOff(acc), act = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }),
            Row("lock", "Step 2: Lock ka type", Store.s("locktype", "PIN"), act = { chooseSetting("Lock ka type", "locktype", "PIN", listOf("PIN", "Password"), "PIN") }),
            Row("key", "Step 2: PIN / Password save karo", if (PinVault.has()) "Saved (encrypted) | badalne ke liye tap" else "Save nahi hai", badge = onOff(PinVault.has()), act = { savePinDialog() }),
            Row("power", "Step 3: Voice Unlock", "'SARA, phone unlock karo' kehne par", sw = Store.b("unlockon", false), onSw = {
                if (it && !PinVault.has()) { toast("Pehle PIN/Password save karo"); Store.put("unlockon", false); hd.post { render(false) } }
                else Store.put("unlockon", it)
            }),
            Row("trash", "Saved lock mitao", danger = true, act = { confirm("Saved lock mita dun aur Voice Unlock band kar dun?") { PinVault.clear(); Store.put("unlockon", false); render(false) } }),
            Row("info", "Dhyan rakho", "PIN Android Keystore se encrypt hota hai, kahin bheja nahi jata aur AI ko nahi dikhta. Magar ON hone par tumhari awaaz mein koi bhi 'unlock' bole to phone khul sakta hai. Pattern abhi support nahi. Sirf tab ON rakho jab zaroorat ho.")),
            compact = true)
    }

    // ---------------- termux ----------------
    private var workBox: LinearLayout? = null
    private var workRev = -1
    private val workTick = object : Runnable {
        override fun run() {
            val b = workBox
            if (cur != "work" || b == null) return
            if (Work.rev != workRev) fillWork(b)
            hd.postDelayed(this, 1500)
        }
    }

    private fun kindMark(k: String) = when (k) { "code" -> "[CODE]"; "search" -> "[SEARCH]"; "file" -> "[FILE]"; "res" -> "[NATIJA]"; else -> "[KAAM]" }

    private fun openWorkFile(w: Work.Fil) {
        val u = Work.uriFor(this, w.where)
        if (u == null) { toast("File nahi mili: " + w.where + ". Files app mein Downloads dekho."); return }
        val n = w.name.lowercase()
        val mime = when { n.endsWith(".apk") -> "application/vnd.android.package-archive"; n.endsWith(".zip") -> "application/zip"; n.endsWith(".html") -> "text/html"
            n.endsWith(".png") -> "image/png"; n.endsWith(".jpg") || n.endsWith(".jpeg") -> "image/jpeg"; n.endsWith(".mp4") -> "video/mp4"; n.endsWith(".pdf") -> "application/pdf"; else -> "text/plain" }
        try { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
        catch (e: Exception) { toast("Is file ko kholne wali app nahi. Files app se kholo: " + w.where) }
    }

    private fun shareWorkFile(w: Work.Fil) {
        val u = Work.uriFor(this, w.where)
        if (u == null) { toast("File nahi mili"); return }
        try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("*/*").putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Bhejo")) }
        catch (e: Exception) { toast("Share nahi hua") }
    }

    private fun fillWork(box: LinearLayout) {
        workRev = Work.rev
        box.removeAllViews()
        val files = Work.files()
        box.put(tv("FILES (jo SARA ne di)", 11f, Th.ac, true), t = 4, b = 4)
        if (files.isEmpty()) box.put(tv("Abhi koi file nahi. Zip, APK, tasveer banegi to yahan aayegi.", 12f, Th.mut), b = 8)
        for (w in files.take(20)) {
            val c = lin().apply { background = glass(12); setPadding(dp(10), dp(8), dp(10), dp(8)) }
            c.put(tv(w.name, 13f, Th.text, true))
            c.put(tv(w.where + "  " + Work.time(w.t), 10.5f, Th.mut), b = 4)
            val r = lin(false)
            r.put(tv("Kholo / Install", 12f, Th.ac, true).apply { setPadding(dp(4), dp(6), dp(16), dp(6)); setOnClickListener { openWorkFile(w) } })
            r.put(tv("Share", 12f, Th.ac, true).apply { setPadding(dp(4), dp(6), dp(16), dp(6)); setOnClickListener { shareWorkFile(w) } })
            c.put(r)
            box.put(c, b = 6)
        }
        box.put(tv("LIVE KAAM", 11f, Th.ac, true), t = 8, b = 4)
        val ev = Work.events().asReversed().take(70)
        if (ev.isEmpty()) box.put(tv("SARA abhi kuch nahi kar rahi.", 12f, Th.mut))
        for (e in ev) {
            val c = lin().apply { background = glass(10); setPadding(dp(10), dp(6), dp(10), dp(6)) }
            c.put(tv(kindMark(e.kind) + " " + e.title + "  " + Work.time(e.t), 11f, if (e.kind == "res") Th.mut else Th.text, true))
            if (e.body.isNotBlank()) c.put(tv(e.body, 11f, Th.mut).apply { if (e.kind == "code") typeface = Typeface.MONOSPACE; setTextIsSelectable(true) }, t = 2)
            box.put(c, b = 5)
        }
    }

    private fun workScreen(): View {
        val box = lin().apply { setPadding(dp(4), dp(4), dp(4), dp(24)) }
        workBox = box
        fillWork(box)
        hd.removeCallbacks(workTick)
        hd.postDelayed(workTick, 1500)
        val top = lin()
        val bar = lin(false)
        bar.put(tv("Saaf karo", 13f, Th.ac, true).apply { setPadding(dp(8), dp(8), dp(16), dp(8)); setOnClickListener { Work.clear(); fillWork(box) } })
        top.put(bar)
        top.put(box)
        return ScrollView(this).apply { addView(top) }
    }

    private fun ownerScreen(): View {
        val rows = ArrayList<Row>()
        rows.add(Row("info", "Ye kaise kaam karta hai", "ON karne par SARA bina secret word ke har insaan ko mehmaan samajhti hai: phone ka kaam nahi karti, sirf aam jawab deti hai. Awaaz/chehra se pehchaan nahi, secret word hi check hai."))
        rows.add(Row("key", "Secret word set karo", if (Store.s("owner_hash").isEmpty()) "Abhi set nahi" else "Set hai | tap = badlo", badge = onOff(Store.s("owner_hash").isNotEmpty()), act = {
            ask("Naya secret word (kam az kam 4 harf)", "") { w -> if (w.trim().length >= 4) { Guest.setSecret(w); toast("Secret word set"); render(false) } else toast("Bahut chhota") }
        }))
        rows.add(Row("check", "Owner mode ON", "Secret word ke baghair mehmaan mode", sw = Store.b("owner_on", false), onSw = {
            if (it && Store.s("owner_hash").isEmpty()) { toast("Pehle secret word set karo"); render(false) } else { Store.put("owner_on", it); Guest.reset(); render(false) }
        }))
        rows.add(Row("camera", "Mehmaan ki photo", "Mehmaan ke sawal par ek photo (sirf jab app khuli ho aur camera allowed ho). Band hai to nahi li jati", sw = Store.b("guest_photo", false), onSw = { Store.put("guest_photo", it) }))
        rows.add(Row("book", "Mehmaan ke sawal dekho", "${Guest.entries().size} entries | 30 din baad khud mit jati hain", act = {
            AlertDialog.Builder(this).setTitle("Mehmaan ke sawal").setMessage(Guest.summary()).setPositiveButton("OK", null).show()
        }))
        rows.add(Row("trash", "Mehmaan log mitao", danger = true, act = { confirm("Saare mehmaan sawal aur photos mita doon?") { Guest.clear(); render(false) } }))
        return rowsView(rows)
    }

    private fun termuxScreen(): View {
        val inst = Termux.installed(this)
        val perm = Termux.permitted(this)
        val rows = ArrayList<Row>()
        rows.add(Row("monitor", "Termux install hai?", if (inst) "Haan" else "Nahi | pehle Termux install karo", badge = onOff(inst)))
        rows.add(Row("key", "Step 1: Permission do", if (perm) "Allowed" else "Tap karke allow karo", badge = onOff(perm), act = { requestPermissions(arrayOf(Termux.PERM), 6) }))
        rows.add(Row("gear", "Step 2: Termux mein ek baar ye chalao", "Tap = command copy ho jati hai. Termux mein paste karke Enter dabao", act = {
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("sara", Termux.SETUP_CMD))
            toast("Copy ho gayi. Termux kholo, paste karo, Enter dabao.")
        }))
        rows.add(Row("play", "Termux kholo", act = {
            val i = packageManager.getLaunchIntentForPackage("com.termux")
            if (i != null) startActivity(i) else toast("Termux nahi mila")
        }))
        rows.add(Row("check", "SARA ko Termux ki ijazat", "Awaaz se command chalana", sw = Store.b("termuxon", true), onSw = { Store.put("termuxon", it) }))
        rows.add(Row("shield", "Allow kab poochhein", "Abhi: " + Store.s("termuxmode", "Auto") + " | Auto = sirf khatarnak commands par poochho. Tap = badlo (Auto / Hamesha poochho / Sab)", act = {
            val nx = when (Store.s("termuxmode", "Auto")) { "Auto" -> "Hamesha"; "Hamesha" -> "Sab"; else -> "Auto" }
            Store.put("termuxmode", nx)
            toast("Mode: " + nx + (if (nx == "Sab") " (kuch nahi poochegi, khatarnak bhi chalegi)" else ""))
            render(false)
        }))
        rows.add(Row("monitor", "Commands Termux mein dikhao", "Manzoor ki hui commands terminal mein nazar aati hain", sw = Store.b("termuxshow", true), onSw = { Store.put("termuxshow", it) }))
        rows.add(Row("book", "Termux ki files dekho", "~/sara_sites aur home folder", act = {
            toast("Dekh rahi hoon...")
            Thread {
                val o = Termux.request(applicationContext, "ls -la ~/sara_sites ~")
                hd.post { AlertDialog.Builder(this).setTitle("Termux files").setMessage(o).setPositiveButton("OK", null).show() }
            }.start()
        }))
        rows.add(Row("globe", "Meri Websites", "SARA ki banayi websites", act = { go("sites") }))
        rows.add(Row("bolt", "Test: python --version", "Connection check", act = {
            toast("Chal raha hai...")
            Thread {
                val o = Termux.request(applicationContext, "python --version")
                hd.post { AlertDialog.Builder(this).setTitle("Termux jawab").setMessage(o).setPositiveButton("OK", null).show(); render(false) }
            }.start()
        }))
        val pend = synchronized(Termux.pending) { ArrayList(Termux.pending.values) }
        for (p in pend) rows.add(Row("bell", "Manzoori chahiye: " + p.cmd.take(50), "Allow = tap | Deny = lamba dabao",
            act = { Termux.approve(applicationContext, p.id, true); render(false) },
            del = { Termux.approve(applicationContext, p.id, false); render(false) }))
        val lg = synchronized(Termux.log) { ArrayList(Termux.log) }
        for (l in lg.take(12)) rows.add(Row("chev", l.cmd.take(60), fmt(l.time) + " | " + l.out.take(80) + " | tap = poora dekho",
            act = { AlertDialog.Builder(this).setTitle("Command aur natija").setMessage(l.cmd + "\n\n" + l.out).setPositiveButton("OK", null).show() }))
        rows.add(Row("info", "Kaise kaam karta hai", "Awaaz se bolo: 'Termux mein python version check karo'. Sirf padhne wale commands (version, ls, pwd, date...) seedha chalte hain. Baaki har command ke liye notification mein Allow dabana padta hai, aur wo Termux ke terminal session mein dikhti hain (Termux khol kar dekho; apne aap samne aane ke liye Termux ko 'Display over other apps' ijazat do). Ek baar Termux mein allow-external-apps=true set karna zaroori hai (Step 2)."))
        return rowsView(rows, compact = true)
    }

    // ---------------- websites ----------------
    private fun openSite(n: String) {
        val port = Sites.ensureServer(applicationContext)
        if (port < 0) { toast("Local server start nahi hua"); return }
        val u = Uri.parse(Sites.url(n))
        try { startActivity(Intent(Intent.ACTION_VIEW, u).setPackage("com.android.chrome")) }
        catch (e: Exception) { try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (e2: Exception) { toast("Browser nahi mila") } }
    }

    private fun sitesScreen(): View {
        val rows = ArrayList<Row>()
        val l = Sites.list(this)
        for (d in l) rows.add(Row("globe", d.name, fmt(d.lastModified()) + " | tap = Chrome mein kholo | lamba dabao = hatao",
            act = { openSite(d.name) }, del = { confirm("Ye website hata dun?") { d.deleteRecursively(); render(false) } }))
        if (l.isEmpty()) rows.add(Row("info", "Abhi koi website nahi", "SARA se kaho: 'ek website banao...'"))
        rows.add(Row("info", "Files kahan milengi", "1) SARA ke andar (yahan se khulti hain) 2) Files app > Documents > SARA 3) Termux mein ~/sara_sites/<naam>/index.html"))
        return rowsView(rows, compact = true)
    }

    // ---------------- documents ----------------
    private fun askDoc(name: String) {
        ask("Sawal (khali = khulasa)", "", true) { q ->
            toast("Padh rahi hoon...")
            Thread {
                val r = Docs.ask(applicationContext, name, q)
                hd.post { AlertDialog.Builder(this).setTitle(name).setMessage(r.removePrefix("ERR: ")).setPositiveButton("OK", null).show() }
            }.start()
        }
    }

    private fun docsScreen(): View {
        val rows = ArrayList<Row>()
        rows.add(Row("plus", "Document jodo", "PDF, txt, csv ya tasveer chuno", act = {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 10)
        }))
        for (f in Docs.list(this)) rows.add(Row("book", f.name.take(40), "Tap = sawal poochho | lamba dabao = hatao",
            act = { askDoc(f.name) }, del = { confirm("Ye document hata dun?") { f.delete(); render(false) } }))
        if (Docs.list(this).isEmpty()) rows.add(Row("info", "Abhi koi document nahi", "Upar se file jodo, phir us se sawal poochho"))
        rows.add(Row("info", "Awaaz se bhi", "'Mere document mein ye kya likha hai?' bolo to SARA latest document padh kar jawab degi. Word (.docx) ko pehle PDF bana lo."))
        return rowsView(rows, compact = true)
    }

    private fun advanced(): View = sectionsView(listOf(
        "PURANI SAB SETTINGS" to listOf(
            Row("brain", "AI & Accounts", "Gemini, OpenRouter, Language Lock", act = { go("set_ai") }),
            Row("user", "Character & Conversation", "Mood, Personality, Memory, Documents", act = { go("set_char") }),
            Row("palette", "Appearance & Animation", "Theme, Background, Edge Glow", act = { go("set_look") }),
            Row("access", "Phone & Messaging", "Tasks, Unlock, Websites, Termux", act = { go("set_phone") }),
            Row("shield", "Privacy & Security", "Log, Protected apps, Owner mode", act = { go("set_priv") }),
            Row("monitor", "Kaam ki screen", "SARA kya likh/dhoond rahi hai", act = { go("work") })),
        "HEY SARA" to listOf(
            Row("mic", "Wake phrase (apna lafz)", Store.s("wakephrase").ifBlank { "Auto: hey sara / sara ..." }, act = {
                ask("Wake phrase (khali = hey sara / sara). Misaal: ok jaan", Store.s("wakephrase")) { Store.put("wakephrase", it.trim().lowercase()); render(false) }
            }),
            Row("globe", "Wake sunne ki zabaan", Store.s("wakelang", "en-IN"), act = {
                chooseSetting("Wake zabaan", "wakelang", "en-IN", listOf("en-IN", "en-US", "ur-PK", "hi-IN"), "en-IN")
            })),
        "WEBSITE / APP BUILDER (AI MODELS)" to listOf(
            Row("brain", "Models ki list", "Gemini ${Router.count("gem")} | OpenRouter ${Router.count("or")}  (tap = dobara analyze)", act = {
                toast("Saari keys se models analyze ho rahe hain...")
                Router.refreshAsync { r -> runOnUiThread { toast(r); render(false) } }
            }),
            Row("sliders", "Builder mode", Store.s("bmode", "Auto"), act = {
                chooseSetting("Builder models", "bmode", "Auto", listOf("Auto", "Gemini", "OpenRouter"), "Auto")
            }),
            Row("grid", "Apne pasandida models", Store.s("bmodels").ifBlank { "Khali = SARA khud behtareen chunti hai" }, act = {
                ask("Models comma se alag. OpenRouter ke aage or: lagao. Misaal: gemini-2.5-pro, or:anthropic/claude-sonnet-4", Store.s("bmodels")) { Store.put("bmodels", it.trim()); render(false) }
            }),
            Row("lock", "Paid models ki ijazat", "OFF = sirf muft models (default). ON karne par OpenRouter ke paid models par paisa kat sakta hai", sw = Store.b("allowpaid", false), onSw = { Store.put("allowpaid", it); Router.refreshAsync() }),
            Row("check", "Doosra AI parakhe (review)", "Coder se alag model kaam check karke kamiyan theek karwata hai", sw = Store.b("buildreview", true), onSw = { Store.put("buildreview", it) })),
        "AI ENGINE" to listOf(
            Row("bolt", "Gemini Live Model", Store.s("model").ifBlank { "Auto (khud sahi model dhoondhegi)" }, act = {
                ask("Live model ID (khali = Auto)", Store.s("model")) { Store.put("model", it.trim()); Store.put("modelOkAt", "0"); render(false) }
            }),
            Row("chat", "Text Chat Engine", Store.s("chatProvider", "Gemini"), act = {
                chooseSetting("Text Chat Engine", "chatProvider", "Gemini", listOf("Gemini", "OpenRouter", "Auto (OpenRouter if key is saved)"), "Gemini")
            }),
            Row("globe", "OpenRouter API Key", if (Store.s("or_key").isBlank()) "Save nahi hai" else "Saved **** ${Store.s("or_key").takeLast(4)}", act = { openRouterKeyDialog() }),
            Row("grid", "OpenRouter Model", Store.s("or_model", "openai/gpt-4o-mini"), act = {
                ask("OpenRouter model ID", Store.s("or_model", "openai/gpt-4o-mini")) { if (it.isNotBlank()) Store.put("or_model", it.trim()); render(false) }
            }),
            Row("play", "Task Agent Model", Store.s("agentmodel", Llm.DEFAULT_TEXT_MODEL), act = {
                ask("Task agent Gemini model (khali = default)", Store.s("agentmodel", Llm.DEFAULT_TEXT_MODEL)) { Store.put("agentmodel", it.trim().ifEmpty { Llm.DEFAULT_TEXT_MODEL }); render(false) }
            }),
            Row("palette", "Image Model (logo/banner)", Store.s("imgmodel", "gemini-2.5-flash-image"), act = {
                ask("Gemini image model (chalega nahi to SARA khud design banayegi)", Store.s("imgmodel", "gemini-2.5-flash-image")) { Store.put("imgmodel", it.trim().ifEmpty { "gemini-2.5-flash-image" }); render(false) }
            }),
            Row("search", "Browse OpenRouter Models", "Models ki list", act = { browseOpenRouterModels() }),
            Row("bolt", "Test OpenRouter", "Key aur model check", act = { testOpenRouter(Store.s("or_key")) })
        ),
        "CONNECTION" to listOf(
            Row("bolt", "Auto Reconnect", "Connection toote to khud dobara judna", sw = Store.b("reconnect", true), onSw = { Store.put("reconnect", it) }),
            Row("clock", "Lambi Baat (Session Resume)", "Lambi baat-cheet na toote", sw = Store.b("extras", true), onSw = { Store.put("extras", it) }),
            Row("mic", "Bolte waqt mic band", "Apni awaaz se khud ko na roke (speaker par ON rakho)", sw = Store.b("halfduplex", true), onSw = { Store.put("halfduplex", it) }),
            Row("info", "Diagnostics", "Connection test, log aur crash report", act = { go("diag") })
        ),
        "PHONE CONTROL" to listOf(
            Row("access", "Phone Control", "Apps, reading, typing, gestures", sw = Store.b("phone", true), onSw = { Store.put("phone", it) }),
            Row("check", "Task: final publish se pehle poochna", "Post/Upload/Create dabane se pehle ek baar confirm", sw = Store.b("taskconfirm", true), onSw = { Store.put("taskconfirm", it) }),
            Row("monitor", "Screen Vision", "Screenshot se screen samajhna", sw = Store.b("vision", true), onSw = { Store.put("vision", it) }),
            Row("lock", "Screen Lock Automation", "Voice se lock", sw = Store.b("lockauto", true), onSw = { Store.put("lockauto", it) }),
            Row("bell", "Message Reading", "Sirf poochne par padhti hai, kuch save nahi", badge = onOff(Store.b("msgread", false) && listenerOn()), act = {
                if (!listenerOn()) {
                    Store.put("msgread", true)
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                } else {
                    val enabled = !Store.b("msgread", false)
                    Store.put("msgread", enabled)
                    if (!enabled) { Store.put("wahelper", false); Store.clearIncoming() }
                    render(false)
                }
            }),
            Row("send", "WhatsApp Smart Reply (live)", "Aaye message live baat mein batana", sw = Store.b("wahelper", false), onSw = { enabled ->
                Store.put("wahelper", enabled)
                if (enabled) {
                    Store.put("msgread", true)
                    if (!listenerOn()) startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) else render(false)
                } else { Store.clearIncoming(); render(false) }
            })
        ),
        "CHARACTER & DISPLAY" to listOf(
            Row("smile", "Eye Blink", "Default character par", sw = Store.b("blink", true), onSw = { Store.put("blink", it) }),
            Row("volume", "Lip Sync", "Awaaz ke saath hont", sw = Store.b("lip", true), onSw = { Store.put("lip", it) }),
            Row("sparkle", "Background Animation", "Character ke peeche effects", sw = Store.b("anim", true), onSw = { Store.put("anim", it) }),
            Row("sliders", "Animation Style", Store.s("animMode", "Particles"), act = {
                chooseSetting("Animation Style", "animMode", "Particles", AnimModes.all, "Particles")
            }),
            Row("palette", "Theme", Store.s("theme", "Dark"), act = { chooseSetting("Theme", "theme", "Dark", listOf("Dark", "Light", "Auto"), "Dark") }),
            Row("palette", "Background", bgNames[Store.i("bg", 4).coerceIn(0, 4)], act = { chooseBackground() })
        ),
        "CHAT & MEMORY" to listOf(
            Row("chat", "AI Chat (likh kar)", "SARA se text conversation", act = { go("chat") }),
            Row("sparkle", "AI Personality", Store.s("persona", "Elegant & Caring"), act = {
                chooseSetting("AI Personality", "persona", "Elegant & Caring", listOf("Elegant & Caring", "Playful & Sweet", "Calm & Wise", "Energetic & Fun", "Professional"), "Elegant & Caring")
            }),
            Row("chat", "Reply Style", Store.s("style", "Short"), act = {
                chooseSetting("Reply Style", "style", "Short", listOf("Short", "Normal", "Detailed"), "Short")
            }),
            Row("brain", "Conversation History save", "Chats Memory Core mein", sw = Store.b("memory", true), onSw = { Store.put("memory", it) }),
            Row("clock", "Conversation History", "Purani chats", act = { go("history") }),
            Row("shield", "Privacy & Security", "Data aur confirmation", act = { go("privacy") })
        ),
        "SHORTCUTS" to listOf(
            Row("play", "TikTok", "App ya website kholo", act = { openSocialApp("com.zhiliaoapp.musically", "https://www.tiktok.com") }),
            Row("globe", "Facebook", "App ya website kholo", act = { openSocialApp("com.facebook.katana", "https://www.facebook.com") }),
            Row("play", "YouTube", "App ya website kholo", act = { openSocialApp("com.google.android.youtube", "https://www.youtube.com") }),
            Row("chat", "WhatsApp", "App kholo", act = { openSocialApp("com.whatsapp", "https://www.whatsapp.com") }),
            Row("compass", "Explore", "Features dhoondo", act = { go("explore") }),
            Row("grid", "AI Features", "Feature shortcuts", act = { go("features") })
        ),
        "DATA" to listOf(
            Row("trash", "Memory & Chats mitao", "Saved facts aur conversations", danger = true, act = {
                confirm("Saari yaaddasht aur chats mit jayengi. Pakka?") { Store.clearMemory(); Brain.msgs.clear(); render(false); toast("Mit gaya") }
            }),
            Row("power", "Reset App", "Sab settings aur data mitao", danger = true, act = {
                confirm("Saari memory, chats aur settings mit jayengi. Pakka?") { Brain.stop(); Store.resetAll(); stack.clear(); cur = "home"; render() }
            })
        )
    ))

    private fun moodScreen(): View = rowsView(listOf(
        Row("heart", "Emotion style", Store.s("emotion", "Playful Friend"), act = { chooseSetting("Emotion Style", "emotion", "Playful Friend", emotions, "Playful Friend") }),
        Row("sparkle", "Mood", Store.s("mood", "Auto") + (if (Store.s("mood", "Auto") == "Auto") " (abhi: ${Mood.current()})" else ""), act = {
            chooseSetting("Mood", "mood", "Auto", Mood.modes, "Auto")
        }),
        Row("bolt", "Nok-jhonk level", Store.s("spice", "Medium"), act = { chooseSetting("Nok-jhonk level", "spice", "Medium", Mood.spices, "Medium") }),
        Row("smile", "Khud poochna (chup kyun ho?)", "Tum chup raho to SARA khud baat chhede", sw = Store.b("nudge", true), onSw = { Store.put("nudge", it) }),
        Row("bolt", "Khud sochna (ijazat ke saath)", "Kaam ke baad SARA agla qadam sochkar poochhti hai; haan kahoge tabhi karegi", sw = Store.b("autothink", true), onSw = { Store.put("autothink", it) }),
        Row("info", "Note", "Ye sab halka-phulka mazaak hai. SARA hamesha AI hi rehti hai aur tum sach mein pareshan lago to mazaak band karke saath deti hai. Badlav agli baar baat shuru hone par lagu honge.")
    ), compact = true)

    private fun mediaPerms(): Array<String> =
        if (Build.VERSION.SDK_INT >= 33) arrayOf("android.permission.READ_MEDIA_VIDEO", "android.permission.READ_MEDIA_IMAGES")
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    private fun hasMedia() = mediaPerms().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    private fun hasContacts() = checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    private fun waScreen(): View {
        val mode = Store.s("waauto", "Off")
        val rows = ArrayList<Row>()
        rows.add(Row("chat", "WhatsApp Assistant", when (mode) {
            "Ask" -> "Ask: jawab ka draft bana kar notification mein poochegi"
            "Auto" -> "Auto: khud chhota jawab bhejegi"
            else -> "OFF"
        }, badge = onOff(mode != "Off" && listenerOn()), act = {
            val opts = arrayOf("Off (kuch nahi karegi)", "Ask (draft bana kar poochegi)", "Auto (khud chhota jawab bhejegi)")
            val vals = listOf("Off", "Ask", "Auto")
            AlertDialog.Builder(this).setTitle("WhatsApp Assistant")
                .setSingleChoiceItems(opts, vals.indexOf(mode).coerceAtLeast(0)) { d, w ->
                    d.dismiss()
                    val pick = vals[w]
                    val doIt = {
                        Store.put("waauto", pick)
                        if (pick != "Off" && !listenerOn()) {
                            toast("Notification access ON karo")
                            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        }
                        render(false)
                    }
                    if (pick == "Auto") confirm("Auto mode mein SARA tumhari taraf se jawab bhejegi (paise, OTP, pakke waade jaise message chhor kar). Message ka text AI (Gemini) ko jayega. Pakka?") { doIt() }
                    else doIt()
                }.setNegativeButton("Cancel", null).show()
        }))
        rows.add(Row("check", "Groups mein bhi", "Sirf jab seedha tumse poochha ho", sw = Store.b("wagroup", false), onSw = { Store.put("wagroup", it) }))
        rows.add(Row("lock", "Block list", Store.s("wablock").ifBlank { "Khali | in naamon ko kabhi jawab nahi" }, act = {
            ask("Naam (comma se alag karo)", Store.s("wablock")) { Store.put("wablock", it); render(false) }
        }))
        rows.add(Row("clock", "Reply Limit (ghante mein)", if (Store.i("wamax", 60) >= 999) "Unlimited (lagatar)" else Store.i("wamax", 60).toString(), act = {
            val names = arrayOf("20", "60 (default)", "150", "Unlimited (lagatar)")
            val vals = listOf(20, 60, 150, 999)
            AlertDialog.Builder(this).setTitle("Reply Limit (ghante mein)")
                .setSingleChoiceItems(names, vals.indexOf(Store.i("wamax", 60)).coerceAtLeast(0)) { d, w -> Store.put("wamax", vals[w]); d.dismiss(); render(false) }
                .setNegativeButton("Cancel", null).show()
        }))
        val dly = Store.i("wadelay", -1)
        rows.add(Row("bolt", "Jawab ki der", when { dly < 0 -> "Natural (likhne jitni, 2-6 sec)"; dly == 0 -> "Foran (0 sec)"; else -> "$dly sec" }, act = {
            val names = arrayOf("Natural (insaan jaisi, default)", "Foran (0 sec)", "Fast (15 sec)", "Normal (30 sec)")
            val vals = listOf(-1, 0, 15, 30)
            AlertDialog.Builder(this).setTitle("Jawab ki der")
                .setSingleChoiceItems(names, vals.indexOf(dly).coerceAtLeast(0)) { d, w -> Store.put("wadelay", vals[w]); d.dismiss(); render(false) }
                .setNegativeButton("Cancel", null).show()
        }))
        rows.add(Row("check", "Sirf in logon ko jawab", Store.s("waallow").ifBlank { "Khali = sab ko (naam comma se alag)" }, act = {
            ask("Sirf in naamon ko jawab (comma se alag). Khali = sab", Store.s("waallow")) { Store.put("waallow", it); render(false) }
        }))
        rows.add(Row("smile", "Logon ke baare mein note", Store.s("wanotes").ifBlank { "Jaise: Ali mera bhai hai, Boss se adab se baat karo" }, act = {
            ask("Kis se kaise baat karni hai (SARA isi hisaab se jawab likhegi)", Store.s("wanotes"), true) { Store.put("wanotes", it); render(false) }
        }))
        rows.add(Row("clock", "Raat ko khamoshi (10pm-7am)", "Is waqt jawab nahi deti", sw = Store.b("waquiet", false), onSw = { Store.put("waquiet", it) }))
        rows.add(Row("user", "Contacts se naam dhoondhna", if (hasContacts()) "Allowed" else "Tap karke allow karo (naam se message ke liye)", badge = onOff(hasContacts()),
            act = { if (!hasContacts()) requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 4) }))
        rows.add(Row("bell", "Notification access", if (listenerOn()) "Allowed" else "Tap karke allow karo", badge = onOff(listenerOn()),
            act = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }))
        val log = WaAuto.entries().take(12)
        if (log.isEmpty()) rows.add(Row("info", "Log", "Abhi koi message handle nahi hua"))
        for (e in log) rows.add(Row("chat", e.who + ": " + e.msg.take(40), fmt(e.t) + " | " + e.reply.take(70)))
        rows.add(Row("info", "Kaise kaam karta hai", "Peechhe aaye kai messages ek saath padh kar ek jawab banati hai. Paise, OTP, emergency, photo/voice par jawab nahi deti, sirf notification se batati hai. Har contact ko ghante mein 6 se zyada jawab nahi. Sab jawab direct-reply se jate hain, WhatsApp kholna nahi padta."))
        return rowsView(rows, compact = true)
    }

    private fun diagScreen(): View {
        val sc = ScrollView(this)
        val col = lin().apply { setPadding(dp(14), dp(4), dp(14), dp(24)) }
        sc.addView(col)
        col.put(tv("Accessibility: ${onOff(SaraAccessibilityService.inst != null)}   Notification access: ${onOff(listenerOn())}   Mic: ${onOff(hasMic())}", 12f, Th.text), b = 8)
        val res = tv("", 12f, Th.mut)
        fun btn(t: String, click: () -> Unit) {
            col.put(tv(t, 13f, Th.text, true).apply {
                gravity = Gravity.CENTER; background = glass(14); setPadding(dp(12), dp(11), dp(12), dp(11))
                setOnClickListener { click() }
            }, b = 6)
        }
        btn("Gemini Live test karo") {
            val key = Store.s("key").trim()
            if (key.isEmpty()) { res.text = "Pehle API key save karo."; return@btn }
            res.text = "Test ho raha hai..."
            Thread {
                val out = try { checkGeminiFull(key) } catch (e: Exception) { networkError(e) }
                hd.post { if (!isFinishing) res.text = out }
            }.start()
        }
        col.put(res, b = 10)
        val crash = CrashLog.read(this)
        if (crash != null) {
            col.put(tv("Pichla crash:", 12f, Th.text, true))
            col.put(tv(crash.take(1500), 10f, Th.mut).apply { setTextIsSelectable(true) }, b = 6)
            btn("Crash log mitao") { CrashLog.clear(this); render(false) }
        }
        col.put(tv("Log (aakhri 80 lines):", 12f, Th.text, true), t = 6)
        col.put(tv(Brain.diag().ifBlank { "(abhi koi log nahi)" }, 10f, Th.mut).apply { setTextIsSelectable(true) }, b = 8)
        btn("Log copy karo") {
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(android.content.ClipData.newPlainText("sara", Brain.diag() + "\n" + (CrashLog.read(this) ?: "")))
            toast("Copy ho gaya")
        }
        return sc
    }

    private fun checkGeminiFull(key: String): String {
        val base = checkGeminiKey(key)
        if (!base.startsWith("Gemini API key valid")) return base
        val cur = Store.s("model").ifEmpty { Brain.DEFAULT_MODEL }
        val models = try { LiveModels.list(key) } catch (e: Exception) { return base + "\nLive models ki list nahi mili: " + (e.message ?: "") }
        if (models.isEmpty()) return base + "\nIs key ko koi Live (voice) model nahi mila. Voice ke liye Live access wali key chahiye."
        val m = if (models.contains(cur)) cur else models.first()
        val r = LiveModels.test(key, m)
        if (r == "OK") {
            Store.put("modelOk", m); Store.put("modelOkAt", System.currentTimeMillis().toString())
            return base + "\nLive voice model '" + m + "' chal raha hai (OK)."
        }
        return base + "\nLive model '" + m + "' test fail: " + r
    }

    private fun openSocialApp(packageName: String, fallbackUrl: String) {
        try {
            val launch = packageManager.getLaunchIntentForPackage(packageName)
            if (launch != null) {
                startActivity(launch)
            } else {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)))
            }
        } catch (_: Exception) {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl))) }
            catch (_: Exception) { toast("App ya website open nahi ho saka") }
        }
    }

    private fun networkError(e: Exception): String = when (e) {
        is UnknownHostException -> "OpenRouter server ka DNS resolve nahi hua. Wi-Fi/mobile data ya Private DNS check karke Retry karo."
        is SocketTimeoutException -> "OpenRouter response timeout. Network slow hai; Retry karo."
        is SSLException -> "Secure connection (TLS) fail hui. Date/time aur network check karo."
        else -> "Network error: ${e.localizedMessage ?: e.javaClass.simpleName}"
    }

    private fun apiError(code: Int, body: String): String {
        val detail = try {
            val root = org.json.JSONObject(body)
            root.optJSONObject("error")?.optString("message")
                ?: root.optString("message").takeIf { it.isNotBlank() }
                ?: body.take(180)
        } catch (_: Exception) { body.take(180) }
        return when (code) {
            400 -> "Request ghalat hai (400): $detail"
            401 -> "API key ghalat ya revoke ho chuki hai (401)."
            402 -> "Account mein credits/billing ka masla (402): $detail"
            403 -> "Access mana hai (403): $detail"
            404 -> "Endpoint ya model nahi mila (404): $detail"
            429 -> "Rate limit hai; kuch dair baad dobara try karo."
            in 500..599 -> "Provider server error ($code). Baad mein dobara try karo."
            else -> "API error ($code): $detail"
        }
    }

    private fun checkGeminiKey(key: String): String {
        val url = "https://generativelanguage.googleapis.com/v1beta/models?key=${Uri.encode(key)}"
        val request = Request.Builder().url(url).get().build()
        return apiHttp.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (response.isSuccessful) {
                val count = try { org.json.JSONObject(body).optJSONArray("models")?.length() ?: 0 } catch (_: Exception) { 0 }
                "Gemini API key valid hai. Models response received${if (count > 0) " ($count models)" else ""}."
            } else apiError(response.code, body)
        }
    }

    private fun openRouterGet(key: String, path: String): okhttp3.Response {
        val request = Request.Builder()
            .url("https://openrouter.ai/api/v1/$path")
            .header("Authorization", "Bearer $key")
            .header("Accept", "application/json")
            .header("X-OpenRouter-Title", "SARA AI Android")
            .get().build()
        return apiHttp.newCall(request).execute()
    }

    private fun verifyOpenRouterKey(key: String): Pair<String, Boolean> {
        if (key.isBlank()) return Pair("OpenRouter API key khali hai.", false)
        return openRouterGet(key, "key").use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) return@use Pair(apiError(response.code, body), false)
            val data = try { org.json.JSONObject(body).optJSONObject("data") } catch (_: Exception) { null }
            val label = data?.optString("label").orEmpty()
            val remaining = data?.opt("limit_remaining")?.toString()?.takeIf { it != "null" }
            Pair("OpenRouter key verified${if (label.isNotBlank()) " ($label)" else ""}${if (remaining != null) " | remaining limit: $remaining" else ""}.", true)
        }
    }

    private fun checkOpenRouterKey(key: String): Pair<String, List<Pair<String, String>>> {
        val verified = verifyOpenRouterKey(key)
        if (!verified.second) return Pair(verified.first, emptyList())
        val keyInfo = verified.first
        // The documented /models endpoint returns the public text catalog; key validity is checked above.
        openRouterGet(key, "models?output_modalities=text&limit=500").use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) return Pair("$keyInfo ${apiError(response.code, body)}", emptyList())
            val data = try { org.json.JSONObject(body).optJSONArray("data") } catch (_: Exception) { null }
            val models = ArrayList<Pair<String, String>>()
            if (data != null) for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val id = item.optString("id").trim()
                if (id.isNotEmpty()) models.add(id to item.optString("name", id))
            }
            return if (models.isNotEmpty()) Pair("$keyInfo ${models.size} text models loaded.", models)
            else Pair("$keyInfo Model catalog empty aayi. Model ID manually enter kar sakte ho.", emptyList())
        }
    }

    private fun testOpenRouterModel(key: String, model: String): String {
        if (model.isBlank()) return "OpenRouter model ID select karo."
        val messages = org.json.JSONArray().put(
            org.json.JSONObject().put("role", "user").put("content", "Reply with OK only.")
        )
        val body = org.json.JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("max_tokens", 8)
            .put("stream", false)
            .toString()
            .toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder()
            .url("https://openrouter.ai/api/v1/chat/completions")
            .header("Authorization", "Bearer $key")
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("X-OpenRouter-Title", "SARA AI Android")
            .post(body)
            .build()
        return apiHttp.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) return@use apiError(response.code, raw)
            val answer = try {
                org.json.JSONObject(raw).optJSONArray("choices")?.optJSONObject(0)
                    ?.optJSONObject("message")?.optString("content").orEmpty()
            } catch (_: Exception) { "" }
            if (answer.isBlank()) "API key valid, lekin selected model ne readable response nahi diya."
            else "Connection successful | selected model replied."
        }
    }

    private fun keyDialog() {
        val box = lin().apply { setPadding(dp(20), dp(8), dp(20), 0) }
        val e = EditText(this).apply {
            hint = "AIza..."
            setText(Store.s("key"))
            setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val spinner = ProgressBar(this).apply { visibility = View.GONE; isIndeterminate = true }
        val res = tv("API key phone par save hogi.", 11f, Th.mut)
        box.addView(e)
        box.addView(spinner, LinearLayout.LayoutParams(dp(28), dp(28)).apply { topMargin = dp(8) })
        box.addView(res)
        val dlg = AlertDialog.Builder(this).setTitle("Gemini API Key")
            .setView(box).setPositiveButton("Save", null)
            .setNegativeButton("Test", null).setNeutralButton("Paste", null).create()
        dlg.show()
        dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val text = cm.primaryClip?.getItemAt(0)?.text?.toString()?.trim()
            if (!text.isNullOrEmpty()) e.setText(text) else res.text = "Clipboard khali hai."
        }
        dlg.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            val key = e.text.toString().trim()
            if (key.isBlank()) { res.text = "Pehle API key paste karo."; return@setOnClickListener }
            spinner.visibility = View.VISIBLE
            res.text = "Gemini se secure connection test ho raha hai..."
            dlg.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = false
            Thread {
                val result = try { checkGeminiFull(key) } catch (ex: Exception) { networkError(ex) }
                hd.post {
                    if (!isFinishing && dlg.isShowing) {
                        spinner.visibility = View.GONE
                        res.text = result
                        dlg.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = true
                    }
                }
            }.start()
        }
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val key = e.text.toString().trim()
            if (key.isBlank()) { res.text = "API key khali hai."; return@setOnClickListener }
            Keys.saveGem(key)          // save + Router.onKeyChanged() (purane limit/cooldown flags saaf)
            Router.refreshAsync { r -> runOnUiThread { toast("Gemini key save + limits reset: $r") } }
            dlg.dismiss()
            render()
        }
    }

    private fun openRouterScreen(): View = rowsView(listOf(
        Row("key", "OpenRouter API Key", if (Store.s("or_key").isBlank()) "Not saved | Paste, test and save" else "Saved **** ${Store.s("or_key").takeLast(4)}", act = { openRouterKeyDialog() }),
        Row("grid", "Model ID", Store.s("or_model", "openai/gpt-4o-mini"), act = { ask("OpenRouter Model ID", Store.s("or_model", "openai/gpt-4o-mini")) { if (it.isNotBlank()) Store.put("or_model", it.trim()); render() } }),
        Row("search", "Browse models", "Fetch models accessible to this key", act = { browseOpenRouterModels() }),
        Row("bolt", "Test connection", "Checks authenticated model access", act = { testOpenRouter(Store.s("or_key")) }),
        Row("info", "Info", "OpenRouter typed AI Chat is used when Text Chat Engine is set to OpenRouter. Live voice, camera analysis and phone-control tools continue to use Gemini Live.")
    ), compact = true)

    // ---------------- API keys manager (sab kuch ek jagah, Keys.kt) ----------------
    /** Aakhri "Key Test" ke nateeje (is page par rehte hain) */
    private var keyTest: List<Keys.Res>? = null

    private fun keysPage(): View {
        val sections = ArrayList<Pair<String, List<Row>>>()
        sections.add("API KEYS — 4 SLOTS (poori key kabhi screen par nahi, sirf aakhri 4 harf)" to listOf(
            Row("key", "1) Gemini / Google AI Studio key", Keys.gemText(), badge = onOff(Keys.gemSet()), act = { keyDialog() }),
            Row("globe", "2) OpenRouter key", Keys.orText(), badge = onOff(Keys.orSet()), act = { openRouterKeyDialog() }),
            Row("sparkle", "3) Extra key — koi bhi provider (auto-detect)", Keys.extraText(), badge = onOff(Keys.extraSet()), act = { extraKeyDialog() }),
            Row("bolt", "4) Grok (xAI) key", Keys.xaiText(), badge = onOff(Keys.xaiSet()), act = { xaiKeyDialog() })))

        val t = ArrayList<Row>()
        t.add(Row("bolt", "Key Test (ping) — chaaron slots", "Gemini normal + Gemini web search + OpenRouter + Extra + Grok: ek ek chhoti call (thode tokens kharch honge)", act = { keyTestAll() }))
        val res = keyTest
        if (res == null) t.add(Row("info", "Abhi test nahi hua", "Upar wala button dabao: chaaron keys ki chhoti test calls (10-50 second)"))
        else for (r in res) t.add(Row(if (r.ok) "check" else "circle", r.name,
            (if (r.ok) "CHAL RAHA" else "FAIL") + (if (r.code > 0) " (HTTP ${r.code})" else "") + " — " + r.detail,
            badge = onOff(r.ok), danger = !r.ok))
        sections.add("KEY TEST" to t)

        val free = ArrayList<Row>()
        free.add(Row("search", "Sab keys analyze + free models dhoondo", "Har key khud test hoti hai: provider ka naam, official site, kitne models aur sirf FREE models (Claude/DeepSeek/Grok/Gemini...)", act = { keyAnalyzeAll() }))
        val rep = Keys.report().sortedBy { slotOrder(it.slot) }
        if (rep.isEmpty()) free.add(Row("info", "Abhi analyze nahi hua", "Upar wala button dabao: har key ke andar ke models aur free models alag dikhenge"))
        else for (a in rep) {
            val slotName = Keys.slotLabel(a.slot)
            if (a.ok) {
                val fv = if (a.free.isEmpty()) "koi free model nahi mila" else a.free.take(12).joinToString(", ") + (if (a.free.size > 12) " ... (+${a.free.size - 12} aur)" else "")
                free.add(Row("check", "$slotName — ${a.providerName}", "Models: ${a.total} | FREE: ${a.free.size} | ${a.site} | FREE list: $fv", badge = "ON"))
            } else free.add(Row("circle", "$slotName — ${a.providerName.ifBlank { "analyze fail" }}",
                (if (a.detail.isNotBlank()) a.detail else "key save nahi / analyze fail").take(180), badge = "FAIL", danger = true))
        }
        sections.add("FREE MODELS (har key ke andar se)" to free)

        val lim = ArrayList<Row>()
        lim.add(Row("refresh", "Limit flags saaf karo", "Cooldown / dead / roz-ki-limit / web-search quota flags foran saaf", act = {
            toast(Keys.clearLimits()); keyTest = null; render(false)
        }))
        val health = try { Router.health() } catch (_: Throwable) { emptyList<Router.Health>() }
        if (health.isEmpty()) lim.add(Row("info", "Model ka haal", "Abhi list khali hai — pehle key save karo"))
        else for (h in health) lim.add(Row(
            when (h.state) { "band" -> "circle"; "limit" -> "clock"; else -> "check" },
            h.model, h.sub(),
            badge = when (h.state) { "band" -> "BAND"; "limit" -> "LIMIT"; else -> "ON" },
            danger = h.state == "band"))
        sections.add("MODELS KA HAAL (jadwal)" to lim)

        sections.add("KEYS AUR PRIVACY" to listOf(
            Row("shield", "Phone par encrypted", "Chaaron keys (Gemini, OpenRouter, Extra, Grok) Android Keystore mein encrypt hoti hain. Screen par sirf aakhri 4 harf; log ya report mein poori key kabhi nahi."),
            Row("trash", "Gemini key hatao", "Sirf tab jab aap khud chahein", danger = true, act = { askClearKey("gem") }),
            Row("trash", "OpenRouter key hatao", "Slot 2 ki key hatao", danger = true, act = { askClearKey("or") }),
            Row("trash", "Extra key hatao", "Slot 3 ki key + provider info hatao", danger = true, act = { askClearKey("extra") }),
            Row("trash", "Grok (xAI) key hatao", "Slot 4 ki key hatao", danger = true, act = { askClearKey("xai") })))
        return sectionsView(sections)
    }

    private fun slotOrder(s: String): Int = when (s) { "gem" -> 1; "or" -> 2; "extra" -> 3; "xai" -> 4; else -> 9 }

    private fun askClearKey(slot: String) {
        val label = Keys.slotLabel(slot)
        AlertDialog.Builder(this).setTitle("$label key hatana hai?")
            .setMessage("Key phone se hata di jayegi. Baad mein phir se paste kar sakte ho.")
            .setPositiveButton("Hatao") { _, _ ->
                when (slot) { "gem" -> Keys.clearGem(); "or" -> Keys.clearOr(); "xai" -> Keys.clearXai(); else -> Keys.clearExtra() }
                keyTest = null; toast("$label key hata di"); render(false)
            }.setNegativeButton("Cancel", null).show()
    }

    private fun keyTestAll() {
        if (!Keys.gemSet() && !Keys.orSet() && !Keys.extraSet() && !Keys.xaiSet()) { toast("Pehle koi key save karo"); return }
        val dlg = AlertDialog.Builder(this).setTitle("Key Test (ping) — chaaron slots")
            .setMessage("Gemini normal, Gemini + web search, OpenRouter, Extra aur Grok par ek ek chhoti call ja rahi hai...")
            .setNegativeButton("Band", null).create()
        dlg.show()
        Thread {
            val r: List<Keys.Res> = try { Keys.testAll() } catch (e: Exception) { ArrayList<Keys.Res>() }
            hd.post {
                keyTest = r
                try { if (dlg.isShowing) dlg.dismiss() } catch (_: Exception) { }
                if (!isFinishing) { render(false); toast("Key Test: ${r.count { it.ok }}/${r.size} chal rahe") }
            }
        }.start()
    }

    private fun analysisText(a: Keys.Analysis): String {
        if (!a.ok) return "FAIL${if (a.code > 0) " (HTTP ${a.code})" else ""}: ${a.detail}\n${a.providerName.ifBlank { "" }}"
        val sb = StringBuilder()
        sb.append("CHAL RAHA: ").append(a.providerName).append(" (").append(a.site).append(")\n")
        sb.append("Models: ").append(a.total).append(" | FREE: ").append(a.free.size)
        if (a.free.isNotEmpty()) {
            sb.append("\nFREE models:\n")
            for (m in a.free.take(30)) sb.append("- ").append(m).append("\n")
            if (a.free.size > 30) sb.append("... aur ").append(a.free.size - 30).append(" free models\n")
        } else sb.append("\n(Is key/plan mein free models ki list khali aayi — paid models ke liye 'Paid models ki ijazat' ON karni hogi)")
        return sb.toString()
    }

    private fun keyAnalyzeAll() {
        val dlg = AlertDialog.Builder(this).setTitle("Sab keys analyze")
            .setMessage("Chaaron keys check ho rahi hain: provider ka naam, test, models aur FREE models...")
            .setNegativeButton("Band", null).create()
        dlg.show()
        Thread {
            val r: List<Keys.Analysis> = try { Keys.analyzeAll() } catch (e: Exception) { ArrayList<Keys.Analysis>() }
            try { Router.refresh(true) } catch (_: Throwable) { }
            hd.post {
                try { if (dlg.isShowing) dlg.dismiss() } catch (_: Exception) { }
                if (!isFinishing) { render(false); toast("Analyze: ${r.count { it.ok }}/${r.size} keys chal rahi") }
            }
        }.start()
    }

    /** Grok (xAI) key dialog */
    private fun xaiKeyDialog() {
        val box = lin().apply { setPadding(dp(20), dp(8), dp(20), 0) }
        val e = EditText(this).apply {
            hint = "xai-..."
            setText(Store.s("x_key"))
            setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val spinner = ProgressBar(this).apply { visibility = View.GONE; isIndeterminate = true }
        val res = tv("Grok (xAI) key. Test dabao to provider + models check honge.", 11f, Th.mut)
        box.addView(e)
        box.addView(spinner, LinearLayout.LayoutParams(dp(28), dp(28)).apply { topMargin = dp(8) })
        box.addView(res)
        val dlg = AlertDialog.Builder(this).setTitle("Grok (xAI) API Key")
            .setView(box).setPositiveButton("Save", null)
            .setNegativeButton("Test", null).setNeutralButton("Paste", null).create()
        dlg.show()
        dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val text = cm.primaryClip?.getItemAt(0)?.text?.toString()?.trim()
            if (!text.isNullOrEmpty()) e.setText(text) else res.text = "Clipboard khali hai."
        }
        dlg.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            val key = e.text.toString().trim()
            if (key.isBlank()) { res.text = "Pehle Grok key paste karo."; return@setOnClickListener }
            spinner.visibility = View.VISIBLE
            res.text = "Grok (xAI) key check ho rahi hai..."
            dlg.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = false
            Thread {
                val a = try { Keys.analyze("xai", key) } catch (ex: Exception) { null }
                hd.post {
                    if (!isFinishing && dlg.isShowing) {
                        spinner.visibility = View.GONE
                        res.text = if (a == null) "Network masla" else if (a.ok) analysisText(a) else "Ye Grok (xAI) key sahi nahi lagti: ${a.detail}"
                        dlg.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = true
                    }
                }
            }.start()
        }
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val key = e.text.toString().trim()
            if (key.isBlank()) { res.text = "API key khali hai."; return@setOnClickListener }
            Keys.saveXai(key)
            Router.refreshAsync { r -> runOnUiThread { toast("Grok key save + limits reset: $r") } }
            dlg.dismiss()
            render()
        }
    }

    /** Koi bhi key (unknown provider): SARA khud pehchan kar test karti hai aur free models batati hai. */
    private fun extraKeyDialog() {
        val box = lin().apply { setPadding(dp(20), dp(8), dp(20), 0) }
        val e = EditText(this).apply {
            hint = "Koi bhi API key paste karo..."
            setText(Store.s("key_extra"))
            setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val spinner = ProgressBar(this).apply { visibility = View.GONE; isIndeterminate = true }
        val res = tv("Koi bhi key paste karo (provider ka naam pata na ho to bhi). Test dabao: SARA khud provider, official site, models aur FREE models dhoond legi.", 11f, Th.mut)
        box.addView(e)
        box.addView(spinner, LinearLayout.LayoutParams(dp(28), dp(28)).apply { topMargin = dp(8) })
        box.addView(res)
        val dlg = AlertDialog.Builder(this).setTitle("Extra Key (auto-detect + free models)")
            .setView(box).setPositiveButton("Save", null)
            .setNegativeButton("Analyze / Test", null).setNeutralButton("Paste", null).create()
        dlg.show()
        var testedKey = ""
        var tested: Keys.Analysis? = null
        dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val text = cm.primaryClip?.getItemAt(0)?.text?.toString()?.trim()
            if (!text.isNullOrEmpty()) e.setText(text) else res.text = "Clipboard khali hai."
        }
        dlg.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            val key = e.text.toString().trim()
            if (key.isBlank()) { res.text = "Pehle API key paste karo."; return@setOnClickListener }
            spinner.visibility = View.VISIBLE
            res.text = "Key analyze ho rahi hai: provider, site, models aur FREE models..."
            dlg.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = false
            Thread {
                val a = try { Keys.analyze("extra", key) } catch (ex: Exception) { null }
                hd.post {
                    if (!isFinishing && dlg.isShowing) {
                        spinner.visibility = View.GONE
                        dlg.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = true
                        testedKey = key; tested = a
                        res.text = when {
                            a == null -> "Network masla"
                            !a.ok -> analysisText(a)
                            a.providerId == "gem" -> "Ye Google AI Studio (Gemini) key hai!\n${analysisText(a)}\nIse slot 1 'Gemini key' mein lagao."
                            else -> analysisText(a) + "\n\nYe provider (${a.providerName}) SARA ki Router mein chalega. Save dabao."
                        }
                    }
                }
            }.start()
        }
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val key = e.text.toString().trim()
            if (key.isBlank()) { res.text = "API key khali hai."; return@setOnClickListener }
            val a = tested
            if (a != null && testedKey == key && a.ok) {
                if (a.providerId == "gem") { res.text = "Ye Gemini / Google AI Studio key hai — ise slot 1 (Gemini key) mein lagao, yahan nahi."; return@setOnClickListener }
                Keys.saveExtra(key, a)
                Router.refreshAsync { r -> runOnUiThread { toast("Provider: ${a.providerName} | models ${a.total}, free ${a.free.size} save ho gayi") } }
                dlg.dismiss()
                render()
                return@setOnClickListener
            }
            // Analyze nahi hua: key save karo, phir background mein analyze + models load
            Keys.saveExtra(key, null)
            dlg.dismiss()
            render(false)
            toast("Key save ho gayi — provider analyze ho raha hai...")
            Thread {
                val an = try { Keys.analyze("extra", key) } catch (ex: Exception) { null }
                if (an != null && an.ok && an.providerId != "gem") { Keys.applyExtra(an); Router.onKeyChanged() }
                try { Router.refresh(true) } catch (_: Throwable) { }
                hd.post {
                    if (!isFinishing) {
                        render(false)
                        toast(when {
                            an == null -> "Analyze network fail"
                            !an.ok -> "Analyze fail: ${an.detail.take(90)}"
                            an.providerId == "gem" -> "Ye Google AI Studio (Gemini) key hai — slot 1 mein lagao"
                            else -> "${an.providerName}: ${an.total} models, ${an.free.size} free"
                        })
                    }
                }
            }.start()
        }
    }

    private fun openRouterKeyDialog() {
        val box = lin().apply { setPadding(dp(20), dp(8), dp(20), 0) }
        val e = EditText(this).apply {
            hint = "sk-or-v1-..."
            setText(Store.s("or_key"))
            setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val spinner = ProgressBar(this).apply { visibility = View.GONE; isIndeterminate = true }
        val res = tv("Key ko save karne se pehle Test kar sakte ho.", 11f, Th.mut)
        box.addView(e)
        box.addView(spinner, LinearLayout.LayoutParams(dp(28), dp(28)).apply { topMargin = dp(8) })
        box.addView(res)
        val dlg = AlertDialog.Builder(this).setTitle("OpenRouter API Key")
            .setView(box).setPositiveButton("Save", null)
            .setNegativeButton("Test", null).setNeutralButton("Paste", null).create()
        dlg.show()
        dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val text = cm.primaryClip?.getItemAt(0)?.text?.toString()?.trim()
            if (!text.isNullOrEmpty()) e.setText(text) else res.text = "Clipboard khali hai."
        }
        dlg.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            val key = e.text.toString().trim()
            if (key.isBlank()) { res.text = "Pehle OpenRouter key paste karo."; return@setOnClickListener }
            spinner.visibility = View.VISIBLE
            res.text = "OpenRouter /key endpoint se API key verify ho rahi hai..."
            dlg.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = false
            Thread {
                val result = try { verifyOpenRouterKey(key).first } catch (ex: Exception) { networkError(ex) }
                hd.post {
                    if (!isFinishing && dlg.isShowing) {
                        spinner.visibility = View.GONE
                        res.text = result
                        dlg.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = true
                    }
                }
            }.start()
        }
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val key = e.text.toString().trim()
            if (key.isBlank()) { res.text = "API key khali hai."; return@setOnClickListener }
            Keys.saveOr(key)           // save + Router.onKeyChanged()
            Router.refreshAsync { r -> runOnUiThread { toast("OpenRouter key analyze + save: $r") } }
            dlg.dismiss()
            render()
        }
    }

    private fun testOpenRouter(key: String) {
        if (key.isBlank()) { toast("Pehle OpenRouter API key save karo"); openRouterKeyDialog(); return }
        val box = lin().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), dp(12), dp(20), dp(8)) }
        val spinner = ProgressBar(this).apply { isIndeterminate = true }
        val status = tv("OpenRouter key verify ho rahi hai. Selected model ko chhota test request jayega (thode tokens use ho sakte hain)...", 12f, Th.mut)
        box.put(spinner, dp(28), dp(28), r = 10)
        box.put(status, 0, -2, 1f)
        val dlg = AlertDialog.Builder(this).setTitle("OpenRouter Connection")
            .setView(box).setNegativeButton("Close", null).create()
        dlg.show()
        Thread {
            val result = try {
                val check = verifyOpenRouterKey(key)
                if (!check.second) check.first
                else testOpenRouterModel(key, Store.s("or_model", "openai/gpt-4o-mini"))
            } catch (ex: Exception) { networkError(ex) }
            hd.post {
                if (!isFinishing && dlg.isShowing) {
                    spinner.visibility = View.GONE
                    status.text = result
                }
            }
        }.start()
    }

    private fun browseOpenRouterModels() {
        val key = Store.s("or_key")
        if (key.isBlank()) { toast("Pehle OpenRouter API key save karo"); openRouterKeyDialog(); return }
        val box = lin().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), dp(12), dp(20), dp(8)) }
        val spinner = ProgressBar(this).apply { isIndeterminate = true }
        val status = tv("Aapki key verify karke models load ho rahe hain...", 12f, Th.mut)
        box.put(spinner, dp(28), dp(28), r = 10)
        box.put(status, 0, -2, 1f)
        val dlg = AlertDialog.Builder(this).setTitle("OpenRouter Models")
            .setView(box).setNegativeButton("Cancel", null).create()
        dlg.show()
        Thread {
            val result = try { checkOpenRouterKey(key) } catch (ex: Exception) { Pair(networkError(ex), emptyList()) }
            hd.post {
                if (isFinishing || !dlg.isShowing) return@post
                dlg.dismiss()
                val models = result.second
                if (models.isEmpty()) {
                    AlertDialog.Builder(this).setTitle("Models not loaded")
                        .setMessage(result.first).setPositiveButton("OK", null).show()
                } else {
                    val labels = models.take(250).map { (id, display) -> if (display.isBlank() || display == id) id else "$display\n$id" }.toTypedArray()
                    AlertDialog.Builder(this).setTitle("Choose an OpenRouter model")
                        .setItems(labels) { _, which ->
                            Store.put("or_model", models[which].first)
                            toast("Model saved: ${models[which].first}")
                            render()
                        }.setNegativeButton("Cancel", null).show()
                }
            }
        }.start()
    }

    private fun general(): View = rowsView(listOf(
        Row("bolt", "Live Model", Store.s("model", Brain.DEFAULT_MODEL), act = { ask("Live model ka naam", Store.s("model", Brain.DEFAULT_MODEL)) { Store.put("model", it.ifEmpty { Brain.DEFAULT_MODEL }); render() } }),
        Row("smile", "Tumhara naam", Store.s("user").ifEmpty { "Set nahi" }, act = { ask("Tumhara naam", Store.s("user")) { Store.put("user", it); render() } }),
        Row("sparkle", "Assistant ka naam", name(), act = { ask("Assistant ka naam", name()) { if (it.isNotEmpty()) Store.put("name", it); render() } })))

    private fun chatPref(): View {
        val rows = ArrayList<Row>()
        for (o in listOf("Short", "Normal", "Detailed")) rows.add(Row(if (Store.s("style", "Short") == o) "check" else "circle", "Reply style: $o", act = { Store.put("style", o); render() }))
        rows.add(Row("clock", "Chat history save karo", "Transcript History mein dikhega", sw = Store.b("memory", true), onSw = { Store.put("memory", it) }))
        return rowsView(rows)
    }

    private fun interaction(): View = rowsView(listOf(
        Row("access", "Phone control", "Apps, typing, scroll, torch, Chrome, WhatsApp", sw = Store.b("phone", true), onSw = { Store.put("phone", it) }),
        Row("monitor", "Screen vision", "Screenshot Gemini ko bhejna (analyze)", sw = Store.b("vision", true), onSw = { Store.put("vision", it) }),
        Row("check", "Bhejne se pehle confirm", "Message bhejne se pehle poochna", sw = Store.b("confirm", true), onSw = { Store.put("confirm", it) }),
        Row("info", "Badlav agli baar session shuru hone par lagu hote hain")))

    private fun privacy(): View {
        val providerInfo = if (Store.s("chatProvider", "Gemini") == "OpenRouter" ||
            (Store.s("chatProvider") == "Auto (OpenRouter if key is saved)" && Store.s("or_key").isNotBlank())) {
            "Typed AI Chat aur us request ke saath bheje gaye saved facts OpenRouter ko jaate hain; OpenRouter unhein selected model/provider tak route karta hai. Live voice, camera analysis aur phone-control session ab bhi Gemini Live use karte hain."
        } else {
            "Typed AI Chat aur live voice Google Gemini ko jaate hain. Camera analysis aur voice session bhi Gemini Live use karte hain."
        }
        val waInfo = if (Store.b("wahelper", false)) " WhatsApp/SMS notification text sirf Smart Reply ON aur SARA session active hone par AI ko bheja ja sakta hai." else " WhatsApp/SMS notification helper abhi OFF hai."
        val waAuto = if (Store.s("waauto", "Off") != "Off") " WhatsApp Assistant ON hai: aaye message ka text jawab likhne ke liye Gemini ko bheja jata hai." else ""
        return rowsView(listOf(
            Row("clock", "Conversations save karo", "Memory Core ke saath same", sw = Store.b("memory", true), onSw = { Store.put("memory", it) }),
            Row("trash", "Saari memory mitao", "Chats aur yaadein", danger = true, act = { confirm("Saari yaaddasht aur chats mit jayengi. Pakka?") { Store.clearMemory(); Brain.msgs.clear(); toast("Mit gaya") } }),
            Row("info", "Data kahan jaata hai", providerInfo + waInfo + waAuto + " API keys aur saved app preferences is device ke app storage mein rehti hain.")))
    }

    private fun perms(): View {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        fun st(ok: Boolean) = if (ok) "Allowed" else "Tap karke allow karo"
        return rowsView(listOf(
            Row("mic", "Microphone", st(hasMic()), badge = onOff(hasMic()), act = { askPerms() }),
            Row("bolt", "Camera / Torch", st(checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED),
                badge = onOff(checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED),
                act = { requestPermissions(arrayOf(Manifest.permission.CAMERA), 3) }),
            Row("access", "Accessibility (phone control)", st(SaraAccessibilityService.inst != null), badge = onOff(SaraAccessibilityService.inst != null), act = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }),
            Row("monitor", "Display over other apps", st(Settings.canDrawOverlays(this)), badge = onOff(Settings.canDrawOverlays(this)), act = { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }),
            Row("bell", "Notifications", st(hasNotif()), badge = onOff(hasNotif()), act = { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }),
            Row("chat", "Notification access (message reading)", st(listenerOn()), badge = onOff(listenerOn()), act = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }),
            Row("user", "Contacts (naam se WhatsApp)", st(hasContacts()), badge = onOff(hasContacts()), act = { requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 4) }),
            Row("play", "Gallery (videos/photos)", st(hasMedia()), badge = onOff(hasMedia()), act = { requestPermissions(mediaPerms(), 5) }),
            Row("gear", "Termux (commands chalana)", st(Termux.permitted(this)), badge = onOff(Termux.permitted(this)), act = { go("termux") }),
            Row("bolt", "Battery unrestricted", st(pm.isIgnoringBatteryOptimizations(packageName)), badge = onOff(pm.isIgnoringBatteryOptimizations(packageName)), act = { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) })))
    }

    // ---------------- auto tasks ----------------
    private fun tasksScreen(): View {
        val head = lin()
        val et = EditText(this).apply {
            hint = "Task likho: jaise 'YouTube par story channel banao, logo aur banner lagao'"
            setHintTextColor(Th.mut); setTextColor(Th.text)
            minLines = 2; maxLines = 6; gravity = Gravity.TOP
            background = glass(16); setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        head.put(et, b = 8)
        head.put(tv("Task shuru karo", 14f, -1, true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFF8B5CF6.toInt(), 0xFF6D28D9.toInt())).apply { cornerRadius = dp(20).toFloat() }
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setOnClickListener {
                val g = et.text.toString().trim()
                if (g.isEmpty()) toast("Pehle task likho")
                else { toast(Tasks.start(this@MainActivity, g)); render(false) }
            }
        }, b = 4)
        val rows = ArrayList<Row>()
        val c = Tasks.current
        if (Tasks.running && c != null) {
            val last = synchronized(c.steps) { c.steps.lastOrNull() ?: "shuru ho raha hai..." }
            rows.add(Row("play", "Chal raha hai: " + c.goal.take(60), last.take(90), badge = if (c.status == "paused") "WAIT" else "ON",
                act = { taskViewId = c.id; go("taskview") }))
            if (c.status == "paused") rows.add(Row("check", "Resume (meri madad ho gayi)", c.summary.take(90), act = { Tasks.resume(); render(false) }))
            rows.add(Row("power", "Task roko", danger = true, act = { Tasks.stop(); render(false) }))
        }
        val examples = listOf(
            "YouTube par ek naya channel banao jis ka naam stories ke hisaab se achha ho. Logo aur banner khud bana kar lagao, description bhi likho.",
            "TikTok kholo aur meri gallery ki sabse nayi video upload karo. Achha caption aur hashtags khud likho.",
            "CapCut (na ho to Play Store se install karke) mein meri sabse nayi video kholo, auto captions aur ek achha filter lagao, phir export karo.")
        val hist = Tasks.history()
        for (t in hist.take(10)) rows.add(Row(if (t.status == "done") "check" else "clock", t.goal.take(60),
            fmt(t.start) + " | " + t.status, act = { taskViewId = t.id; go("taskview") }))
        for (ex in examples) rows.add(Row("sparkle", ex.take(60) + "...", "Tap karke shuru karo (badal sakte ho)",
            act = { ask("Task (badal sakte ho)", ex, true) { g -> if (g.isNotEmpty()) { toast(Tasks.start(this@MainActivity, g)); render(false) } } }))
        rows.add(Row("info", "Zaroori", "Phone control (Accessibility) ON ho. Login, captcha ya OTP par SARA ruk kar tumse madad maangegi; kaam ke baad Resume dabao. Final Post/Upload se pehle confirm poochti hai (Advanced mein band kar sakte ho)."))
        return rowsView(rows, head)
    }

    private fun taskView(): View {
        val t = if (Tasks.current?.id == taskViewId) Tasks.current else Tasks.history().firstOrNull { it.id == taskViewId }
        if (t == null) return rowsView(listOf(Row("info", "Task nahi mila")))
        val rows = ArrayList<Row>()
        rows.add(Row(if (t.status == "done") "check" else "info", t.goal.take(100), t.status + (if (t.summary.isNotBlank()) " | " + t.summary.take(100) else "")))
        val st = synchronized(t.steps) { ArrayList(t.steps) }
        for (i in st.indices.reversed()) rows.add(Row("chev", st[i].take(130)))
        if (st.isEmpty()) rows.add(Row("clock", "Abhi koi step nahi"))
        return rowsView(rows)
    }

    private fun recallScreen(): View {
        val hits = Memory.searchList(recallQ, 25)
        val rows = ArrayList<Row>()
        rows.add(Row("search", "Dhoondo: " + recallQ.ifBlank { "(sawal likho)" }, "Tap karke naya sawal poochho",
            act = { ask("Kya dhoondhna hai? (jaise: kal maine kya kaha tha)", recallQ) { recallQ = it; render(false) } }))
        if (hits.isEmpty()) rows.add(Row("info", "Kuch nahi mila", "Dusre lafz try karo. 'kal', 'aaj', 'pichle hafte' bhi chalta hai."))
        for (h in hits) rows.add(Row(when (h.who) { "Tum" -> "user"; "Kaam" -> "bolt"; "Yaad" -> "star"; else -> "chat" },
            h.text.take(110), (Memory.stamp(h.t) + " | " + h.who).trim(' ', '|')))
        return rowsView(rows)
    }

    private var verTaps = 0
    private fun about(): View {
        val head = lin().apply { gravity = Gravity.CENTER_HORIZONTAL }
        head.put(LogoBox(), dp(84), dp(84), t = 6, b = 8)
        head.put(tv("${name()} AI Assistant", 18f, Th.text, true).apply { gravity = Gravity.CENTER })
        head.put(tv("Version ${appVersion()}", 12f, Th.mut).apply { gravity = Gravity.CENTER }, b = 6)
        return rowsView(listOf(
            Row("sparkle", "SARA AI Update Center", "Check / Download / Install", act = { go("update") }),
            Row("gear", "Update link badlo", "version.json ka URL", act = {
                ask("Update link", Store.s("updateurl")) { Store.put("updateurl", it.trim()); render(false) }
            }),
            Row("bolt", "Diagnostics (masla dhoondo)", "Internet, key, awaaz, permissions ka asli test", act = { runDiag() }),
            Row("info", "Version", "${appVersion()} | 5 baar tap = Advanced", act = {
                verTaps++
                if (verTaps >= 5) { verTaps = 0; go("advanced") } else if (verTaps >= 3) toast("${5 - verTaps} baar aur")
            }),
            Row("bolt", "Kya kya kar sakti hai", "Auto Tasks (khud kai-step kaam), recall (yaaddasht), logo/banner, Documents, Phone Unlock, Termux, WhatsApp assistant (delay/limit), AI apps mein prompt, screen read/type/scroll/click, Chrome, memory")), head)
    }

    // =====================================================================================
    //  MEHAR JARVIS AI DASHBOARD  (landscape, 16:9 frame)  -  v9.5
    //  Top bar (live status) | sidebar (11 pages) | centre (orb + wave + input) | right (live workspace + tasks)
    // =====================================================================================
    private fun jOn(): Boolean = Store.b("jarvis", true)
    private fun brand(): String = Store.s("brand", "Mehar Jarvis AI").ifBlank { "Mehar Jarvis AI" }
    private fun ju(): Float {
        val dm = resources.displayMetrics
        val hdp = minOf(dm.widthPixels, dm.heightPixels) / dm.density
        return (hdp / 380f).coerceIn(0.8f, 1.5f)
    }
    private fun jp(v: Float): Int = (v * ju() * resources.displayMetrics.density).toInt()
    private fun jt(t: String, sz: Float, col: Int = 0xFFEDEBFA.toInt(), bold: Boolean = false): TextView = tv(t, sz * ju(), col, bold)

    private val jWhite = 0xFFFFFFFF.toInt()
    private val jMut = 0xFFA9A4C8.toInt()
    private val jGreen = 0xFF34D399.toInt()
    private val jRed = 0xFFF87171.toInt()
    private val jAmber = 0xFFFBBF24.toInt()
    private val jViolet = 0xFF8B5CF6.toInt()
    private val jBlue = 0xFF3B82F6.toInt()
    private val jCyan = 0xFF22D3EE.toInt()

    @Volatile private var jPingMs = -2L
    private var jPingAt = 0L
    private var jReplyAt = 0L
    private var jMicOn = false
    private var jTaskSig = ""
    private var jSys: TextView? = null
    private var jSes: TextView? = null
    private var jNet: TextView? = null
    private var jApiV: TextView? = null
    private var jApiBar: BarView? = null
    private var jRamV: TextView? = null
    private var jRamBar: BarView? = null
    private var jConn: TextView? = null
    private var jDot: View? = null
    private var jModel: TextView? = null
    private var jSub: TextView? = null
    private var jMicHolder: FrameLayout? = null
    private var jLiveTitle: TextView? = null
    private var jLiveSub: TextView? = null
    private var jLiveBar: BarView? = null
    private var jTaskList: LinearLayout? = null
    // v9.21 live browser
    private var jNowTxt: TextView? = null
    private var jLiveStatusBox: LinearLayout? = null
    private var jLiveWebBox: FrameLayout? = null
    private var jLiveLiveBtn: TextView? = null
    private var jLiveWebBtn: TextView? = null
    private var jLiveTab = "live"
    private var jLiveSig = ""
    private var jLiveSeen = 0L
    private var jLiveFullOpen = false

    private val jTick = object : Runnable {
        override fun run() {
            if (!jOn() || isFinishing || !App.foreground) return
            jRefresh()
            hd.postDelayed(this, 1500)
        }
    }

    private fun jReset() {
        jSys = null; jSes = null; jNet = null; jApiV = null; jApiBar = null; jRamV = null; jRamBar = null
        jConn = null; jDot = null; jModel = null; jSub = null; jMicHolder = null
        jLiveTitle = null; jLiveSub = null; jLiveBar = null; jTaskList = null; jTaskSig = ""; jMicOn = Brain.active
        jNowTxt = null; jLiveStatusBox = null; jLiveWebBox = null; jLiveLiveBtn = null; jLiveWebBtn = null; jLiveSig = ""
    }

    private fun jPanel(r: Float = 14f): android.graphics.drawable.Drawable =
        NeonBg(jp(r).toFloat(), dp(4).toFloat(), maxOf(1f, dp(1).toFloat()), animated = Store.b("anim", true))

    private fun jPillBg(r: Float = 8f, edge: Int? = null): android.graphics.drawable.Drawable =
        NeonBg(jp(r).toFloat(), dp(2).toFloat(), maxOf(1f, dp(1).toFloat()),
            if (edge == null) intArrayOf(0xFF22D3EE.toInt(), 0xFF6D5CFF.toInt(), 0xFFD946EF.toInt()) else intArrayOf(edge, edge),
            0xE60E0C34.toInt(), 0xE6160F44.toInt())

    private fun jOval(c: Int): GradientDrawable = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c) }

    private fun jTwo(label: String, value: String, vc: Int, mark: String? = null): CharSequence {
        val pre = if (mark != null) "$mark " else ""
        val sp = android.text.SpannableString("$pre$label $value")
        if (mark != null) sp.setSpan(android.text.style.ForegroundColorSpan(vc), 0, mark.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sp.setSpan(android.text.style.ForegroundColorSpan(vc), pre.length + label.length + 1, sp.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return sp
    }

    /** NeonBg ki glow ke andar ka faasla: padding mein jodte hain taake likhai border se na chipke */
    private fun jIn(): Int = dp(5)

    private val jNav = listOf(
        arrayOf("home", "grid", "Dashboard"),
        arrayOf("voicepage", "mic", "Voice Assistant"),
        arrayOf("work", "monitor", "Live Workspace"),
        arrayOf("tasks", "auto", "Tasks & Agents"),
        arrayOf("browser", "globe", "Browser"),
        arrayOf("schedule", "clock", "Schedule"),
        arrayOf("projects", "rocket", "Projects"),
        arrayOf("files", "book", "Files"),
        arrayOf("memory", "brain", "Memory"),
        arrayOf("hub_conn", "link", "Integrations"),
        arrayOf("settings", "gear", "Settings"))

    private fun jNavOf(c: String): String = when (c) {
        "home" -> "home"
        "voicepage", "hub_voice", "voice", "language", "emotion", "persona", "mood" -> "voicepage"
        "work" -> "work"
        "tasks", "taskview" -> "tasks"
        "browser", "sites" -> "browser"
        "schedule" -> "schedule"
        "projects" -> "projects"
        "files", "docs" -> "files"
        "memory", "facts", "history", "viewchat", "recall", "personal" -> "memory"
        "hub_conn", "google", "wa", "termux" -> "hub_conn"
        else -> "settings"
    }

    // ---------- build ----------
    // ---------- poori screen (immersive) ----------
    private fun jImmersive() {
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                val a = window.attributes
                a.layoutInDisplayCutoutMode = if (jOn()) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                window.attributes = a
            }
            if (Build.VERSION.SDK_INT >= 30) {
                val c = window.insetsController ?: return
                if (jOn()) {
                    c.hide(android.view.WindowInsets.Type.systemBars())
                    c.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                } else c.show(android.view.WindowInsets.Type.systemBars())
            } else {
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = if (jOn()) (View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE) else 0
            }
        } catch (_: Throwable) { }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) jImmersive()
    }

    // ---------- Overlay: app peeche, floating icon aage; icon dabao to app wahin se khule ----------
    private fun startOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            toast("Pehle \"doosri apps ke upar dikhao\" ki ijazat do, phir wapas aa kar Overlay dabao")
            try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) } catch (e: Exception) { toast("Settings nahi khuli") }
            return
        }
        try { startForegroundService(Intent(this, OverlayService::class.java)) } catch (e: Exception) { toast("Overlay shuru nahi hua: ${e.message}"); return }
        moveTaskToBack(true)
    }

    private fun jBuild(): View {
        val root = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF05031A.toInt(), 0xFF0B0632.toInt(), 0xFF05031A.toInt()))
            setOnApplyWindowInsetsListener { v, ins ->
                var l = 0; var t = 0; var r2 = 0; var b2 = 0
                if (Build.VERSION.SDK_INT >= 28) { ins.displayCutout?.let { l = it.safeInsetLeft; t = it.safeInsetTop; r2 = it.safeInsetRight; b2 = it.safeInsetBottom } }
                v.setPadding(l, t, r2, b2)
                ins
            }
        }
        val frame = FrameLayout(this).apply {
            background = NeonBg(jp(18f).toFloat(), dp(6).toFloat(), maxOf(1f, dp(1).toFloat() * 1.5f),
                intArrayOf(0xFF22D3EE.toInt(), 0xFF6D5CFF.toInt(), 0xFFD946EF.toInt(), 0xFF22D3EE.toInt()),
                0xFF070522.toInt(), 0xFF0B0732.toInt(), Store.b("anim", true))
        }
        val inner = lin().apply { setPadding(jp(6f), jp(3f), jp(6f), jp(6f)) }
        inner.put(jTop(), -1, jp(42f))
        val body = lin(false)
        body.put(jSide(), 0, -1, 17f, r = 4)
        if (cur == "home") {
            body.put(jCenter(), 0, -1, 47f, r = 4)
            body.put(jRight(), 0, -1, 29f)
        } else {
            body.put(jPage(), 0, -1, 76f)
        }
        inner.put(body, -1, 0, 1f)
        if (Store.b("anim", true)) {
            body.alpha = 0f; body.translationY = jp(8f).toFloat()
            body.animate().alpha(1f).translationY(0f).setDuration(190).start()
        }
        frame.addView(inner, FrameLayout.LayoutParams(-1, -1))
        root.addView(frame, FrameLayout.LayoutParams(-1, -1).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
        return root
    }

    // ---------- top bar ----------
    private fun jTop(): View {
        val r = lin(false).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(jp(8f), jp(2f), jp(8f), jp(2f)) }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.sara_logo); scaleType = ImageView.ScaleType.CENTER_CROP
            background = jOval(0xFF1B1240.toInt()); outlineProvider = ViewOutlineProvider.BACKGROUND; clipToOutline = true
        }
        r.put(logo, jp(28f), jp(28f), r = 6)
        val tb = lin()
        val b = brand().uppercase()
        val sp = android.text.SpannableString(b)
        val cut = b.indexOf(' ')
        if (cut > 0) sp.setSpan(android.text.style.ForegroundColorSpan(0xFFC4A1FF.toInt()), cut, b.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        tb.put(jt("", 13.5f, jWhite, true).apply { text = sp; maxLines = 1; letterSpacing = 0.03f })
        tb.put(jt("Your Personal AI Assistant", 7f, 0xFFD8D3F2.toInt()).apply { maxLines = 1 })
        r.put(tb, -2, -2, r = 10)
        fun pill(edge: Int): TextView = jt("", 9f).apply { background = jPillBg(10f, edge); setPadding(jp(8f), jp(4f), jp(8f), jp(4f)); maxLines = 1 }
        jSys = pill(jGreen); r.put(jSys!!, -2, -2, r = 5)
        jSes = pill(jViolet); r.put(jSes!!, -2, -2)
        r.put(View(this), 0, 1, 1f)
        fun meter(label: String, color: Int, setV: (TextView) -> Unit, setB: (BarView) -> Unit): View {
            val c = lin().apply { background = jPillBg(10f, color); setPadding(jp(8f), jp(3f), jp(8f), jp(4f)) }
            val top = lin(false)
            top.put(jt(label, 7.5f, jMut), 0, -2, 1f)
            val v = jt("", 7.5f, jWhite, true); setV(v); top.put(v, -2, -2, l = 6)
            c.put(top)
            val bar = BarView(this, color); setB(bar)
            c.put(bar, -1, jp(3f), t = 2)
            return c
        }
        r.put(meter("API Usage", jViolet, { jApiV = it }, { jApiBar = it }), jp(72f), -2, r = 4)
        r.put(meter("RAM", jCyan, { jRamV = it }, { jRamBar = it }), jp(58f), -2, r = 4)
        jNet = pill(jGreen); r.put(jNet!!, -2, -2, r = 5)
        r.put(jt("\u263E", 13f, 0xFFC4A1FF.toInt()).apply {
            background = jPillBg(20f, jViolet); gravity = Gravity.CENTER; setPadding(jp(7f), jp(1f), jp(7f), jp(1f))
            isClickable = true; setOnClickListener { go("hub_look") }
        }, -2, -2, r = 5)
        r.put(jt("\u2197 Overlay", 8.5f, 0xFFE0DCF5.toInt()).apply {
            background = jPillBg(10f, jCyan); setPadding(jp(7f), jp(4f), jp(7f), jp(4f)); maxLines = 1
            isClickable = true; setOnClickListener { startOverlay() }
        }, -2, -2, r = 5)
        r.put(circleIcon("user", 26) { go("profile") }, jp(26f), jp(26f))
        return r
    }

    // ---------- sidebar ----------
    private fun jSide(): View {
        val col = lin().apply { background = jPanel(14f) }
        val list = lin().apply { setPadding(jp(5f) + jIn(), jp(4f) + jIn(), jp(5f) + jIn(), jp(2f)) }
        val act = jNavOf(cur)
        for (n in jNav) {
            val sel = n[0] == act
            val row = lin(false).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(jp(8f), jp(2f), jp(6f), jp(2f))
                if (sel) background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(jAccent(), 0xFF4F46E5.toInt(), 0xFF2563EB.toInt())).apply { cornerRadius = jp(10f).toFloat() }
                isClickable = true
                setOnClickListener { if (n[0] != cur) { if (n[0] == "settings") setTab = "Profile"; tab(n[0]) } }
            }
            row.put(iv(n[1], if (sel) jWhite else 0xFFB9B3DA.toInt()), jp(14f), jp(14f), r = 7)
            row.put(jt(n[2], 9.5f, if (sel) jWhite else 0xFFC9C4E6.toInt(), sel).apply { maxLines = 1 }, 0, -2, 1f)
            if (sel) row.put(jt("\u203A", 13f, jWhite, true), -2, -2)
            list.put(row, -1, 0, 1f, b = 1)
            if (Store.b("anim", true)) {
                row.alpha = 0f; row.translationX = -jp(10f).toFloat()
                row.animate().alpha(1f).translationX(0f).setStartDelay(jNav.indexOf(n) * 22L).setDuration(200).start()
            }
        }
        col.put(list, -1, 0, 1f)
        val card = FrameLayout(this).apply { background = jPillBg(12f, jViolet); clipChildren = false; clipToPadding = false }
        val left = lin().apply { setPadding(jp(8f), jp(6f), jp(50f), jp(6f)); gravity = Gravity.CENTER_VERTICAL }
        val conn = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
        val dot = View(this).apply { background = jOval(jGreen) }
        jDot = dot
        conn.put(dot, jp(6f), jp(6f), r = 5)
        jConn = jt("Connected", 8.5f, 0xFF86EFAC.toInt()); conn.put(jConn!!, -2, -2)
        left.put(conn)
        jModel = jt("", 7.5f, 0xFFD8D3F2.toInt()).apply {
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            setOnClickListener { go("hub_brain") }
        }
        left.put(jModel!!, -1, -2, t = 2)
        card.addView(left, FrameLayout.LayoutParams(-1, -1))
        val robot = ImageView(this).apply { setImageResource(R.drawable.mascot_robot); scaleType = ImageView.ScaleType.FIT_END }
        card.addView(robot, FrameLayout.LayoutParams(jp(52f), jp(74f), Gravity.END or Gravity.BOTTOM).apply { bottomMargin = jp(2f); rightMargin = jp(2f) })
        if (Store.b("anim", true)) { jLoop(robot, "translationY", 0f, -jp(4f).toFloat(), 1300L); jLoop(robot, "rotation", -1.5f, 1.5f, 2100L) }
        col.put(card, -1, jp(60f), t = 2, b = 8, l = 8, r = 8)
        return col
    }

    // ---------- centre (home) ----------
    private fun jCenter(): View {
        val col = lin().apply { background = jPanel(14f); gravity = Gravity.CENTER_HORIZONTAL; setPadding(jp(8f) + jIn(), jp(6f) + jIn(), jp(8f) + jIn(), jp(6f) + jIn()) }
        col.put(jt("Hello, I\u2019m ${brand()}.", 18f, jWhite, true).apply { gravity = Gravity.CENTER; maxLines = 1 }, -1, -2)
        val sub = jt("Your Personal AI Assistant.", 10.5f, jWhite).apply {
            gravity = Gravity.CENTER; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            setOnClickListener { go("chat") }
        }
        jSub = sub
        col.put(sub, -1, -2, t = 1)
        val orbBox = FrameLayout(this)
        orbBox.addView(StarFieldView(this), FrameLayout.LayoutParams(-1, -1))
        orbBox.addView(OrbView(this) { power() }, FrameLayout.LayoutParams(-1, -1))
        col.put(orbBox, -1, 0, 1f)
        val wr = FrameLayout(this)
        wr.addView(WaveView(this), FrameLayout.LayoutParams(-1, -1))
        val mh = FrameLayout(this)
        jMicHolder = mh
        mh.addView(jMic(), FrameLayout.LayoutParams(-1, -1))
        wr.addView(mh, FrameLayout.LayoutParams(jp(46f), jp(46f), Gravity.CENTER))
        col.put(wr, -1, jp(46f), t = 2)
        // input bar
        val ib = lin(false).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = jPillBg(14f)
            setPadding(jp(10f), jp(2f), jp(4f), jp(2f))
        }
        val et = EditText(this).apply {
            hint = "Ask ${brand()} anything or speak..."; setHintTextColor(jMut); setTextColor(jWhite)
            textSize = 11f * ju(); background = null; setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setPadding(jp(2f), jp(5f), jp(2f), jp(5f))
        }
        ib.put(et, 0, -2, 1f)
        fun send() {
            val t = et.text.toString().trim()
            if (t.isEmpty()) return
            if (jTaskCmd(t)) { et.setText(""); return }
            if (sendChat(t)) { et.setText(""); jReplyAt = System.currentTimeMillis(); jRefresh() }
        }
        et.setOnEditorActionListener { _, _, _ -> send(); true }
        ib.put(circleIcon("chat", 26) { go("chat") }, jp(26f), jp(26f), r = 4)
        val sb = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF8B5CF6.toInt(), 0xFF3B82F6.toInt())).apply { shape = GradientDrawable.OVAL }
            isClickable = true; setOnClickListener { send() }
        }
        sb.addView(iv("send", jWhite), FrameLayout.LayoutParams(jp(15f), jp(15f), Gravity.CENTER))
        ib.put(sb, jp(29f), jp(29f))
        col.put(ib, -1, jp(38f), t = 3)
        return col
    }

    /** "task: ..." ya "kaam: ..." likho to seedha Auto Task shuru hota hai */
    private fun jTaskCmd(t: String): Boolean {
        val low = t.lowercase()
        val goal = when {
            low.startsWith("task:") -> t.substring(5)
            low.startsWith("kaam:") -> t.substring(5)
            else -> return false
        }.trim()
        if (goal.isEmpty()) { toast("task: ke baad kaam likho"); return true }
        toast(Tasks.start(this, goal))
        jRefresh()
        return true
    }

    private fun jMic(): View {
        val on = Brain.active
        val f = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                if (on) intArrayOf(0xFF34D399.toInt(), 0xFF047857.toInt()) else intArrayOf(0xFF7C5CE6.toInt(), 0xFF4C2FA8.toInt())
            ).apply { shape = GradientDrawable.OVAL; setStroke(maxOf(2, dp(2)), if (on) 0xFF6EE7B7.toInt() else jCyan) }
            elevation = dp(4).toFloat()
            isClickable = true
            setOnClickListener { power() }
        }
        f.addView(iv(if (on) "wave" else "mic", jWhite), FrameLayout.LayoutParams(jp(22f), jp(22f), Gravity.CENTER))
        return f
    }

    // ---------- right column (home) ----------
    private fun jRight(): View {
        val col = lin()
        // --- Live Workspace ---
        val lw = lin().apply { background = jPanel(14f); setPadding(jp(8f) + jIn(), jp(6f) + jIn(), jp(8f) + jIn(), jp(6f) + jIn()) }
        // v9.21: card ke upar ek line - abhi kya ho raha hai (jRefresh har 1.5 s par update karta hai)
        jNowTxt = jt("Abhi: ...", 9f, 0xFFB9B3DA.toInt()).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(jp(2f), 0, jp(2f), jp(3f))
        }
        lw.put(jNowTxt!!, -1, -2)
        val h = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
        h.put(iv("monitor", 0xFFC4A1FF.toInt()), jp(14f), jp(14f), r = 5)
        h.put(jt("Live Workspace", 12f, jWhite, true).apply { maxLines = 1 }, 0, -2, 1f)
        h.put(jt("Browser", 8.5f, 0xFFE0DCF5.toInt()).apply {
            background = jPillBg(8f, jViolet); setPadding(jp(7f), jp(3f), jp(7f), jp(3f)); setOnClickListener { tab("browser") }
        }, -2, -2, r = 5)
        h.put(circleIcon("gear", 22) { go("set_phone") }, jp(18f), jp(18f), r = 4)
        h.put(jt("\u00B7\u00B7\u00B7", 12f, jMut, true).apply { setOnClickListener { tab("work") } }, -2, -2)
        lw.put(h)
        val cf = FrameLayout(this).apply { background = GradientDrawable().apply { setColor(0xCC0A0820.toInt()); cornerRadius = jp(9f).toFloat(); setStroke(maxOf(1, dp(1)), 0x44A78BFA) } }
        val card = lin().apply { setPadding(jp(7f), jp(5f), jp(7f), jp(4f)); isClickable = true; setOnClickListener { tab("work") } }
        val strip = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
        for (c in intArrayOf(0xFFFF5F57.toInt(), 0xFFFEBC2E.toInt(), 0xFF28C840.toInt())) strip.put(View(this).apply { background = jOval(c) }, jp(5f), jp(5f), r = 3)
        strip.put(jt("sara.local / live", 8f, 0xFFB9B3DA.toInt()).apply { maxLines = 1; setPadding(jp(6f), 0, 0, 0) }, 0, -2, 1f)
        card.put(strip)
        // v9.21: Live Workspace ke andar SARA ka apna browser (tab + Poori screen). OFF = bilkul purana look.
        if (liveBrowserOn()) {
            val tabs = lin(false).apply {
                gravity = Gravity.CENTER_VERTICAL; isClickable = true
                setPadding(0, jp(4f), 0, 0)
            }
            val lb = jt("Live status", 8f, jWhite, true).apply {
                gravity = Gravity.CENTER; setPadding(jp(6f), jp(3f), jp(6f), jp(3f)); isClickable = true
                setOnClickListener { jLiveTab = "live"; jLiveSig = ""; jLivePaint() }
            }
            val wb = jt("SARA browser", 8f, jWhite, true).apply {
                gravity = Gravity.CENTER; setPadding(jp(6f), jp(3f), jp(6f), jp(3f)); isClickable = true
                setOnClickListener { jLiveTab = "web"; jLiveSig = ""; jLivePaint() }
            }
            jLiveLiveBtn = lb; jLiveWebBtn = wb
            tabs.put(lb, 0, -2, 1f, r = 3)
            tabs.put(wb, 0, -2, 1f, r = 3)
            tabs.put(jt("Poori screen", 8f, 0xFFC4A1FF.toInt(), true).apply {
                gravity = Gravity.CENTER; background = jPillBg(8f, jCyan)
                setPadding(jp(6f), jp(3f), jp(6f), jp(3f)); isClickable = true
                setOnClickListener { openLiveFull() }
            }, -2, -2, l = 3)
            card.put(tabs, t = 3)
        } else {
            jLiveLiveBtn = null; jLiveWebBtn = null
        }
        val stBox = lin()
        jLiveStatusBox = stBox
        val ttr = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
        ttr.put(View(this).apply { background = jOval(jGreen) }, jp(7f), jp(7f), r = 5)
        jLiveTitle = jt("Agent idle", 10.5f, jWhite, true).apply { maxLines = 1 }
        ttr.put(jLiveTitle!!, 0, -2, 1f)
        ttr.put(SpinnerView(this, 0xFFC4A1FF.toInt()), jp(15f), jp(15f))
        stBox.put(ttr, t = 4)
        jLiveSub = jt("", 9.5f, 0xFFD0CBEE.toInt()).apply { maxLines = 4; ellipsize = android.text.TextUtils.TruncateAt.END }
        stBox.put(jLiveSub!!, t = 3)
        jLiveBar = BarView(this, jViolet)
        stBox.put(jLiveBar!!, -1, jp(3f), t = 4)
        card.put(stBox)
        if (liveBrowserOn()) {
            val wbBox = FrameLayout(this).apply { visibility = View.GONE }
            jLiveWebBox = wbBox
            card.put(wbBox, -1, 0, 1f, t = 3)
        } else jLiveWebBox = null
        cf.addView(WaveBgView(this), FrameLayout.LayoutParams(-1, jp(46f), Gravity.BOTTOM))
        cf.addView(card, FrameLayout.LayoutParams(-1, -1))
        lw.put(cf, -1, 0, 1f, t = 4)
        col.put(lw, -1, 0, 4f)
        // --- Tasks ---
        val tp = lin().apply { background = jPanel(14f); setPadding(jp(8f) + jIn(), jp(6f) + jIn(), jp(8f) + jIn(), jp(6f) + jIn()) }
        val th = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
        th.put(jt("Current Tasks & Activity", 12f, jWhite, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, 0, -2, 1f)
        th.put(jt("+ Task", 8.5f, 0xFFE0DCF5.toInt()).apply {
            background = jPillBg(8f, jCyan); setPadding(jp(7f), jp(3f), jp(7f), jp(3f)); setOnClickListener { tab("tasks") }
        }, -2, -2)
        tp.put(th)
        val tf = FrameLayout(this).apply { background = GradientDrawable().apply { setColor(0xCC0A0820.toInt()); cornerRadius = jp(9f).toFloat(); setStroke(maxOf(1, dp(1)), 0x44A78BFA) } }
        val sc = ScrollView(this).apply { isVerticalScrollBarEnabled = false; setPadding(jp(5f), jp(5f), jp(5f), jp(2f)) }
        val list = lin()
        jTaskList = list
        sc.addView(list)
        tf.addView(WaveBgView(this), FrameLayout.LayoutParams(-1, jp(44f), Gravity.BOTTOM))
        tf.addView(sc, FrameLayout.LayoutParams(-1, -1))
        tp.put(tf, -1, 0, 1f, t = 4)
        fun btn(label: String, c: Int, click: () -> Unit): View = jt(label, 9.5f, c, true).apply {
            gravity = Gravity.CENTER; maxLines = 1
            setPadding(jp(3f), jp(7f), jp(3f), jp(7f))
            val dark: IntArray? = when (c) {
                0xFF60A5FA.toInt() -> intArrayOf(0xFF1E3A8A.toInt(), 0xFF2563EB.toInt())
                0xFFF87171.toInt() -> intArrayOf(0xFF7F1D1D.toInt(), 0xFFDC2626.toInt())
                else -> null
            }
            if (dark == null) background = jPillBg(9f, 0xFF8B5CF6.toInt())
            else {
                background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, dark).apply { cornerRadius = jp(9f).toFloat(); setStroke(maxOf(1, dp(1)), c) }
                setTextColor(jWhite)
            }
            isClickable = true; setOnClickListener { click() }
        }
        val br = lin(false)
        br.put(btn("\u275A\u275A Pause", 0xFFE0DCF5.toInt()) {
            if (Tasks.running) { Tasks.pause(); toast("Task agle step par ruk jayega"); jRefresh() } else toast("Koi task nahi chal raha")
        }, 0, -2, 1f, r = 3)
        br.put(btn("\u25B6 Resume", 0xFF60A5FA.toInt()) {
            if (Tasks.running) { Tasks.resume(); jRefresh() } else toast("Koi task nahi chal raha")
        }, 0, -2, 1f, r = 3)
        br.put(btn("\u25A0 Stop", 0xFFF87171.toInt()) {
            if (Tasks.running) { Tasks.stop(); toast("Task roka ja raha hai"); jRefresh() } else toast("Koi task nahi chal raha")
        }, 0, -2, 1f)
        tp.put(br, -1, -2, t = 4)
        col.put(tp, -1, 0, 6f, t = 4)
        jLivePaint()
        return col
    }

    // ---------- v9.21: Live Workspace ka SARA browser ----------
    private fun liveBrowserOn(): Boolean = Store.b("livebrowser", true)

    /** WebView ko card ke andar rakho (ek hi instance, page state kabhi nahi khota) */
    private fun jLiveAttach() {
        val holder = jLiveWebBox ?: return
        if (!liveBrowserOn() || jLiveTab != "web" || jLiveFullOpen) return
        try {
            if (!LiveBrowser.hasPage()) {
                val cur = if (holder.childCount > 0) holder.getChildAt(0) else null
                if (cur !is TextView) {
                    holder.removeAllViews()
                    holder.addView(jt("Abhi koi site nahi khuli.\nSARA se kaho: \"YouTube kholo\" - site yahan live dikhegi.", 8.5f, jMut).apply {
                        gravity = Gravity.CENTER; setPadding(jp(6f), jp(10f), jp(6f), jp(10f))
                    }, FrameLayout.LayoutParams(-1, -1))
                }
                return
            }
            val w = LiveBrowser.view(this)
            if (w.parent !== holder) {
                (w.parent as? android.view.ViewGroup)?.removeView(w)
                holder.removeAllViews()
                holder.addView(w, FrameLayout.LayoutParams(-1, -1))
            }
        } catch (_: Throwable) { }
    }

    /** tab / visibility / button rang set karo */
    private fun jLivePaint() {
        val on = liveBrowserOn()
        jLiveLiveBtn?.background = jPillBg(8f, if (jLiveTab == "web") 0xFF3A3560.toInt() else jViolet)
        jLiveWebBtn?.background = jPillBg(8f, if (jLiveTab == "web") jViolet else 0xFF3A3560.toInt())
        jLiveStatusBox?.visibility = if (on && jLiveTab == "web") View.GONE else View.VISIBLE
        jLiveWebBox?.visibility = if (on && jLiveTab == "web") View.VISIBLE else View.GONE
        jLiveSig = jLiveTab + "|" + on
        jLiveAttach()
    }

    /** "Abhi: ..." - Tasks.current / Work.events / SARA ka browser */
    private fun jNowLine(): String {
        val c = Tasks.current
        if (Tasks.running && c != null) {
            val st = try { synchronized(c.steps) { c.steps.lastOrNull() } } catch (_: Throwable) { null }
            if (!st.isNullOrBlank()) return "Abhi: " + st.trim().take(70)
            return "Abhi: task shuru ho raha hai"
        }
        if (LiveBrowser.openedAt > 0L && LiveBrowser.hasPage() &&
            System.currentTimeMillis() - LiveBrowser.openedAt < 300_000L) {
            val l = LiveBrowser.label()
            if (l.isNotBlank()) return "Abhi: $l khol rahi hoon"
        }
        val ev = try { Work.events().lastOrNull() } catch (_: Throwable) { null }
        if (ev != null && ev.title.isNotBlank() && System.currentTimeMillis() - ev.t < 120_000L)
            return "Abhi: " + ev.title.take(70)
        return "Abhi: koi kaam nahi chal raha"
    }

    /** "Poori screen" - wahi WebView bade dialog mein. Band karne par wapas card mein (page wahin). */
    private fun openLiveFull() {
        if (!liveBrowserOn()) return
        if (!LiveBrowser.hasPage()) { toast("Pehle koi site khulne do"); return }
        var dlg: AlertDialog? = null
        try {
            val w = LiveBrowser.view(this)
            val holder = FrameLayout(this).apply { setBackgroundColor(0xFF06040F.toInt()) }
            val col = lin()
            val bar = lin(false).apply {
                gravity = Gravity.CENTER_VERTICAL; background = jPillBg(10f, jViolet)
                setPadding(jp(8f), jp(5f), jp(8f), jp(5f))
            }
            bar.put(jt("SARA Browser", 10f, jWhite, true), 0, -2, 1f)
            bar.put(jt("\u2715  Band karo", 9.5f, jWhite, true).apply {
                background = jPillBg(8f, jCyan); setPadding(jp(9f), jp(4f), jp(9f), jp(4f)); isClickable = true
                setOnClickListener { try { dlg?.dismiss() } catch (_: Throwable) { } }
            }, -2, -2, l = 6)
            col.put(bar, -1, -2, b = 4)
            (w.parent as? android.view.ViewGroup)?.removeView(w)
            holder.addView(w, FrameLayout.LayoutParams(-1, -1))
            col.put(holder, -1, 0, 1f)
            val d = AlertDialog.Builder(this).setView(col).create()
            dlg = d
            d.setOnDismissListener {
                jLiveFullOpen = false
                hd.post { jLivePaint() }
            }
            jLiveFullOpen = true
            d.show()
            d.window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        } catch (e: Throwable) {
            jLiveFullOpen = false
            toast("Poori screen nahi khul saki")
        }
    }

    private fun jTaskRow(goal: String, badge: String, c: Int, active: Boolean, fr: Float?, id: Long): View {
        val box = lin().apply {
            background = GradientDrawable().apply {
                setColor(if (active) 0x33305FD0 else 0x18FFFFFF); cornerRadius = jp(8f).toFloat()
                setStroke(maxOf(1, dp(1)), if (active) 0x663B82F6 else 0x1FFFFFFF)
            }
            setPadding(jp(7f), jp(5f), jp(7f), jp(5f)); isClickable = true
            setOnClickListener { taskViewId = id; go("taskview") }
        }
        val r = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
        r.put(View(this).apply { background = jOval(c) }, jp(7f), jp(7f), r = 6)
        r.put(jt(goal.take(48), 9f, jWhite, active).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, 0, -2, 1f)
        r.put(jt(badge, 8f, c, true).apply { maxLines = 1 }, -2, -2, l = 4)
        box.put(r)
        if (fr != null) box.put(BarView(this, jBlue).apply { frac = fr }, -1, jp(3f), t = 4)
        return box
    }

    // ---------- live refresh (har 1.5 sec, sirf asli data) ----------
    private fun jRefresh() {
        if (!jOn() || isFinishing) return
        val net = netOnline()
        jSys?.text = jTwo("System:", if (net) "Online" else "Offline", if (net) jGreen else jRed, "\u25CF")
        jSes?.text = jTwo("Session:", if (Brain.active) "LIVE VOICE" else "Standby", if (Brain.active) jGreen else jViolet, "\u26A1\uFE0E")
        val keys = (if (Keys.gemSet()) 1 else 0) + (if (Keys.orSet()) 1 else 0) + (if (Keys.extraSet()) 1 else 0) + (if (Keys.xaiSet()) 1 else 0)
        jApiV?.text = "$keys/4"; jApiBar?.frac = keys / 4f
        val rt = Runtime.getRuntime()
        val pct = ((rt.totalMemory() - rt.freeMemory()) * 100 / rt.maxMemory()).toInt().coerceIn(0, 100)
        jRamV?.text = "$pct%"; jRamBar?.frac = pct / 100f
        val now = System.currentTimeMillis()
        if (net && now - jPingAt > 20_000L) {
            jPingAt = now
            Thread {
                val ms = try {
                    val t0 = android.os.SystemClock.elapsedRealtime()
                    apiHttp.newBuilder().callTimeout(6, TimeUnit.SECONDS).build()
                        .newCall(Request.Builder().url("https://www.gstatic.com/generate_204").build()).execute().use { }
                    android.os.SystemClock.elapsedRealtime() - t0
                } catch (_: Throwable) { -1L }
                jPingMs = ms
            }.start()
        }
        val ms = jPingMs
        jNet?.text = when {
            !net -> jTwo("Network:", "Offline", jRed, "\u25CF")
            ms == -2L -> jTwo("Network:", "Checking...", jMut, "\u25CF")
            ms < 0L -> jTwo("Network:", "No reply", jRed, "\u25CF")
            ms < 250L -> jTwo("Network:", "Optimal (${ms}ms)", jGreen, "\u25CF")
            ms < 900L -> jTwo("Network:", "Good (${ms}ms)", jGreen, "\u25CF")
            ms < 1800L -> jTwo("Network:", "Fair (${ms}ms)", jAmber, "\u25CF")
            else -> jTwo("Network:", "Slow (${ms}ms)", jRed, "\u25CF")
        }
        val ok = net && keys > 0
        jDot?.background = jOval(if (ok) jGreen else jRed)
        jConn?.text = if (!net) "Offline" else if (keys == 0) "API key missing" else "Connected"
        val mdl = Store.s("model", "").removePrefix("models/").trim()
        jModel?.text = "Model: " + (if (mdl.isBlank()) "Auto (Gemini Live)" else mdl)
        if (jMicOn != Brain.active) {
            jMicOn = Brain.active
            jMicHolder?.let { it.removeAllViews(); it.addView(jMic(), FrameLayout.LayoutParams(-1, -1)) }
        }
        // greeting ke neeche: taaza jawab (90 sec) ya default
        val last = try { Brain.msgs.lastOrNull { it.r != "u" }?.t } catch (_: Throwable) { null }
        jSub?.text = if (last != null && now - jReplyAt < 90_000L) last.take(150)
            else if (Brain.active) "Live voice ON \u2014 bolo, main sun rahi hoon."
            else "Your Personal AI Assistant."
        // live workspace
        val c = Tasks.current
        val running = Tasks.running && c != null
        val paused = running && (Tasks.isUserPaused || c!!.status == "paused")
        jLiveBar?.indeterminate = running && !paused
        jLiveTitle?.text = if (paused) "Task paused" else if (running) "Autonomous agent activity" else "Agent idle"
        val evs = try { Work.events() } catch (_: Throwable) { emptyList() }
        val lines = ArrayList<String>()
        if (running) lines.add(synchronized(c!!.steps) { c.steps.lastOrNull() } ?: "shuru ho raha hai...")
        for (e in evs.takeLast(3).reversed()) lines.add(kindMark(e.kind) + " " + e.title)
        jLiveSub?.text = if (lines.isEmpty()) "Abhi koi activity nahi.\nVoice se kaho ya \"task: ...\" likho." else lines.take(4).joinToString("\n")
        // v9.21: card ke upar "Abhi: ..." line + SARA ka apna browser (nayi site khulte hi browser tab)
        jNowTxt?.text = jNowLine()
        if (LiveBrowser.openedAt > 0L && LiveBrowser.openedAt != jLiveSeen) {
            jLiveSeen = LiveBrowser.openedAt; jLiveTab = "web"; jLiveSig = ""
        }
        if (!liveBrowserOn()) { jLiveTab = "live"; jLiveSig = "" }
        val bsig = jLiveTab + "|" + liveBrowserOn()
        if (bsig != jLiveSig) { jLiveSig = bsig; jLivePaint() } else jLiveAttach()
        // task list
        val list = jTaskList
        if (list != null) {
            val hist = try { Tasks.history() } catch (_: Throwable) { emptyList() }
            val n = if (running) synchronized(c!!.steps) { c.steps.size } else 0
            val sig = "${c?.id}|$n|$paused|$running|${hist.firstOrNull()?.id}|${hist.firstOrNull()?.status}|${hist.size}"
            if (sig != jTaskSig) {
                jTaskSig = sig
                list.removeAllViews()
                if (running) {
                    val mx = Tasks.maxSteps()
                    val p = (n * 100 / mx).coerceIn(1, 99)
                    list.put(jTaskRow(c!!.goal, if (paused) "Paused" else "$p%", jBlue, true, n / mx.toFloat(), c.id), -1, -2, b = 4)
                }
                for (t in hist.filter { !(running && it.id == c?.id) }.take(4)) {
                    val (label, col) = when (t.status) {
                        "done" -> "Completed" to jGreen
                        "failed" -> "Failed" to jRed
                        "stopped" -> "Stopped" to jMut
                        else -> t.status to jMut
                    }
                    list.put(jTaskRow(t.goal, label, col, false, null, t.id), -1, -2, b = 4)
                }
                if (!running && hist.isEmpty()) list.put(jt("Koi task nahi. Neeche input mein  task: <kaam>  likho ya \"+ Task\" dabao.", 8.5f, jMut), -1, -2)
            }
        }
    }

    // ---------- non-home page wrapper ----------
    private val jSubs = mapOf(
        "voicepage" to "Configure your AI voice settings and preferences",
        "work" to "Live view of everything SARA is doing",
        "tasks" to "Run and manage automatic tasks and agents",
        "browser" to "Open websites, search and research",
        "schedule" to "Calendar, events and alarms",
        "projects" to "Build websites and apps",
        "files" to "Documents and files made by SARA",
        "memory" to "Chats, facts and what SARA remembers",
        "hub_conn" to "Google, WhatsApp and other connections",
        "settings" to "Customize your AI Assistant experience")

    private fun jPage(): View {
        val col = lin().apply { background = jPanel(14f) }
        val bar = lin(false).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(jp(10f) + jIn(), jp(6f) + jIn(), jp(10f) + jIn(), jp(2f)) }
        if (stack.isNotEmpty()) bar.put(circleIcon("back", 26) { back() }, jp(24f), jp(24f), r = 8)
        val nav = jNav.firstOrNull { it[0] == jNavOf(cur) }
        val ttl = titleOf(cur).ifBlank { nav?.get(2) ?: brand() }
        if (nav != null) bar.put(iv(nav[1], 0xFFC4A1FF.toInt()), jp(24f), jp(24f), r = 8)
        val tb = lin()
        tb.put(jt(ttl, 15f, jWhite, true).apply { maxLines = 1 })
        val sub = jSubs[jNavOf(cur)] ?: ""
        if (sub.isNotEmpty()) tb.put(jt(sub, 8.5f, jMut).apply { maxLines = 1 })
        bar.put(tb, -2, -2)
        if (cur == "voicepage") {
            bar.put(WaveView(this), 0, jp(30f), 1f, l = 10, r = 10)
            bar.put(jMic(), jp(34f), jp(34f))
        } else if (cur == "settings" && jOn()) {
            bar.put(WaveView(this), 0, jp(30f), 1f, l = 10, r = 10)
            val tp = lin(false).apply { gravity = Gravity.CENTER_VERTICAL; background = jPillBg(12f, jAccent()); setPadding(jp(8f), jp(3f), jp(8f), jp(3f)) }
            tp.put(iv("sliders", jAccent()), jp(16f), jp(16f), r = 6)
            val tt = lin()
            tt.put(jt("Total Settings", 8f, jMut).apply { maxLines = 1 })
            tt.put(jt("12 Options", 10f, jWhite, true).apply { maxLines = 1 })
            tp.put(tt, -2, -2)
            bar.put(tp, -2, -2)
        } else bar.put(View(this), 0, 1, 1f)
        col.put(bar)
        col.put(screen(), -1, 0, 1f)
        if (Store.b("anim", true)) {
            tb.alpha = 0f; tb.translationX = -jp(12f).toFloat()
            tb.animate().alpha(1f).translationX(0f).setDuration(220).start()
        }
        return col
    }

    // =====================================================================================
    //  SETTINGS (mockup jaisa): tabs + Profile / Appearance / Voice / System Preferences cards
    //  Pehle wali sab settings "Advanced" tab mein hain (purani tile grid, kuch hata nahi).
    // =====================================================================================
    private var setTab = "Profile"
    private var setSavedView: View? = null
    private val jAccents = intArrayOf(0xFF8B5CF6.toInt(), 0xFF22D3EE.toInt(), 0xFFEC4899.toInt(), 0xFF34D399.toInt(), 0xFFF59E0B.toInt(), 0xFFFACC15.toInt())
    private fun jAccent(): Int = jAccents[Store.i("accent", 0).coerceIn(0, jAccents.size - 1)]

    /** view ko hamesha upar-neeche / aage-peechhe jhoomne wali halki animation (view hatne par khud ruk jati hai) */
    private fun jLoop(v: View, prop: String, a: Float, b: Float, ms: Long) {
        val an = ObjectAnimator.ofFloat(v, prop, a, b).apply {
            duration = ms; repeatCount = ObjectAnimator.INFINITE; repeatMode = ObjectAnimator.REVERSE
            interpolator = android.view.animation.AccelerateDecelerateInterpolator()
        }
        v.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(x: View) { if (!an.isStarted) an.start() }
            override fun onViewDetachedFromWindow(x: View) { an.cancel() }
        })
    }

    private fun sSaved() {
        toast("Settings Saved!")
        setSavedView?.let { v ->
            v.scaleX = 0.8f; v.scaleY = 0.8f
            v.animate().scaleX(1f).scaleY(1f).setDuration(280L).setInterpolator(android.view.animation.OvershootInterpolator()).start()
        }
    }

    private fun sTabs(): View {
        val tabs = listOf(
            arrayOf("Profile", "user", ""), arrayOf("Messaging", "chat", ""), arrayOf("Voice & Character", "mic", ""),
            arrayOf("Phone Control", "phone", ""), arrayOf("Google Services", "globe", ""), arrayOf("Advanced", "gear", ""))
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val row = lin(false).apply { setPadding(jp(8f), jp(3f), jp(8f), jp(3f)) }
        for ((i, t) in tabs.withIndex()) {
            val sel = t[0] == setTab
            val pill = lin(false).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(jp(10f), jp(5f), jp(12f), jp(5f))
                background = if (sel) GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(jAccent(), 0xFF4F46E5.toInt(), 0xFF2563EB.toInt())).apply { cornerRadius = jp(14f).toFloat() }
                    else jPillBg(14f, 0xFF4B5BD6.toInt())
                isClickable = true
                setOnClickListener { if (t[2].isEmpty()) { setTab = t[0]; render(false) } else go(t[2]) }
            }
            pill.put(iv(t[1], if (sel) jWhite else 0xFFC4C0E8.toInt()), jp(13f), jp(13f), r = 5)
            pill.put(jt(t[0], 9f, if (sel) jWhite else 0xFFD8D3F2.toInt(), sel).apply { maxLines = 1 }, -2, -2)
            row.put(pill, -2, -2, r = 5)
            if (Store.b("anim", true)) {
                pill.alpha = 0f; pill.translationY = -jp(6f).toFloat()
                pill.animate().alpha(1f).translationY(0f).setStartDelay(i * 40L).setDuration(200L).start()
            }
        }
        hs.addView(row)
        return hs
    }

    private fun sCard(icon: String, title: String, sub: String, c: Int): LinearLayout {
        val card = lin().apply {
            background = NeonBg(jp(14f).toFloat(), dp(4).toFloat(), maxOf(1f, dp(1).toFloat()),
                intArrayOf(c, 0xFF6D5CFF.toInt(), 0xFFD946EF.toInt()), 0xF00B0A2C.toInt(), 0xF0150E40.toInt(), Store.b("anim", true))
            setPadding(jp(8f) + jIn(), jp(6f) + jIn(), jp(8f) + jIn(), jp(6f) + jIn())
        }
        val h = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
        h.put(iv(icon, c), jp(20f), jp(20f), r = 7)
        val tl = lin()
        tl.put(jt(title, 11.5f, jWhite, true).apply { maxLines = 1 })
        tl.put(jt(sub, 8f, jMut).apply { maxLines = 1 })
        h.put(tl, 0, -2, 1f)
        card.put(h, -1, -2, b = 5)
        return card
    }

    private fun sField(icon: String, label: String, value: String, right: String, click: () -> Unit): View {
        val r = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
        val ib = FrameLayout(this).apply { background = jPillBg(10f, jViolet) }
        ib.addView(iv(icon, 0xFFC4A1FF.toInt()), FrameLayout.LayoutParams(jp(13f), jp(13f), Gravity.CENTER))
        r.put(ib, jp(24f), jp(24f), r = 6)
        val col = lin()
        col.put(jt(label, 8f, jMut).apply { maxLines = 1 })
        val v = lin(false).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = jPillBg(8f, 0xFF3B4BA8.toInt())
            setPadding(jp(7f), jp(3f), jp(7f), jp(3f))
            isClickable = true
            setOnClickListener { click() }
        }
        v.put(jt(if (value.isBlank()) "-" else value, 10f, jWhite, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, 0, -2, 1f)
        v.put(jt(right, 10f, 0xFFC4A1FF.toInt(), true), -2, -2, l = 4)
        col.put(v, -1, -2, t = 1)
        r.put(col, 0, -2, 1f)
        return r
    }

    private fun sSwitch(icon: String, title: String, sub: String, key: String, def: Boolean, c: Int, after: (Boolean) -> Unit): View {
        val r = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
        r.put(iv(icon, c), jp(16f), jp(16f), r = 7)
        val t = lin()
        t.put(jt(title, 9.5f, jWhite, true).apply { maxLines = 1 })
        if (sub.isNotEmpty()) t.put(jt(sub, 7.5f, jMut).apply { maxLines = 1 })
        r.put(t, 0, -2, 1f)
        val sw = Switch(this).apply {
            isChecked = Store.b(key, def)
            val st = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = android.content.res.ColorStateList(st, intArrayOf(0xFFFFFFFF.toInt(), 0xFFB9B3DA.toInt()))
            trackTintList = android.content.res.ColorStateList(st, intArrayOf(0xFF3B82F6.toInt(), 0x66FFFFFF))
            setOnCheckedChangeListener { _, v -> Store.put(key, v); after(v) }
        }
        r.put(sw, -2, -2, l = 4)
        return r
    }

    private fun sSeg(options: List<Array<String>>, selected: String, onPick: (String) -> Unit): View {
        val row = lin(false)
        for ((i, o) in options.withIndex()) {
            val sel = o[0] == selected
            val pill = lin(false).apply {
                gravity = Gravity.CENTER
                setPadding(jp(4f), jp(4f), jp(4f), jp(4f))
                background = if (sel) NeonBg(jp(10f).toFloat(), dp(2).toFloat(), maxOf(1f, dp(1).toFloat()), intArrayOf(jAccent(), 0xFFD946EF.toInt()), 0xF02A1470.toInt(), 0xF03A1B8A.toInt())
                    else jPillBg(10f, 0xFF3B4BA8.toInt())
                isClickable = true
                setOnClickListener { onPick(o[0]) }
            }
            pill.put(iv(o[1], if (sel) jWhite else jMut), jp(12f), jp(12f), r = 3)
            pill.put(jt(o[0], 8.5f, if (sel) jWhite else jMut, sel).apply { maxLines = 1 }, -2, -2)
            row.put(pill, 0, -2, 1f, l = if (i == 0) 0 else 3)
        }
        return row
    }

    private fun sProfileCard(): View {
        val card = sCard("user", "Profile Settings", "Manage your personal information", jAccent())
        val top = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
        val av = FrameLayout(this).apply { clipChildren = false }
        av.addView(avatarView(true), FrameLayout.LayoutParams(jp(64f), jp(64f), Gravity.CENTER))
        av.addView(circleIcon("camera", 22) { go("avatar") }, FrameLayout.LayoutParams(jp(22f), jp(22f), Gravity.END or Gravity.BOTTOM))
        top.put(av, jp(72f), jp(72f), r = 6)
        val f = lin()
        f.put(sField("user", "Your Name", brand(), "\u270E") {
            ask("Dashboard / assistant ka naam (khali = Mehar Jarvis AI)", Store.s("brand")) { Store.put("brand", it.trim()); render(false) }
        })
        f.put(sField("star", "Your Nickname", name(), "\u270E") {
            ask("Nickname (jis naam se bulate ho)", name()) { if (it.isNotBlank()) Store.put("name", it.trim()); render(false) }
        }, t = 4)
        f.put(sField("globe", "Preferred Language", Store.s("lang", "Urdu"), "\u25BE") {
            chooseSetting("Preferred Language", "lang", "Urdu", listOf("Urdu", "Hinglish", "Hindi", "English"), "Urdu")
        }, t = 4)
        top.put(f, 0, -2, 1f)
        card.put(top)
        val br = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
        br.put(jt("\u21BA  Reset", 9.5f, 0xFFE0DCF5.toInt(), true).apply {
            gravity = Gravity.CENTER; maxLines = 1
            background = jPillBg(10f, 0xFF3B4BA8.toInt()); setPadding(jp(8f), jp(6f), jp(8f), jp(6f)); isClickable = true
            setOnClickListener { confirm("Naam, nickname aur zabaan default par wapas aa jayenge. Chats/memory nahi mitengi. Pakka?") { Store.put("brand", ""); Store.put("name", "SARA"); Store.put("lang", "Urdu"); render(false) } }
        }, 0, -2, 1f, r = 4)
        br.put(jt("\u2713  Save Changes", 9.5f, jWhite, true).apply {
            gravity = Gravity.CENTER; maxLines = 1
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(jAccent(), 0xFF3B82F6.toInt())).apply { cornerRadius = jp(10f).toFloat() }
            setPadding(jp(8f), jp(6f), jp(8f), jp(6f)); isClickable = true
            setOnClickListener { sSaved() }
        }, 0, -2, 1.5f)
        card.put(br, -1, -2, t = 6)
        return card
    }

    private fun sLookCard(): View {
        val card = sCard("palette", "Appearance Settings", "Customize the look & feel", 0xFFEC4899.toInt())
        val r1 = lin(false)
        val a = lin()
        a.put(jt("Theme Mode", 9f, jWhite, true).apply { maxLines = 1 })
        a.put(sSeg(listOf(arrayOf("Auto", "auto"), arrayOf("Light", "sun"), arrayOf("Dark", "moon")), Store.s("theme", "Dark")) { Store.put("theme", it); render(false) }, t = 3)
        r1.put(a, 0, -2, 1.5f, r = 6)
        val b = lin()
        b.put(jt("Accent Color", 9f, jWhite, true).apply { maxLines = 1 })
        val sw = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
        for ((i, c) in jAccents.withIndex()) {
            val sel = Store.i("accent", 0) == i
            val dot = View(this).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c); if (sel) setStroke(maxOf(2, dp(2)), jWhite) }
                isClickable = true
                setOnClickListener { Store.put("accent", i); render(false) }
            }
            sw.put(dot, jp(if (sel) 18f else 14f), jp(if (sel) 18f else 14f), r = 4)
        }
        b.put(sw, -1, jp(22f), t = 3)
        r1.put(b, 0, -2, 1f)
        card.put(r1)
        card.put(jt("Jarvis dashboard hamesha dark rehta hai; Light/Auto purane screens par chalta hai.", 7f, jMut).apply { maxLines = 2 }, -1, -2, t = 2)
        val r2 = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
        val l = lin()
        l.put(sSwitch("sparkle", "Animations", "Enable best animations", "anim", true, jAccent()) { render(false) })
        l.put(sSwitch("palette", "Glass Effects", "Enable glass effects", "glassfx", true, 0xFFEC4899.toInt()) { render(false) }, t = 5)
        r2.put(l, 0, -2, 1.3f, r = 6)
        val pv = FrameLayout(this).apply {
            background = NeonBg(jp(10f).toFloat(), dp(2).toFloat(), maxOf(1f, dp(1).toFloat()), intArrayOf(jAccent(), 0xFFD946EF.toInt()), 0xF0070522.toInt(), 0xF00B0732.toInt(), Store.b("anim", true))
        }
        pv.addView(WaveView(this), FrameLayout.LayoutParams(-1, -1).apply { setMargins(jp(6f), jp(6f), jp(6f), jp(14f)) })
        pv.addView(jt("\u25C9 Live Preview", 7.5f, jWhite, true).apply { maxLines = 1; gravity = Gravity.CENTER },
            FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = jp(3f) })
        r2.put(pv, 0, jp(52f), 1f)
        card.put(r2, -1, -2, t = 6)
        return card
    }

    private fun sVoiceCard(): View {
        val card = sCard("mic", "Voice Settings", "Adjust your voice assistant", jCyan)
        val r = lin(false)
        r.put(sField("volume", "Voice", Store.s("voice", "Aoede"), "\u25BE") {
            chooseSetting("Awaaz (Voice)", "voice", "Aoede", voices, "Aoede")
        }, 0, -2, 1f, r = 5)
        r.put(sField("heart", "Voice Style", Store.s("emotion", "Playful Friend"), "\u25BE") {
            chooseSetting("Voice / Emotion Style", "emotion", "Playful Friend", emotions, "Playful Friend")
        }, 0, -2, 1f)
        card.put(r)
        val b = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
        b.put(WaveView(this), 0, jp(30f), 1f, r = 6)
        b.put(jt("\u25B6  Test Voice", 9.5f, jWhite, true).apply {
            gravity = Gravity.CENTER; maxLines = 1
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFF8B5CF6.toInt(), 0xFF3B82F6.toInt())).apply { cornerRadius = jp(10f).toFloat() }
            setPadding(jp(12f), jp(6f), jp(12f), jp(6f)); isClickable = true
            setOnClickListener { if (Brain.active) { sendChat("Awaaz test: ek chhoti si pyari line bolo."); } else power() }
        }, -2, -2)
        card.put(b, -1, -2, t = 6)
        return card
    }

    private fun sSystemCard(): View {
        val card = sCard("gear", "System Preferences", "Configure system behavior", jViolet)
        val r = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
        val l = lin()
        l.put(sSwitch("power", "Start with System", "", "boot_start", true, jAccent()) { })
        l.put(sSwitch("bell", "Show Notifications", "", "notif_on", true, jAccent()) { }, t = 4)
        l.put(sSwitch("refresh", "Auto Save Settings", "", "autosave", true, jAccent()) { }, t = 4)
        r.put(l, 0, -2, 1.5f, r = 6)
        val badge = lin().apply { gravity = Gravity.CENTER }
        val ck = FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x3334D399); setStroke(maxOf(2, dp(2)), jGreen) }
        }
        ck.addView(iv("check", jGreen), FrameLayout.LayoutParams(jp(18f), jp(18f), Gravity.CENTER))
        badge.put(ck, jp(36f), jp(36f))
        badge.put(jt("Settings Saved!", 10f, jWhite, true).apply { gravity = Gravity.CENTER; maxLines = 1 }, -2, -2, t = 3)
        badge.put(jt("Enjoy the best experience \u2665", 7.5f, jMut).apply { gravity = Gravity.CENTER; maxLines = 2 }, -2, -2, t = 1)
        setSavedView = badge
        if (Store.b("anim", true)) { jLoop(ck, "scaleX", 1f, 1.1f, 900L); jLoop(ck, "scaleY", 1f, 1.1f, 900L) }
        r.put(badge, 0, -2, 1f)
        card.put(r)
        return card
    }

    private fun sInput(): View {
        val ib = lin(false).apply { gravity = Gravity.CENTER_VERTICAL; background = jPillBg(14f); setPadding(jp(10f), jp(2f), jp(4f), jp(2f)) }
        ib.put(iv("wave", jCyan), jp(16f), jp(16f), r = 6)
        val et = EditText(this).apply {
            hint = "Ask ${brand()} anything or speak..."; setHintTextColor(jMut); setTextColor(jWhite)
            textSize = 11f * ju(); background = null; setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setPadding(jp(2f), jp(5f), jp(2f), jp(5f))
        }
        ib.put(et, 0, -2, 1f)
        fun send() {
            val t = et.text.toString().trim()
            if (t.isEmpty()) return
            if (jTaskCmd(t)) { et.setText(""); return }
            if (sendChat(t)) { et.setText(""); if (cur != "chat") go("chat") }
        }
        et.setOnEditorActionListener { _, _, _ -> send(); true }
        val sb = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF8B5CF6.toInt(), 0xFF3B82F6.toInt())).apply { shape = GradientDrawable.OVAL }
            isClickable = true; setOnClickListener { send() }
        }
        sb.addView(iv("send", jWhite), FrameLayout.LayoutParams(jp(15f), jp(15f), Gravity.CENTER))
        ib.put(sb, jp(29f), jp(29f))
        return ib
    }

    private fun settingsMock(): View {
        setSavedView = null
        val root = lin()
        root.put(sTabs(), -1, -2, t = 2)
        if (setTab == "Advanced") {
            root.put(settingsScreen(), -1, 0, 1f)
            return root
        }
        if (setTab == "Messaging" || setTab == "Voice & Character" || setTab == "Phone Control" || setTab == "Google Services") {
            val old = gridMode
            val v = try {
                gridMode = setTab == "Voice & Character" || setTab == "Phone Control"
                when (setTab) {
                    "Messaging" -> waScreen()
                    "Voice & Character" -> hubVoice()
                    "Phone Control" -> setPhone()
                    else -> googleScreen()
                }
            } finally { gridMode = old }
            root.put(v, -1, 0, 1f)
            return root
        }
        val sc = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val cols = lin(false).apply { setPadding(dp(8), dp(2), dp(8), dp(4)) }
        val left = lin()
        val right = lin()
        left.put(sProfileCard(), -1, -2, b = 5)
        left.put(sVoiceCard(), -1, -2)
        right.put(sLookCard(), -1, -2, b = 5)
        right.put(sSystemCard(), -1, -2)
        cols.put(left, 0, -2, 1f, r = 3)
        cols.put(right, 0, -2, 1f, l = 3)
        sc.addView(cols)
        if (Store.b("anim", true)) {
            for (v in listOf(left, right)) {
                v.alpha = 0f; v.translationY = jp(10f).toFloat()
                v.animate().alpha(1f).translationY(0f).setDuration(240L).start()
            }
        }
        root.put(sc, -1, 0, 1f)
        root.put(sInput(), -1, jp(36f), t = 2, b = 6, l = 8, r = 8)
        return root
    }

    // ---------- Settings (landscape grid) ----------
    private fun jTile(t: HubTile, click: (() -> Unit)? = null): View {
        val box = lin(false).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(jp(9f), jp(6f), jp(7f), jp(6f))
            background = NeonBg(jp(14f).toFloat(), dp(3).toFloat(), maxOf(1f, dp(1).toFloat()),
                intArrayOf(t.edge, 0xFF6D5CFF.toInt()),
                (t.c1 and 0x00FFFFFF) or 0xF0000000.toInt(), (t.c2 and 0x00FFFFFF) or 0xF0000000.toInt())
            isClickable = true; isFocusable = true
            setOnClickListener { if (click != null) click() else go(t.route) }
        }
        box.put(iv(t.icon, t.edge), jp(22f), jp(22f), r = 7)
        val lab = lin()
        lab.put(jt(t.title, 9.5f, jWhite, true).apply { maxLines = 2 }, -2, -2)
        lab.put(jt(t.sub, 8f, 0xCCFFFFFF.toInt()).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, -2, -2, t = 1)
        box.put(lab, 0, -2, 1f)
        return box
    }

    private fun jTileAction(route: String): (() -> Unit)? {
        if (route == "brand") return fun() { ask("Dashboard ka naam (khali = Mehar Jarvis AI)", Store.s("brand")) { Store.put("brand", it.trim()); render(false) } }
        if (route == "diag_run") return fun() { runDiag() }
        if (route == "overlay_run") return fun() { startOverlay() }
        if (route == "reset") return fun() { confirm("Saari memory, chats aur settings mit jayengi. Pakka?") { Brain.stop(); Store.resetAll(); stack.clear(); cur = "home"; render() } }
        return null
    }

    /** "Always Here For You" banner (girl + brand + dil) */
    private fun jBanner(): View {
        val ban = lin(false).apply { gravity = Gravity.CENTER_VERTICAL; background = jPillBg(16f, 0xFF8B5CF6.toInt()); setPadding(jp(3f), jp(3f), jp(8f), jp(3f)) }
        val girl = ImageView(this).apply {
            setImageResource(R.drawable.mascot_girl); scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply { cornerRadius = jp(13f).toFloat(); setColor(0xFF1B1240.toInt()) }
            outlineProvider = ViewOutlineProvider.BACKGROUND; clipToOutline = true
        }
        ban.put(girl, jp(96f), -1, r = 10)
        val bt = lin()
        bt.put(jt("\u2726 ${brand()}", 12f, 0xFFFFD27A.toInt(), true).apply { setTypeface(typeface, android.graphics.Typeface.BOLD_ITALIC); maxLines = 1 })
        bt.put(jt("Always Here For You...", 9.5f, 0xFFFFE4A8.toInt()).apply { setTypeface(typeface, android.graphics.Typeface.ITALIC); maxLines = 1 })
        ban.put(bt, 0, -2, 1f)
        ban.put(jt("\u2665", 16f, 0xFFF472B6.toInt(), true), -2, -2)
        return ban
    }

    private fun settingsScreen(): View {
        val col = lin().apply { setPadding(dp(8), dp(2), dp(8), dp(8)) }
        col.put(jt("${brand()} \u2022 Control Center", 9.5f, jMut), b = 4)
        val tiles = listOf(
            HubTile("chip", "AI Brain & Research", "Keys \u2022 Models", 0xFF3A0D63.toInt(), 0xFF1A0A3A.toInt(), 0xFFC026D3.toInt(), "hub_brain"),
            HubTile("mic", "Voice & Language", "Voice \u2022 Hey Sara", 0xFF0B3A4A.toInt(), 0xFF0A1B3A.toInt(), 0xFF22D3EE.toInt(), "hub_voice"),
            HubTile("phone", "Phone Control", "Screen \u2022 Typing", 0xFF0B2A5E.toInt(), 0xFF0A1740.toInt(), 0xFF38BDF8.toInt(), "set_phone"),
            HubTile("link", "Connections", "Google \u2022 WhatsApp", 0xFF2E0F5E.toInt(), 0xFF170B3A.toInt(), 0xFFA78BFA.toInt(), "hub_conn"),
            HubTile("db", "Memory & Storage", "Chats \u2022 Facts", 0xFF0B3A2E.toInt(), 0xFF0A2420.toInt(), 0xFF34D399.toInt(), "memory"),
            HubTile("shield", "Privacy & Security", "Permissions", 0xFF4A2A0B.toInt(), 0xFF2A1708.toInt(), 0xFFF59E0B.toInt(), "set_priv"),
            HubTile("palette", "Appearance", "Dashboard \u2022 Theme", 0xFF5E0B3A.toInt(), 0xFF2E0A26.toInt(), 0xFFEC4899.toInt(), "hub_look"),
            HubTile("rocket", "Updates & Modules", "New features", 0xFF241B6E.toInt(), 0xFF110D40.toInt(), 0xFF818CF8.toInt(), "hub_mods"),
            HubTile("rocket", "Update Center", updateTileSub(), 0xFF0B3A2E.toInt(), 0xFF0A2420.toInt(), 0xFF34D399.toInt(), "update"),
            HubTile("gear", "About", "Version ${appVersion()}", 0xFF1B1550.toInt(), 0xFF0E0B2E.toInt(), 0xFF8B5CF6.toInt(), "about"),
            HubTile("user", "Brand name", brand(), 0xFF0B3A4A.toInt(), 0xFF0A1B3A.toInt(), 0xFF22D3EE.toInt(), "brand"),
            HubTile("bolt", "Diagnostics", "Asli test", 0xFF4A2A0B.toInt(), 0xFF2A1708.toInt(), 0xFFF59E0B.toInt(), "diag_run"),
            HubTile("refresh", "Reset", "Sab kuch mitao", 0xFF2A0F6E.toInt(), 0xFF140A40.toInt(), 0xFFA855F7.toInt(), "reset"),
            HubTile("heart", "Emotions & Mood", "Pyaar \u2022 Naraazgi", 0xFF5E0B3A.toInt(), 0xFF2E0A26.toInt(), 0xFFEC4899.toInt(), "mood"),
            HubTile("monitor", "Overlay", "Floating icon", 0xFF0B3A4A.toInt(), 0xFF0A1B3A.toInt(), 0xFF22D3EE.toInt(), "overlay_run"))
        val per = 5
        val nrows = (tiles.size + per - 1) / per
        for (ri in 0 until nrows) {
            val row = lin(false)
            for (k in 0 until per) {
                val idx = ri * per + k
                if (idx < tiles.size) {
                    val t = tiles[idx]
                    row.put(jTile(t, jTileAction(t.route)), 0, -1, 1f, l = if (k == 0) 0 else 3, r = if (k == per - 1) 0 else 3)
                } else row.put(View(this), 0, -1, 1f, l = 3)
            }
            col.put(row, -1, 0, 1f, b = 6)
        }
        col.put(jBanner(), -1, jp(46f), t = 2)
        return col
    }

    // ---------- Settings pages: bina scroll ka grid (Row list ko tiles mein badalta hai) ----------
    private fun jRowsGrid(rows: List<Row>): View {
        val n = rows.size
        val cols = when { n <= 3 -> 3; n <= 16 -> 4; else -> 5 }
        val nrows = (n + cols - 1) / cols
        val root = lin().apply { setPadding(dp(8), dp(4), dp(8), dp(8)) }
        var order = 0
        for (ri in 0 until nrows) {
            val line = lin(false)
            for (k in 0 until cols) {
                val idx = ri * cols + k
                if (idx >= n) { line.put(View(this), 0, -1, 1f, l = 4); continue }
                val r = rows[idx]
                val on = r.sw == true
                val tint = if (r.danger) 0xFFEF4444.toInt() else 0xFF8B7CFF.toInt()
                val box = lin(false).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(jp(8f), jp(5f), jp(7f), jp(5f))
                    background = NeonBg(jp(13f).toFloat(), dp(3).toFloat(), maxOf(1f, dp(1).toFloat()),
                        if (r.danger) intArrayOf(0xFFEF4444.toInt(), 0xFFF97316.toInt()) else if (on) intArrayOf(0xFF22D3EE.toInt(), 0xFF8B5CF6.toInt(), 0xFFD946EF.toInt()) else intArrayOf(0xFF3B82F6.toInt(), 0xFF8B5CF6.toInt()),
                        0xF00D0B33.toInt(), 0xF0170F45.toInt())
                    isClickable = true
                }
                box.put(iv(r.icon, tint), jp(20f), jp(20f), r = 7)
                val lab = lin()
                lab.put(jt(r.title, 9f, if (r.danger) 0xFFFCA5A5.toInt() else jWhite, true).apply { maxLines = 2 }, -2, -2)
                if (r.sub.isNotEmpty()) {
                    if (r.sw == null && r.act != null) {
                        lab.put(jt(r.sub + "  \u25BE", 8f, 0xFFE0DCF5.toInt()).apply {
                            background = jPillBg(8f); setPadding(jp(6f), jp(2f), jp(6f), jp(2f)); maxLines = 2
                            ellipsize = android.text.TextUtils.TruncateAt.END
                        }, -2, -2, t = 3)
                    } else lab.put(jt(r.sub, 7.5f, jMut).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END }, -2, -2, t = 1)
                }
                box.put(lab, 0, -2, 1f)
                if (r.sw != null) {
                    val sw = Switch(this).apply {
                        isChecked = on; setOnCheckedChangeListener { _, v -> r.onSw?.invoke(v) }
                        val st = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
                        thumbTintList = android.content.res.ColorStateList(st, intArrayOf(0xFFFFFFFF.toInt(), 0xFFB9B3DA.toInt()))
                        trackTintList = android.content.res.ColorStateList(st, intArrayOf(0xFF22D3EE.toInt(), 0x66FFFFFF))
                    }
                    box.put(sw, -2, -2, l = 2)
                    box.setOnClickListener { sw.toggle() }
                } else {
                    if (r.badge != null) box.put(jt(r.badge, 7.5f, if (r.badge == "ON") jGreen else jMut, true), -2, -2, l = 3)
                    r.act?.let { a -> box.setOnClickListener { a() } }
                }
                r.del?.let { d -> box.setOnLongClickListener { d(); true } }
                line.put(box, 0, -1, 1f, l = if (k == 0) 0 else 4, r = if (k == cols - 1) 0 else 4)
                if (Store.b("anim", true)) {
                    box.alpha = 0f; box.scaleX = 0.92f; box.scaleY = 0.92f
                    box.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay((order++ * 25L).coerceAtMost(300L)).setDuration(170).start()
                }
            }
            root.put(line, -1, 0, 1f, b = 6)
        }
        return root
    }

    // ---------- Emotions & Mood page (live: dil, pyaar/naraazgi meter, buttons) ----------
    private fun jActTile(icon: String, title: String, sub: String, c: Int, click: () -> Unit): View {
        val box = lin(false).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(jp(8f), jp(6f), jp(6f), jp(6f))
            background = NeonBg(jp(13f).toFloat(), dp(3).toFloat(), maxOf(1f, dp(1).toFloat()), intArrayOf(c, 0xFF6D5CFF.toInt()), 0xF00D0B33.toInt(), 0xF0170F45.toInt())
            isClickable = true; setOnClickListener { click() }
        }
        box.put(iv(icon, c), jp(18f), jp(18f), r = 6)
        val lab = lin()
        lab.put(jt(title, 10f, jWhite, true).apply { maxLines = 2 }, -2, -2)
        lab.put(jt(sub, 8f, jMut).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }, -2, -2, t = 1)
        box.put(lab, 0, -2, 1f)
        return box
    }

    private fun feelingsPage(): View {
        val h = Mood.heat()
        val w = Mood.warm()
        val root = lin(false).apply { setPadding(dp(8), dp(4), dp(8), dp(8)) }
        val left = lin().apply { background = jPillBg(14f); gravity = Gravity.CENTER_HORIZONTAL; setPadding(jp(8f), jp(6f), jp(8f), jp(8f)) }
        val heart = HeartView(this).apply { heat = h; warm = w; sad = Mood.current() == "Udaas" && h < 3 }
        left.put(heart, -1, 0, 1f)
        left.put(jt("Abhi mood: ${Mood.current()}", 12f, jWhite, true).apply { gravity = Gravity.CENTER; maxLines = 1 }, -1, -2)
        left.put(jt(Mood.statusLine(), 9f, jMut).apply { gravity = Gravity.CENTER; maxLines = 2 }, -1, -2, t = 2)
        fun meter(label: String, v: Int, c: Int) {
            val r = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
            r.put(jt(label, 8.5f, jMut).apply { maxLines = 1 }, jp(52f), -2)
            r.put(BarView(this, c).apply { frac = v / 10f }, 0, jp(5f), 1f)
            r.put(jt("$v/10", 8f, jWhite, true), -2, -2, l = 4)
            left.put(r, -1, -2, t = 4)
        }
        meter("Pyaar", w, 0xFFEC4899.toInt())
        meter("Naraazgi", h, 0xFFF97316.toInt())
        root.put(left, 0, -1, 4f, r = 6)

        val right = lin()
        val tiles = listOf(
            Triple("sparkle", "Mood", Store.s("mood", "Auto") + " (abhi ${Mood.current()})") to 0xFFA78BFA.toInt(),
            Triple("bolt", "Nok-jhonk level", Store.s("spice", "Medium") + "  (Zyada = asli jhagda)") to 0xFFF59E0B.toInt(),
            Triple("heart", "Emotion style", Store.s("emotion", "Playful Friend")) to 0xFFEC4899.toInt(),
            Triple("chat", "Chup par poochna", if (Store.b("nudge", true)) "ON: chup rahoge to poochhegi" else "OFF") to 0xFF22D3EE.toInt(),
            Triple("check", "Manao (naraazgi zero)", "Foran maan jati hai") to 0xFF34D399.toInt(),
            Triple("send", "Test: sorry bolo", "Dekho kaise pighalti hai") to 0xFF60A5FA.toInt())
        val acts = listOf<() -> Unit>(
            { chooseSetting("Mood", "mood", "Auto", Mood.modes, "Auto") },
            { chooseSetting("Nok-jhonk level", "spice", "Medium", Mood.spices, "Medium") },
            { chooseSetting("Emotion Style", "emotion", "Playful Friend", emotions, "Playful Friend") },
            { Store.put("nudge", !Store.b("nudge", true)); render(false) },
            { Mood.calm(); toast("Maan gayi"); render(false) },
            { Mood.feel("sorry"); render(false) })
        for (ri in 0 until 3) {
            val line = lin(false)
            for (k in 0 until 2) {
                val i = ri * 2 + k
                val (info, c) = tiles[i]
                val tile = jActTile(info.first, info.second, info.third, c, acts[i])
                line.put(tile, 0, -1, 1f, l = if (k == 0) 0 else 4)
                if (Store.b("anim", true)) {
                    tile.alpha = 0f; tile.translationX = jp(10f).toFloat()
                    tile.animate().alpha(1f).translationX(0f).setStartDelay(i * 40L).setDuration(200).start()
                }
            }
            right.put(line, -1, 0, 1f, b = 6)
        }
        right.put(jt("Naraazgi 30 minute mein 1 kam hoti hai. \"Nok-jhonk: Zyada\" par naraazgi 10/10 tak ja sakti hai. Gaali, dhamki, blackmail ya control kabhi nahi hota. Sach mein pareshan ho to wo jhagda chhor kar saath deti hai.", 8f, jMut), -1, -2)
        root.put(right, 0, -1, 6f)
        return root
    }

    // ---------- Voice Assistant page ----------
    private fun voicePage(): View {
        val col = lin()
        val top = lin(false).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = NeonBg(jp(14f).toFloat(), dp(3).toFloat(), maxOf(1f, dp(1).toFloat()),
                intArrayOf(jGreen, jCyan, jViolet), 0xF0062B2A.toInt(), 0xF00E0F3A.toInt())
            setPadding(jp(10f), jp(6f), jp(10f), jp(6f))
        }
        top.put(iv("mic", jGreen), jp(22f), jp(22f), r = 8)
        val t = lin()
        t.put(jt(if (Brain.active) "Live voice: ON" else "Live voice: OFF", 11.5f, if (Brain.active) jGreen else jWhite, true))
        t.put(jt("Gemini Live se seedhi awaaz mein baat. Hey Sara aur awaaz neeche set karo.", 8.5f, jMut).apply { maxLines = 1 }, t = 1)
        top.put(t, 0, -2, 1f)
        top.put(jt(if (Brain.active) "\u25A0  Stop" else "\u25B6  Start", 11f, jWhite, true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, if (Brain.active) intArrayOf(0xFFDC2626.toInt(), 0xFF991B1B.toInt()) else intArrayOf(0xFF8B5CF6.toInt(), 0xFF3B82F6.toInt())).apply { cornerRadius = jp(14f).toFloat() }
            setPadding(jp(18f), jp(6f), jp(18f), jp(6f)); isClickable = true
            setOnClickListener { power(); hd.postDelayed({ if (cur == "voicepage" && !isFinishing) render(false) }, 800) }
        }, -2, -2, l = 8)
        col.put(top, -1, -2, t = 4, b = 6, l = 10, r = 10)
        col.put(hubVoice(), -1, 0, 1f)
        col.put(jBanner(), -1, jp(42f), t = 2, b = 6, l = 10, r = 10)
        return col
    }

    // ---------- Browser page ----------
    private fun openUrl(u: String) {
        val uri = Uri.parse(if (u.startsWith("http")) u else "https://$u")
        try { startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage("com.android.chrome")) }
        catch (e: Exception) { try { startActivity(Intent(Intent.ACTION_VIEW, uri)) } catch (e2: Exception) { toast("Browser nahi mila") } }
    }

    private fun browserPage(): View {
        val rows = ArrayList<Row>()
        rows.add(Row("globe", "Chrome kholo", "Google search ke saath", act = { openUrl("https://www.google.com") }))
        rows.add(Row("link", "Link kholo", "Koi bhi website ka address likho", act = { ask("Website address (jaise youtube.com)", "") { if (it.isNotBlank()) openUrl(it) } }))
        rows.add(Row("search", "Web search", "Google par dhoondo", act = { ask("Kya dhoondhna hai?", "") { if (it.isNotBlank()) openUrl("https://www.google.com/search?q=" + Uri.encode(it)) } }))
        rows.add(Row("sparkle", "Deep Research (SARA se)", "Kai sources se report banwao", act = { ask("Research ka topic", "", true) { if (it.isNotBlank()) suggest("Is topic par deep research karo aur sources ke saath report do: $it") } }))
        for (d in Sites.list(this)) rows.add(Row("globe", d.name, "Meri website | " + fmt(d.lastModified()) + " | tap = Chrome | lamba dabao = hatao",
            act = { openSite(d.name) }, del = { confirm("Ye website hata dun?") { d.deleteRecursively(); render(false) } }))
        if (Sites.list(this).isEmpty()) rows.add(Row("info", "Abhi koi website nahi", "Projects page se ya SARA se kaho: 'ek website banao...'"))
        return rowsView(rows, compact = true)
    }

    // ---------- Schedule page ----------
    private fun schedulePage(): View {
        val sc = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = lin().apply { setPadding(dp(10), dp(4), dp(10), dp(16)) }
        val bar = lin(false)
        fun chip(t: String, click: () -> Unit): View = jt(t, 9.5f, jWhite, true).apply {
            gravity = Gravity.CENTER; background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFF6D4BDB.toInt(), 0xFF4C2FA8.toInt())).apply { cornerRadius = jp(10f).toFloat() }
            setPadding(jp(8f), jp(7f), jp(8f), jp(7f)); isClickable = true; setOnClickListener { click() }
        }
        bar.put(chip("+ Naya event") {
            ask("Event ka naam", "") { t ->
                try {
                    startActivity(Intent(Intent.ACTION_INSERT).setData(android.provider.CalendarContract.Events.CONTENT_URI)
                        .putExtra(android.provider.CalendarContract.Events.TITLE, t))
                } catch (e: Exception) { toast("Calendar app nahi mili") }
            }
        }, 0, -2, 1f, r = 4)
        bar.put(chip("\u23F0 Alarm / Reminder") {
            ask("Alarm ka waqt (HH:MM, 24 ghante). Misaal 07:30", "07:30") { t ->
                val p = t.split(":")
                val hh = p.getOrNull(0)?.trim()?.toIntOrNull()
                val mm = p.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
                if (hh == null || hh !in 0..23 || mm !in 0..59) toast("Waqt galat hai, aise likho 07:30")
                else try {
                    startActivity(Intent(android.provider.AlarmClock.ACTION_SET_ALARM)
                        .putExtra(android.provider.AlarmClock.EXTRA_HOUR, hh)
                        .putExtra(android.provider.AlarmClock.EXTRA_MINUTES, mm)
                        .putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, brand()))
                } catch (e: Exception) { toast("Clock app nahi mili") }
            }
        }, 0, -2, 1f, r = 4)
        bar.put(chip("Google Account") { go("google") }, 0, -2, 1f)
        col.put(bar, b = 8)
        col.put(jt("AGLE 14 DIN (Google Calendar)", 9f, jViolet, true), b = 4)
        val ev = jt("", 10f, jWhite).apply { setTextIsSelectable(true) }
        col.put(ev, -1, -2)
        if (GoogleAuth.connected()) {
            ev.text = "Load ho raha hai..."
            Thread {
                val r = try { Google.calList(14) } catch (e: Throwable) { "Error: ${e.message}" }
                hd.post { if (cur == "schedule" && !isFinishing) ev.text = r.replace(Regex(" \\(id=[^)]*\\)"), "").trim() }
            }.start()
        } else {
            ev.text = "Google Account jura nahi hai. Calendar ke events yahan dekhne ke liye Google Account connect karo. Phone ke apne calendar mein event / alarm upar ke buttons se bana sakte ho."
            ev.setTextColor(jMut)
        }
        sc.addView(col)
        return sc
    }

    // ---------- Projects page ----------
    private fun projectsPage(): View {
        val rows = ArrayList<Row>()
        rows.add(Row("rocket", "Naya website banao", "Bolo kya chahiye, SARA analysis + code + test karti hai", act = {
            ask("Website kis ke liye? (jitna detail utna behtar)", "", true) { if (it.isNotBlank()) suggest("Ek website banao: $it") } }))
        rows.add(Row("phone", "Naya Android app banao", "Native app builder", act = {
            ask("App kya kare?", "", true) { if (it.isNotBlank()) suggest("Ek Android app banao: $it") } }))
        rows.add(Row("auto", "Bada kaam (Auto Task)", "Phone par khud multi-step kaam", act = { tab("tasks") }))
        for (d in Sites.list(this)) rows.add(Row("globe", d.name, "Website | " + fmt(d.lastModified()) + " | tap = kholo | lamba dabao = hatao",
            act = { openSite(d.name) }, del = { confirm("Ye website hata dun?") { d.deleteRecursively(); render(false) } }))
        if (Sites.list(this).isEmpty()) rows.add(Row("info", "Abhi koi project nahi", "Upar se pehla project shuru karo"))
        return rowsView(rows, compact = true)
    }

    // ---------- Files page ----------
    private fun filesPage(): View {
        val rows = ArrayList<Row>()
        rows.add(Row("plus", "Document jodo", "PDF, txt, csv ya tasveer chuno, phir us se sawal poochho", act = {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 10)
        }))
        for (f in Docs.list(this)) rows.add(Row("book", f.name.take(40), "Mera document | tap = sawal poochho | lamba dabao = hatao",
            act = { askDoc(f.name) }, del = { confirm("Ye document hata dun?") { f.delete(); render(false) } }))
        for (w in Work.files().take(30)) rows.add(Row("db", w.name.take(40), "SARA ne banayi | " + Work.time(w.t) + " | tap = kholo / install",
            act = { openWorkFile(w) }, del = { shareWorkFile(w) }))
        if (rows.size == 1) rows.add(Row("info", "Abhi koi file nahi", "Zip, APK, tasveer ya document banega to yahan aayega"))
        rows.add(Row("info", "Tip", "SARA ki banayi file par lamba dabao = Share"))
        return rowsView(rows, compact = true)
    }

    // =====================================================================================
    //  SARA AI UPDATE CENTER (OTA)  -  Updater.kt ka UI
    // =====================================================================================
    private var updBar: BarView? = null
    private var updPct: TextView? = null
    private var updWas = Updater.St.IDLE

    private fun updateChanged() {
        if (isFinishing) return
        if (cur == "update") {
            if (Updater.st == Updater.St.DOWNLOADING && updWas == Updater.St.DOWNLOADING && updBar != null && updPct != null) {
                updBar?.frac = Updater.progress / 100f
                updPct?.text = updProgressText()
            } else { updWas = Updater.st; render(false) }
        } else if (jOn()) jRefresh()
    }

    private fun updProgressText(): String {
        val i = Updater.info
        val tot = if (i != null) i.size else 0L
        return "${Updater.progress}%  \u2022  ${Updater.downloaded / 1048576} / ${tot / 1048576} MB"
    }

    private fun updBtn(label: String, c: Int, click: () -> Unit): View = jt(label, 10f, c, true).apply {
        gravity = Gravity.CENTER; maxLines = 1
        setPadding(jp(8f), jp(8f), jp(8f), jp(8f))
        background = GradientDrawable().apply { setColor((c and 0x00FFFFFF) or 0x26000000); cornerRadius = jp(10f).toFloat(); setStroke(maxOf(1, dp(1)), (c and 0x00FFFFFF) or 0x77000000) }
        isClickable = true; setOnClickListener { click() }
    }

    private fun updateTileSub(): String =
        if (Updater.st == Updater.St.AVAILABLE || Updater.st == Updater.St.READY) "Naya v${Updater.info?.name ?: ""} tayyar!" else "v${appVersion()} \u2022 OTA"

    private fun updatePage(): View {
        val sc = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = lin().apply { setPadding(dp(10), dp(4), dp(10), dp(16)) }
        updBar = null; updPct = null; updWas = Updater.st
        val i = Updater.info
        val st = Updater.st
        val installed = "v${Updater.installedName(this)}  (code ${Updater.installedCode(this)})"

        // --- status card ---
        val card = lin().apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF2A1B6B.toInt(), 0xFF12103A.toInt())).apply {
                cornerRadius = jp(14f).toFloat(); setStroke(maxOf(1, dp(1)), 0x44A78BFA)
            }
            setPadding(jp(12f), jp(10f), jp(12f), jp(10f))
        }
        card.put(jt("SARA AI Update Center", 13f, jWhite, true))
        card.put(jt("Installed: $installed", 9.5f, jMut), t = 2)
        val (headline, hc) = when (st) {
            Updater.St.IDLE -> (if (Updater.linkReady()) "Abhi update check nahi hua" else "Update link set nahi hai") to jMut
            Updater.St.CHECKING -> "Check ho raha hai..." to jCyan
            Updater.St.UP_TO_DATE -> "Aap latest version par hain \u2713" to jGreen
            Updater.St.AVAILABLE -> "Naya version ${i?.name ?: ""} available hai" to 0xFFC4A1FF.toInt()
            Updater.St.DOWNLOADING -> "Download ho raha hai..." to jCyan
            Updater.St.READY -> "Download verify ho gaya (SHA-256 + signature OK). Install dabao" to jGreen
            Updater.St.INSTALLING -> "Android installer ki confirmation ka intezar..." to jAmber
            Updater.St.ERROR -> "Masla aaya" to jRed
        }
        card.put(jt(headline, 11f, hc, true), t = 8)
        if (Updater.isMandatory(this) && (st == Updater.St.AVAILABLE || st == Updater.St.READY || st == Updater.St.ERROR))
            card.put(jt("ZAROORI update: purana version ab support nahi hota", 9f, jRed, true), t = 3)
        if (st == Updater.St.CHECKING) card.put(BarView(this, jViolet).apply { indeterminate = true }, -1, jp(4f), t = 6)
        if (st == Updater.St.DOWNLOADING) {
            val bar = BarView(this, jBlue).apply { frac = Updater.progress / 100f }
            val pct = jt(updProgressText(), 9.5f, jWhite)
            updBar = bar; updPct = pct
            card.put(bar, -1, jp(5f), t = 6)
            card.put(pct, t = 3)
        }
        if (Updater.error.isNotBlank() && (st == Updater.St.ERROR || st == Updater.St.READY))
            card.put(jt(Updater.error, 9.5f, if (st == Updater.St.ERROR) jRed else jAmber), t = 5)
        if (Updater.offline && st == Updater.St.ERROR) card.put(jt("Offline mode: pichla maloom version dikh raha hai", 9f, jMut), t = 2)
        col.put(card, -1, -2, b = 8)

        // --- buttons ---
        val bar = lin(false)
        bar.put(updBtn("Check for Updates", jViolet) { Updater.check(this, true) }, 0, -2, 1f, r = 4)
        if (st == Updater.St.AVAILABLE || (st == Updater.St.ERROR && i != null && Updater.apkFile == null && Updater.lastOp == "download"))
            bar.put(updBtn("Download Update", jBlue) { Updater.download(this) }, 0, -2, 1f, r = 4)
        if (st == Updater.St.READY)
            bar.put(updBtn("Install Update", jGreen) { Updater.install(this) }, 0, -2, 1f, r = 4)
        if (st == Updater.St.ERROR)
            bar.put(updBtn("Retry", jAmber) { Updater.retry(this) }, 0, -2, 1f, r = 4)
        col.put(bar, -1, -2, b = 8)

        // --- details ---
        fun line(k: String, v: String) {
            val r = lin(false).apply { setPadding(0, jp(2f), 0, jp(2f)) }
            r.put(jt(k, 9.5f, jMut), jp(96f), -2)
            r.put(jt(v, 9.5f, jWhite).apply { maxLines = 2 }, 0, -2, 1f)
            col.put(r)
        }
        line("Latest version", if (i != null) "v${i.name}  (code ${i.code})" else "\u2014")
        line("Last check", if (Updater.lastCheck() > 0L) java.text.SimpleDateFormat("dd MMM yyyy, hh:mm a", java.util.Locale.getDefault()).format(java.util.Date(Updater.lastCheck())) else "kabhi nahi")
        if (i != null) {
            line("APK size", "${i.size / 1048576} MB")
            if (i.published.isNotBlank()) line("Published", i.published)
            line("Zaroori", if (Updater.isMandatory(this)) "Haan" else "Nahi (optional)")
            col.put(jt("RELEASE NOTES", 9f, jViolet, true), t = 8, b = 3)
            col.put(jt(i.notes.ifBlank { "Koi notes nahi." }, 9.5f, 0xFFD8D3F2.toInt()).apply {
                background = jPillBg(10f); setPadding(jp(8f), jp(6f), jp(8f), jp(6f)); setTextIsSelectable(true)
            }, -1, -2)
        }

        // --- preferences ---
        col.put(jt("SETTINGS", 9f, jViolet, true), t = 10, b = 3)
        val pref = lin().apply { background = jPillBg(10f); setPadding(jp(8f), jp(4f), jp(8f), jp(4f)) }
        val sw = lin(false).apply { gravity = Gravity.CENTER_VERTICAL }
        sw.put(jt("Automatic update check", 10f, jWhite).apply { maxLines = 1 }, 0, -2, 1f)
        val s = Switch(this).apply { isChecked = Store.b("upd_auto", true); setOnCheckedChangeListener { _, v -> Store.put("upd_auto", v) } }
        sw.put(s, -2, -2)
        pref.put(sw)
        val hrs = Store.s("upd_hours", "12")
        pref.put(jt("Check interval: har $hrs ghante  (tap = badlo)", 9.5f, jMut).apply {
            setPadding(0, jp(6f), 0, jp(4f)); isClickable = true
            setOnClickListener {
                val opts = arrayOf("6", "12", "24", "48")
                AlertDialog.Builder(this@MainActivity).setTitle("Har kitne ghante?")
                    .setItems(arrayOf("6 ghante", "12 ghante", "24 ghante", "48 ghante")) { _, w -> Store.put("upd_hours", opts[w]); render(false) }.show()
            }
        })
        pref.put(jt("Update link: " + (if (Updater.linkReady()) Updater.urlOf().removePrefix("https://") else "set nahi") + "  (tap = badlo)", 9f, jMut).apply {
            setPadding(0, jp(4f), 0, jp(4f)); isClickable = true; maxLines = 2
            setOnClickListener { ask("Update link (https://.../update.json)", Store.s("updateurl")) { Store.put("updateurl", it.trim()); render(false) } }
        })
        col.put(pref, -1, -2)
        col.put(jt("Update asli (in-place) hoti hai: chat, settings, memory sab bachi rehti hai. Android confirmation screen dikhata hai, SARA chup-chaap install nahi karti.", 8.5f, jMut), t = 8)
        sc.addView(col)
        return sc
    }

    private fun LogoBox(): View = ImageView(this).apply {
        setImageResource(R.drawable.sara_logo); scaleType = ImageView.ScaleType.CENTER_CROP
        background = shape(0xFF0A0420.toInt(), 18, Th.ac, 1); outlineProvider = ViewOutlineProvider.BACKGROUND; clipToOutline = true
    }
}
