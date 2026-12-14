package com.sara.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Termux se connection (RUN_COMMAND intent). Sirf padhne wale (read-only) commands seedha chalte hain,
 *  baaki har command user ki manzoori (notification ya Termux screen) ke baad. */
object Termux {
    const val PERM = "com.termux.permission.RUN_COMMAND"
    /** Purani command me grep "# allow-external-apps" (comment wali line) ko bhi "mil gaya" samajh leti thi, isliye setting kabhi lagti nahi thi. Ab comment/false wali lines hata kar sahi line likhti hai. */
    const val SETUP_CMD = "mkdir -p ~/.termux && touch ~/.termux/termux.properties && sed -i '/allow-external-apps/d' ~/.termux/termux.properties && echo 'allow-external-apps=true' >> ~/.termux/termux.properties && termux-reload-settings && echo SARA_SETUP_OK"
    const val SETUP_HELP = "Termux mein allow-external-apps band hai. Maine theek karne wali command copy kar di hai: Termux kholo, lamba dabao > Paste, Enter dabao, phir Termux ko recents se hata kar dobara kholo."

    class Pending(val id: Int, val cmd: String, val time: Long)
    class Log(val time: Long, val cmd: String, val out: String)

    val pending = java.util.LinkedHashMap<Int, Pending>()
    val log = ArrayList<Log>()
    private val results = ConcurrentHashMap<Int, Pair<CountDownLatch, Array<String>>>()
    private var nid = 8000

    private val safe = listOf("python --version", "python3 --version", "pip --version", "node --version", "java -version", "git --version",
        "pwd", "ls", "date", "whoami", "uname", "df", "free", "uptime", "echo", "cat", "head", "tail", "wc", "which", "id", "env",
        "pkg list-installed", "git status", "git log", "git branch", "termux-info")
    private val bad = listOf(";", "&&", "||", "|", ">", "<", "`", "$(", "\n", "rm ", "mv ", "dd ", "chmod", "chown", "sudo", "su ", "curl", "wget", "pip install", "pkg install", "apt")

    fun installed(ctx: Context): Boolean = try { ctx.packageManager.getPackageInfo("com.termux", 0); true } catch (e: Exception) { false }
    fun permitted(ctx: Context): Boolean = ctx.checkSelfPermission(PERM) == PackageManager.PERMISSION_GRANTED

    private fun readOnly(cmd: String): Boolean {
        val c = cmd.trim()
        if (bad.any { c.contains(it) }) return false
        return safe.any { c == it || c.startsWith("$it ") }
    }

    private fun addLog(cmd: String, out: String) {
        synchronized(log) { log.add(0, Log(System.currentTimeMillis(), cmd, out)); while (log.size > 30) log.removeAt(log.size - 1) }
        Memory.journal("termux", "$cmd -> ${out.take(120)}")
    }

    /** Tool se: read-only ho to seedha chalao, warna manzoori maango. */
    fun request(ctx: Context, cmd: String): String {
        val c = cmd.trim()
        if (c.isEmpty()) return "command khali hai"
        if (!Store.b("termuxon", true)) return "Termux connection band hai (Settings > Phone & Messaging > Termux)."
        if (!installed(ctx)) return "Termux install nahi hai."
        if (!permitted(ctx)) return "Termux permission nahi hai. Termux screen mein 'Permission do' dabao."
        val mode = Store.s("termuxmode", "Auto")
        if (readOnly(c) || mode == "Sab" || (mode == "Auto" && !dangerous(c))) return runSmart(ctx, c)
        // wahi command pehle se manzoori ke intezaar mein hai: dobara notification nahi
        synchronized(pending) {
            val dup = pending.values.firstOrNull { it.cmd == c && System.currentTimeMillis() - it.time < 10 * 60_000L }
            if (dup != null) return "Ye command pehle se manzoori ke intezaar mein hai. User ko batao ke notification mein Allow dabaye; dobara mat bulao."
        }
        val id = synchronized(pending) {
            val i = nid++
            pending[i] = Pending(i, c, System.currentTimeMillis())
            while (pending.size > 10) pending.remove(pending.keys.first())
            i
        }
        askNotification(ctx, id, c)
        Brain.logd("termux approval: $c")
        return "Ye command khatarnak ho sakti hai (system/saari files par asar), isliye manzoori chahiye: '$c'. Notification mein Allow dabao (ya Settings > Termux). User ko batao."
    }

    /** Sirf wo commands jin se phone/Termux ka nuksan ho sakta hai: inhi par manzoori maangi jati hai (mode Auto). */
    private val dangerRe = Regex("(^|[\\s;&|(])(sudo|su|reboot|shutdown|mkfs\\S*|killall)(\\s|$)|dd\\s+if=|rm\\s+(-\\w+\\s+)*(/|~/?|\\\$HOME/?|\\*|/\\*|~/\\*|/sdcard\\S*|/storage\\S*)(\\s|$|;|&)|(curl|wget)[^|;]*\\|\\s*(ba)?sh|>\\s*/dev/(sd|block|mem)|pkg\\s+uninstall|chmod\\s+-R\\s+\\S+\\s+(/|~)(\\s|$)|:\\(\\)\\s*\\{")
    fun dangerous(cmd: String): Boolean = dangerRe.containsMatchIn(cmd)

    /** Lambi commands (install/build/download) Termux terminal mein, baaki background mein taaki asli natija mile. */
    private fun runSmart(ctx: Context, c: String): String {
        val long = Regex("pkg\\s+(install|upgrade|update)|apt(-get)?\\s+|pip\\s+install|npm\\s+(install|i)\\b|gradle|git\\s+clone|wget\\s|curl\\s|termux-setup-storage|bash\\s+\\S*(build|setup)").containsMatchIn(c)
        return run(ctx, c, long && Store.b("termuxshow", true))
    }

    private fun askNotification(ctx: Context, id: Int, cmd: String) {
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("sara_termux", "SARA Termux manzoori", NotificationManager.IMPORTANCE_HIGH))
            fun pi(act: String, code: Int): PendingIntent = PendingIntent.getBroadcast(ctx, id * 2 + code,
                Intent(ctx, TermuxReceiver::class.java).setAction(act).putExtra("id", id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val ic = Icon.createWithResource(ctx, android.R.drawable.ic_media_play)
            val n = Notification.Builder(ctx, "sara_termux").setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("SARA Termux command chalaye?").setContentText(cmd.take(80))
                .setStyle(Notification.BigTextStyle().bigText(cmd.take(400)))
                .addAction(Notification.Action.Builder(ic, "Allow", pi("sara.termux.allow", 0)).build())
                .addAction(Notification.Action.Builder(ic, "Deny", pi("sara.termux.deny", 1)).build())
                .setAutoCancel(true).build()
            nm.notify(id, n)
        } catch (e: Exception) { }
    }

    fun approve(ctx: Context, id: Int, allow: Boolean) {
        val p = synchronized(pending) { pending.remove(id) } ?: return
        try { ctx.getSystemService(NotificationManager::class.java).cancel(id) } catch (e: Exception) { }
        if (!allow) { addLog(p.cmd, "(user ne mana kiya)"); return }
        Thread {
            val out = if (dangerous(p.cmd)) run(ctx, p.cmd, false) else runSmart(ctx, p.cmd)
            Brain.incoming("[Termux result] command '${p.cmd.take(80)}': ${out.take(500)}")
        }.start()
    }

    /** Badi file Termux mein likhna (60 KB ke tukdon mein, kyunki ek command 128 KB se bari nahi ho sakti). "" = theek, warna error. */
    fun putFile(ctx: Context, path: String, data: ByteArray): String {
        val b64 = android.util.Base64.encodeToString(data, android.util.Base64.NO_WRAP)
        val dir = path.substringBeforeLast('/')
        val tmp = "$path.b64"
        fun bad(r: String) = r.startsWith("Termux mein allow") || r.startsWith("Termux ko") || r.startsWith("Natija nahi") || r.contains("error:") || r.startsWith("stderr")
        var r = run(ctx, "mkdir -p \"$dir\" && : > \"$tmp\"")
        if (bad(r)) return r
        var i = 0
        while (i < b64.length) {
            r = run(ctx, "echo '" + b64.substring(i, minOf(i + 60000, b64.length)) + "' >> \"$tmp\"")
            if (bad(r)) return r
            i += 60000
        }
        r = run(ctx, "base64 -d \"$tmp\" > \"$path\" && rm -f \"$tmp\" && echo SARA_OK")
        return if (r.contains("SARA_OK")) "" else r
    }

    /** Command Termux ke dikhne wale terminal session mein (user wahan output dekh sakta hai). */
    private fun runVisible(ctx: Context, cmd: String): String {
        try {
            val i = Intent("com.termux.RUN_COMMAND")
            i.component = ComponentName("com.termux", "com.termux.app.RunCommandService")
            i.putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
            i.putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", "$cmd; echo; echo '--- SARA: command poori hui ---'"))
            i.putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home")
            i.putExtra("com.termux.RUN_COMMAND_BACKGROUND", false)
            i.putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
            i.putExtra("com.termux.RUN_COMMAND_COMMAND_LABEL", "SARA")
            try { ctx.startForegroundService(i) } catch (e: Exception) { ctx.startService(i) }
        } catch (e: Exception) {
            val m = "Termux ko command nahi bhej saki: ${e.message}"
            addLog(cmd, m)
            return m
        }
        addLog(cmd, "(Termux ke terminal session mein chalayi gayi)")
        return "Command Termux ke terminal session mein chala di gayi hai; Termux kholo to wahan output dikhega. Natija jaanna ho to alag se ls ya cat chalao."
    }

    /** Command chalao aur 25 second tak natija ka intezaar. Worker thread par hi bulao. */
    fun run(ctx: Context, cmd: String, show: Boolean = false): String {
        if (show) return runVisible(ctx, cmd)
        val id = synchronized(this) { nid++ }
        val latch = CountDownLatch(1)
        val box = arrayOf("")
        results[id] = Pair(latch, box)
        try {
            val back = PendingIntent.getBroadcast(ctx, id, Intent(ctx, TermuxReceiver::class.java).setAction("sara.termux.result").putExtra("rid", id),
                PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0))
            val i = Intent("com.termux.RUN_COMMAND")
            i.component = ComponentName("com.termux", "com.termux.app.RunCommandService")
            i.putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
            i.putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", cmd))
            i.putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home")
            i.putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
            i.putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", back)
            try { ctx.startForegroundService(i) } catch (e: Exception) { ctx.startService(i) }
        } catch (e: Exception) {
            results.remove(id)
            val m = "Termux ko command nahi bhej saki: ${e.message}. Termux mein allow-external-apps=true set karo aur permission do."
            if ((e.message ?: "").contains("allow-external-apps")) { return SETUP_HELP }
            addLog(cmd, m)
            return m
        }
        val got = latch.await(25, TimeUnit.SECONDS)
        results.remove(id)
        var out = if (got) box[0].ifBlank { "(koi output nahi)" } else "Natija nahi aaya (25 sec). Termux mein allow-external-apps=true check karo."
        if (out.contains("allow-external-apps")) {
            try { (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("sara", SETUP_CMD)) } catch (_: Exception) { }
            out = SETUP_HELP
        }
        addLog(cmd, out)
        return out
    }

    fun onResult(i: Intent) {
        val rid = i.getIntExtra("rid", -1)
        val entry = results[rid] ?: return
        val r = i.getBundleExtra("result")
        val sb = StringBuilder()
        if (r != null) {
            val so = r.getString("stdout") ?: ""
            val se = r.getString("stderr") ?: ""
            val ec = r.getInt("exitCode", 0)
            val err = r.getString("errmsg") ?: ""
            if (so.isNotBlank()) sb.append(so.trim())
            if (se.isNotBlank()) { if (sb.isNotEmpty()) sb.append('\n'); sb.append("stderr: ").append(se.trim()) }
            if (err.isNotBlank()) { if (sb.isNotEmpty()) sb.append('\n'); sb.append("error: ").append(err.trim()) }
            if (ec != 0) sb.append("\n(exit code $ec)")
        }
        entry.second[0] = sb.toString().take(3000)
        entry.first.countDown()
    }
}

class TermuxReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Store.init(c)
        when (i.action) {
            "sara.termux.result" -> Termux.onResult(i)
            "sara.termux.allow" -> Termux.approve(c.applicationContext, i.getIntExtra("id", -1), true)
            "sara.termux.deny" -> Termux.approve(c.applicationContext, i.getIntExtra("id", -1), false)
        }
    }
}
