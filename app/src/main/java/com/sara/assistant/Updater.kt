package com.sara.assistant

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * SARA AI OTA updater.
 *  update.json (HTTPS)  ->  check  ->  download (resume + progress)  ->  verify (size, SHA-256, package, version, signing cert)
 *  ->  PackageInstaller session  ->  Android confirmation screen  ->  real in-place update (data is kept).
 * DEFAULT_URL points to the public GitHub release repository (change it in Update Center if the repo ever moves).
 */
object UpdateConfig {
    const val DEFAULT_URL = "https://github.com/funnychannel1888-cpu/sara-ai-app/releases/latest/download/update.json"
    const val RESULT_ACTION = "com.sara.assistant.UPDATE_RESULT"
}

class UpdateError(msg: String) : Exception(msg)

data class UpdateInfo(
    val appId: String, val code: Int, val name: String, val apkUrl: String, val size: Long, val sha256: String,
    val notes: String, val mandatory: Boolean, val minCode: Int, val published: String, val signer: String)

object Updater {
    enum class St { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, READY, INSTALLING, ERROR }

    @Volatile var st = St.IDLE
    @Volatile var info: UpdateInfo? = null
    @Volatile var progress = 0
    @Volatile var downloaded = 0L
    @Volatile var error = ""
    @Volatile var offline = false
    @Volatile var lastOp = "check"
    @Volatile var apkFile: File? = null
    var onChange: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var busy = false
    private var lastAttempt = 0L

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS)
            .followRedirects(true).followSslRedirects(true).build()
    }

    private fun changed() { main.post { try { onChange?.invoke() } catch (_: Throwable) { } } }

    fun urlOf(): String = Store.s("updateurl").ifBlank { UpdateConfig.DEFAULT_URL }
    fun linkReady(): Boolean = urlOf().startsWith("https://")
    fun lastCheck(): Long = Store.s("upd_last", "0").toLongOrNull() ?: 0L

    @Suppress("DEPRECATION")
    fun installedCode(ctx: Context): Int {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode.toInt() else pi.versionCode
    }

    fun installedName(ctx: Context): String = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" } catch (_: Exception) { "" }

    private fun dir(ctx: Context): File = File(ctx.filesDir, "updates").apply { mkdirs() }

    // ------------------------------------------------------------------ check
    /** manual=false: sirf tab jab pichle check ko "upd_hours" ghante guzar chuke hon. manual=true: foran (3 sec debounce). */
    fun check(ctx: Context, manual: Boolean) {
        val app = ctx.applicationContext
        if (busy) return
        val now = System.currentTimeMillis()
        if (!manual) {
            val every = (Store.s("upd_hours", "12").toLongOrNull() ?: 12L) * 3_600_000L
            if (now - lastCheck() < every) return
            if (!linkReady()) return
        } else if (now - lastAttempt < 3000L) return
        lastAttempt = now
        busy = true; lastOp = "check"; st = St.CHECKING; error = ""; offline = false; changed()
        Thread {
            try { doCheck(app) } catch (e: Throwable) { fail(e) } finally { busy = false }
        }.start()
    }

    private fun doCheck(ctx: Context) {
        if (!linkReady()) throw UpdateError("Update link set nahi hai. Update Center mein link daalo (README dekho).")
        val url = urlOf()
        if (!url.startsWith("https://")) throw UpdateError("Update link HTTPS hona chahiye")
        val req = Request.Builder().url(url).header("Cache-Control", "no-cache").build()
        val body = http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw UpdateError("Update server ne error diya (HTTP ${r.code})")
            val b = r.body?.string() ?: ""
            if (b.isBlank() || b.length > 200_000) throw UpdateError("Update metadata khali ya bahut bada hai")
            b
        }
        val i = parse(ctx, body)
        Store.put("upd_last", System.currentTimeMillis().toString())
        info = i
        cleanup(ctx)
        val installed = installedCode(ctx)
        if (i.code > installed) {
            val f = File(dir(ctx), "update-${i.code}.apk")
            if (f.exists() && verify(ctx, f, i) == null) { apkFile = f; st = St.READY } else { apkFile = null; st = St.AVAILABLE }
        } else {
            st = St.UP_TO_DATE
        }
        changed()
    }

    private fun parse(ctx: Context, body: String): UpdateInfo {
        try {
            val j = JSONObject(body)
            val appId = j.getString("applicationId")
            if (appId != ctx.packageName) throw UpdateError("Ye update kisi aur app ($appId) ka hai")
            val code = j.getInt("versionCode")
            val name = j.getString("versionName")
            val apk = j.getString("apkUrl")
            val size = j.getLong("apkSize")
            val sha = j.getString("sha256").trim().lowercase()
            if (code <= 0 || name.isBlank()) throw UpdateError("Update metadata mein version galat hai")
            if (!apk.startsWith("https://")) throw UpdateError("APK ka link HTTPS nahi hai, isliye rok diya")
            if (size <= 0L) throw UpdateError("APK size galat hai")
            if (!Regex("[0-9a-f]{64}").matches(sha)) throw UpdateError("SHA-256 galat hai")
            return UpdateInfo(appId, code, name, apk, size, sha, j.optString("releaseNotes"), j.optBoolean("mandatory", false),
                j.optInt("minSupportedVersionCode", 0), j.optString("publishedAt"), j.optString("signerSha256").lowercase())
        } catch (e: JSONException) {
            throw UpdateError("Update ki metadata kharab hai (JSON galat)")
        }
    }

    fun isMandatory(ctx: Context): Boolean {
        val i = info ?: return false
        return i.code > installedCode(ctx) && (i.mandatory || installedCode(ctx) < i.minCode)
    }

    // --------------------------------------------------------------- download
    fun download(ctx: Context) {
        val app = ctx.applicationContext
        val i = info ?: return
        if (busy) return
        busy = true; lastOp = "download"; st = St.DOWNLOADING; error = ""; offline = false; progress = 0; downloaded = 0L; changed()
        Thread {
            try { doDownload(app, i) } catch (e: Throwable) { fail(e) } finally { busy = false }
        }.start()
    }

    private fun doDownload(ctx: Context, i: UpdateInfo) {
        val d = dir(ctx)
        val fin = File(d, "update-${i.code}.apk")
        val part = File(d, "update-${i.code}.apk.part")
        cleanup(ctx)
        if (fin.exists()) {
            if (verify(ctx, fin, i) == null) { apkFile = fin; st = St.READY; progress = 100; changed(); return }
            fin.delete()
        }
        if (d.usableSpace < i.size + 20_000_000L) throw UpdateError("Phone mein jagah kam hai. Kuch space khali karo.")
        var have = if (part.exists()) part.length() else 0L
        if (have > i.size) { part.delete(); have = 0L }
        val rb = Request.Builder().url(i.apkUrl)
        if (have > 0L) rb.header("Range", "bytes=$have-")
        http.newCall(rb.build()).execute().use { r ->
            if (r.code == 416) { part.delete(); throw UpdateError("Adhura file kharab thi, hata di. Retry dabao.") }
            if (!r.isSuccessful) throw UpdateError("APK server error (HTTP ${r.code})")
            val append = r.code == 206 && have > 0L
            if (!append) have = 0L
            val rbody = r.body ?: throw UpdateError("Server se khali jawab aaya")
            var total = have
            FileOutputStream(part, append).use { out ->
                val buf = ByteArray(64 * 1024)
                rbody.byteStream().use { ins ->
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        total += n
                        downloaded = total
                        val p = (total * 100 / i.size).toInt().coerceIn(0, 100)
                        if (p != progress) { progress = p; changed() }
                    }
                }
            }
        }
        if (part.length() != i.size) {
            if (part.length() > i.size) part.delete()
            throw UpdateError("Download adhura raha (${part.length() / 1024}/${i.size / 1024} KB). Retry dabao, wahin se shuru hoga.")
        }
        if (!part.renameTo(fin)) throw UpdateError("File save nahi ho saki")
        val bad = verify(ctx, fin, i)
        if (bad != null) { fin.delete(); throw UpdateError(bad) }
        apkFile = fin; progress = 100; st = St.READY; changed()
    }

    // ----------------------------------------------------------------- verify
    private fun sha256Hex(b: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun fileSha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(f).use { ins -> val buf = ByteArray(64 * 1024); while (true) { val n = ins.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    @Suppress("DEPRECATION")
    private fun certs(pi: PackageInfo?): Set<String> {
        if (pi == null) return emptySet()
        val out = HashSet<String>()
        if (Build.VERSION.SDK_INT >= 28) {
            val si = pi.signingInfo
            if (si != null) {
                si.apkContentsSigners?.forEach { out.add(sha256Hex(it.toByteArray())) }
                si.signingCertificateHistory?.forEach { out.add(sha256Hex(it.toByteArray())) }
            }
        }
        pi.signatures?.forEach { out.add(sha256Hex(it.toByteArray())) }
        return out
    }

    /** null = sab theek. Warna insani zabaan mein wajah. */
    @Suppress("DEPRECATION")
    fun verify(ctx: Context, f: File, i: UpdateInfo): String? {
        if (!f.exists()) return "APK file nahi mili"
        if (f.length() != i.size) return "APK ka size match nahi karta"
        if (fileSha256(f) != i.sha256) return "SHA-256 match nahi hua: file kharab ya badli hui hai. Install nahi karungi."
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val pm = ctx.packageManager
        val arch = pm.getPackageArchiveInfo(f.absolutePath, flags) ?: return "APK padhi nahi ja saki (kharab file)"
        if (arch.packageName != ctx.packageName) return "APK ka package name galat hai (${arch.packageName})"
        val archCode = if (Build.VERSION.SDK_INT >= 28) arch.longVersionCode.toInt() else arch.versionCode
        if (archCode != i.code) return "APK ka versionCode metadata se match nahi karta"
        if (archCode <= installedCode(ctx)) return "Ye version pehle se install hai ya purana hai"
        val mine = certs(pm.getPackageInfo(ctx.packageName, flags))
        val theirs = certs(arch)
        if (mine.isNotEmpty() && theirs.isNotEmpty()) {
            if (mine.intersect(theirs).isEmpty())
                return "APK ki signing key purani app se alag hai (app ${mine.first().take(8)} / apk ${theirs.first().take(8)}). Install roka gaya."
        } else if (mine.isNotEmpty() && i.signer.length == 64) {
            // is phone par APK ka certificate padha nahi ja saka: manifest mein likhi key se milao.
            if (!mine.contains(i.signer))
                return "Update ki signing key purani app se alag hai (app ${mine.first().take(8)} / update ${i.signer.take(8)}). Install roka gaya."
        }
        // Agar dono tareeqe na milen to bhi Android installer khud signature check karta hai: galat key par install hi nahi hone deta (data safe).
        return null
    }

    // ---------------------------------------------------------------- install
    fun canInstall(ctx: Context): Boolean = Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val f = apkFile ?: return
        val i = info ?: return
        lastOp = "install"
        val bad = verify(app, f, i)
        if (bad != null) { f.delete(); apkFile = null; st = St.ERROR; error = bad; changed(); return }
        if (!canInstall(app)) {
            error = "Pehle \"SARA ko apps install karne ki ijazat\" do, phir wapas aa kar Install dabao."
            st = St.READY; changed()
            try { ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + app.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { }
            return
        }
        error = ""; st = St.INSTALLING; changed()
        Thread {
            try { sessionInstall(app, f) } catch (e: Throwable) {
                try { fallbackInstall(app, f) } catch (e2: Throwable) { fail(UpdateError("Install shuru nahi ho saka: " + (e.message ?: e2.message))) }
            }
        }.start()
    }

    private fun sessionInstall(ctx: Context, f: File) {
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(ctx.packageName)
        val id = pi.createSession(params)
        val s = pi.openSession(id)
        try {
            FileInputStream(f).use { ins ->
                s.openWrite("sara_update.apk", 0L, f.length()).use { out -> ins.copyTo(out); s.fsync(out) }
            }
            val intent = Intent(ctx, UpdateInstallReceiver::class.java).setAction(UpdateConfig.RESULT_ACTION)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pend = PendingIntent.getBroadcast(ctx, id, intent, flags)
            s.commit(pend.intentSender)
        } catch (e: Throwable) {
            try { s.abandon() } catch (_: Throwable) { }
            throw e
        } finally {
            try { s.close() } catch (_: Throwable) { }
        }
    }

    /** Agar PackageInstaller session na chale to FileProvider + system installer. */
    private fun fallbackInstall(ctx: Context, f: File) {
        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".updates", f)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun installResult(ok: Boolean, msg: String) {
        if (ok) { st = St.IDLE; error = "" } else { st = St.READY; error = msg }
        busy = false
        changed()
    }

    // ---------------------------------------------------------------- helpers
    fun retry(ctx: Context) {
        when (lastOp) {
            "download" -> download(ctx)
            "install" -> if (apkFile != null) install(ctx) else download(ctx)
            else -> check(ctx, true)
        }
    }

    /** Purani / adhuri / ghair zaroori files hata do (jo installed version se purani hon). */
    fun cleanup(ctx: Context) {
        try {
            val installed = installedCode(ctx)
            dir(ctx).listFiles()?.forEach { f ->
                val code = Regex("update-(\\d+)\\.apk(\\.part)?").matchEntire(f.name)?.groupValues?.get(1)?.toIntOrNull()
                if (code == null || code <= installed) f.delete()
            }
        } catch (_: Throwable) { }
    }

    private fun fail(e: Throwable) {
        offline = e is UnknownHostException || e is ConnectException || e is SocketTimeoutException
        error = when {
            e is UpdateError -> e.message ?: "Update error"
            e is JSONException -> "Update ki metadata kharab hai"
            offline -> "Internet nahi hai ya server nahi mila. Net chalu karke Retry dabao."
            e is IOException && lastOp == "download" -> "Download beech mein ruk gaya. Retry dabao, wahin se shuru hoga."
            e is IOException -> "Network error: " + (e.message ?: "")
            else -> e.message ?: e.javaClass.simpleName
        }
        st = St.ERROR
        changed()
    }
}

class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)
        val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val c: Intent? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                if (c == null) Updater.installResult(false, "Installer ne confirmation screen nahi di")
                else try { c.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); ctx.startActivity(c) } catch (e: Exception) { Updater.installResult(false, "Confirmation screen nahi khul saki: " + (e.message ?: "")) }
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.installResult(true, "")
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updater.installResult(false, "Install cancel ho gaya. Jab chaho dobara Install dabao.")
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                Updater.installResult(false, "Install nahi hua: signing key ya version match nahi karta. $msg")
            PackageInstaller.STATUS_FAILURE_STORAGE -> Updater.installResult(false, "Install nahi hua: jagah kam hai. $msg")
            else -> Updater.installResult(false, "Install fail ($status) $msg")
        }
    }
}
