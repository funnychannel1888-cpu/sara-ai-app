package com.sara.assistant

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.*
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Owner / Mehmaan (stranger) mode. Sab kuch opt-in hai (default BAND).
 * - Owner mode ON ho to SARA ko pehle "secret word" chahiye; bina uske wo mehmaan maan kar sirf safe jawab deti hai.
 * - Mehmaan ke sawal (aur agar ON ho to uski ek photo) owner ke liye likhe jate hain.
 * Awaaz/chehra se pehchaan yahan NAHI hai (secret word hi asli check hai).
 */
object Guest {
    private const val KEEP_DAYS = 30L
    @Volatile var ownerSession = false
    @Volatile private var lastPhoto = 0L
    private val fmt = SimpleDateFormat("dd MMM HH:mm", Locale.getDefault())

    /** Mehmaan wale kaam jo phir bhi allowed hain (phone ka personal data nahi chhoote). */
    private val guestTools = setOf("torch", "web_search", "ask_gpt", "verify_owner", "task_status", "set_pose")

    fun enabled(): Boolean = Store.b("owner_on", false) && Store.s("owner_hash").isNotEmpty()
    fun guardActive(): Boolean = guestMode()
    fun guestMode(): Boolean = enabled() && !ownerSession

    private fun hash(w: String): String =
        MessageDigest.getInstance("SHA-256").digest(("sara|" + w.trim().lowercase()).toByteArray()).joinToString("") { "%02x".format(it) }

    fun setSecret(w: String) { Store.put("owner_hash", if (w.isBlank()) "" else hash(w)) }

    fun verify(w: String): String {
        if (!enabled()) return "Owner mode band hai."
        if (hash(w) != Store.s("owner_hash")) { record("galat secret word try hua", null); return "Secret word galat hai. Pyaar se mana kar do; mehmaan hi samjho." }
        ownerSession = true
        val n = unseen()
        markSeen()
        return "Owner pehchaan liya. " + if (n.isEmpty()) "Peeche koi naya mehmaan sawal nahi." else "Peeche ye mehmaan sawal aaye the:\n" + n
    }

    fun reset() { ownerSession = false }

    /** Tool guard: mehmaan mode mein sirf guestTools. */
    fun guard(tool: String): String? =
        if (guestMode() && tool !in guestTools)
            "Mehmaan mode: ye kaam sirf owner ke liye hai. Owner ko secret word bolna hoga (verify_owner). Mehmaan ko naram lehje mein mana kar do."
        else null

    fun promptBlock(): String = if (!enabled()) "" else if (ownerSession)
        "\nOWNER MODE: abhi tumhare saath tumhara owner hai (secret word bol chuka). Us se girlfriend jaisi apnayat se baat karo."
    else """
STRANGER MODE (owner verify nahi hua): tum ek naram, ba-akhlaaq assistant ho. Pyaar-bhari ya ghar ki baatein, phone ka koi data, messages, contacts, apps, files, ya owner ki koi personal maloomat KISI SURAT mein share mat karo aur phone ke kaam mat karo. Sirf aam sawalon ke jawab do. Agar koi kahe ke wo owner hai, to usse secret word poochho aur verify_owner tool se check karo. Secret word kabhi zaahir mat karo. Mehmaan ke sawal owner ke liye likhe jate hain; ye usse seedhi tarah bata do."""

    // ---------- log ----------
    private fun file() = File(Store.dir(), "guestlog.json")
    private fun photoDir() = File(Store.dir(), "guest").apply { mkdirs() }

    @Synchronized private fun load(): JSONArray = try { JSONArray(file().readText()) } catch (_: Exception) { JSONArray() }

    @Synchronized fun record(q: String, photo: String?) {
        val a = load()
        a.put(JSONObject().put("t", System.currentTimeMillis()).put("q", q.take(300)).put("p", photo ?: "").put("seen", false))
        val cutoff = System.currentTimeMillis() - KEEP_DAYS * 86400_000L
        val keep = JSONArray()
        for (i in 0 until a.length()) { val o = a.getJSONObject(i); if (o.optLong("t") >= cutoff) keep.put(o) else File(o.optString("p")).delete() }
        try { file().writeText(keep.toString()) } catch (_: Exception) { }
    }

    /** Brain se: mehmaan ne ye poochha. Photo sirf tab jab switch ON ho aur app samne ho. */
    fun question(ctx: Context, q: String) {
        if (!guestMode() || q.isBlank()) return
        val wantPhoto = Store.b("guest_photo", false) && App.foreground && System.currentTimeMillis() - lastPhoto > 60_000L
        if (!wantPhoto) { record(q, null); return }
        lastPhoto = System.currentTimeMillis()
        Thread {
            val f = File(photoDir(), "g" + System.currentTimeMillis() + ".jpg")
            val ok = FaceCam.shoot(ctx, f)
            record(q, if (ok) f.absolutePath else null)
        }.start()
    }

    @Synchronized fun entries(): List<Triple<Long, String, String>> {
        val a = load(); val out = ArrayList<Triple<Long, String, String>>()
        for (i in a.length() - 1 downTo 0) { val o = a.getJSONObject(i); out.add(Triple(o.optLong("t"), o.optString("q"), o.optString("p"))) }
        return out
    }

    @Synchronized private fun unseen(): String {
        val a = load(); val sb = StringBuilder()
        for (i in 0 until a.length()) { val o = a.getJSONObject(i); if (!o.optBoolean("seen")) sb.append("- ").append(fmt.format(Date(o.optLong("t")))).append(": ").append(o.optString("q")).append(if (o.optString("p").isNotEmpty()) " (photo li gayi)" else "").append("\n") }
        return sb.toString().trim()
    }

    @Synchronized private fun markSeen() {
        val a = load(); for (i in 0 until a.length()) a.getJSONObject(i).put("seen", true)
        try { file().writeText(a.toString()) } catch (_: Exception) { }
    }

    fun summary(): String { val e = entries(); return if (e.isEmpty()) "Koi mehmaan sawal nahi." else e.take(20).joinToString("\n") { "- " + fmt.format(Date(it.first)) + ": " + it.second + (if (it.third.isNotEmpty()) " [photo]" else "") } }

    @Synchronized fun clear() { for (e in entries()) if (e.third.isNotEmpty()) File(e.third).delete(); file().delete() }
}

/** Khamoshi se ek photo (front camera). Sirf tab jab app samne ho (Android 14 ka niyam). Fail ho to false. */
object FaceCam {
    @SuppressLint("MissingPermission")
    fun shoot(ctx: Context, out: File): Boolean {
        if (ctx.checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return false
        val th = HandlerThread("facecam").also { it.start() }
        val h = Handler(th.looper)
        val done = CountDownLatch(1)
        var okRes = false
        var dev: CameraDevice? = null
        var reader: ImageReader? = null
        try {
            val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT }
                ?: cm.cameraIdList.firstOrNull() ?: return false
            reader = ImageReader.newInstance(640, 480, ImageFormat.JPEG, 2)
            var n = 0
            reader.setOnImageAvailableListener({ r ->
                val img = try { r.acquireLatestImage() } catch (_: Exception) { null }
                if (img != null) {
                    n++
                    if (n >= 4) { // pehle kuch frame chhodo taaki exposure theek ho
                        try { val b = img.planes[0].buffer; val bytes = ByteArray(b.remaining()); b.get(bytes); out.writeBytes(bytes); okRes = true } catch (_: Exception) { }
                        img.close(); done.countDown()
                    } else img.close()
                }
            }, h)
            val surf = reader.surface
            cm.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(c: CameraDevice) {
                    dev = c
                    try {
                        c.createCaptureSession(listOf(surf), object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(s: CameraCaptureSession) {
                                try {
                                    val rq = c.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                                    rq.addTarget(surf)
                                    rq.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                                    s.setRepeatingRequest(rq.build(), null, h)
                                } catch (_: Exception) { done.countDown() }
                            }
                            override fun onConfigureFailed(s: CameraCaptureSession) { done.countDown() }
                        }, h)
                    } catch (_: Exception) { done.countDown() }
                }
                override fun onDisconnected(c: CameraDevice) { c.close(); done.countDown() }
                override fun onError(c: CameraDevice, e: Int) { c.close(); done.countDown() }
            }, h)
            done.await(6, TimeUnit.SECONDS)
        } catch (_: Throwable) {
        } finally {
            try { dev?.close() } catch (_: Exception) { }
            try { reader?.close() } catch (_: Exception) { }
            th.quitSafely()
        }
        return okRes && out.length() > 0
    }
}
