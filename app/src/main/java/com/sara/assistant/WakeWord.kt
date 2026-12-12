package com.sara.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * "Hey Sara" wake word.
 * SaraService (foreground, microphone) ke andar Android ka SpeechRecognizer lagatar sunta rehta hai.
 * Jaise hi "hey sara" (ya sirf "sara ...") suna, mic recognizer se le kar Gemini Live session ko diya jata hai.
 * Session khatam (ya 45 sec khamoshi) hone par dobara sunna shuru. Audio sirf phone ki speech service tak jata hai,
 * wake word ke liye Gemini ko kuch nahi bheja jata.
 */
object WakeWord {
    private val main = Handler(Looper.getMainLooper())
    private var ctx: Context? = null
    private var sr: SpeechRecognizer? = null
    private var wl: PowerManager.WakeLock? = null
    @Volatile private var armed = false
    @Volatile private var paused = false
    @Volatile var listening = false
    private var firing = false
    private var fails = 0
    private var fireRunnable: Runnable? = null
    private var lastRest = ""
    private var lastBegin = 0L

    private val subs = setOf("sara", "sarah", "saara", "sarra", "sera", "sarha", "saraa", "सारा", "सारह", "سارہ", "سارا", "سارة", "ساره")
    private val pre = setOf("hey", "hay", "hi", "hello", "helo", "hallo", "ok", "okay", "oye", "oi", "aye", "ae", "arey", "are", "yo", "dear",
        "ہے", "ہائے", "ہیلو", "ہی", "اے", "ارے", "اوئے", "اوکے", "हे", "हाय", "हेलो", "ऐ", "अरे", "ओए")

    fun enabled(): Boolean = Store.b("wake", false)

    // ---------------- switch (Settings) ----------------
    /** null = theek, warna wajah */
    fun setEnabled(c: Context, on: Boolean): String? {
        if (on) {
            if (c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                Store.put("wake", false); return "Pehle Mic permission do (Settings > Permissions)"
            }
            if (!SpeechRecognizer.isRecognitionAvailable(c)) {
                Store.put("wake", false); return "Is phone mein speech recognition nahi hai (Google app install/update karo)"
            }
            Store.put("wake", true)
            ensureService(c)
        } else {
            Store.put("wake", false)
            disarm()
            if (!Brain.active) { try { c.stopService(Intent(c, SaraService::class.java)) } catch (_: Exception) { } }
        }
        return null
    }

    fun ensureService(c: Context) {
        if (!enabled()) return
        try { c.startForegroundService(Intent(c, SaraService::class.java).putExtra("wake", true)) }
        catch (e: Exception) { Brain.logd("wake service nahi chali: ${e.message}") }
    }

    // ---------------- service hooks ----------------
    fun arm(c: Context) {
        ctx = c.applicationContext
        armed = true
        fails = 0
        paused = Brain.active
        hold()
        if (!paused) main.postDelayed({ begin() }, 700L)
        Brain.logd("wake: chalu")
    }

    fun disarm() {
        armed = false
        main.post { cancelFire(); destroy() }
        try { wl?.let { if (it.isHeld) it.release() } } catch (_: Exception) { }
        wl = null
    }

    /** Voice session shuru: mic Gemini ko do */
    fun pause() {
        paused = true
        main.post { cancelFire(); destroy() }
    }

    /** Voice session khatam: dobara "hey sara" suno */
    fun resume(c: Context) {
        paused = false
        firing = false
        if (!enabled()) return
        // service pehle se chal rahi ho to dobara shuru karne ki zaroorat nahi (background se start roka ja sakta hai)
        if (SaraService.running) arm(c) else ensureService(c)
    }

    /** Agar switch ON hai par service nahi chal rahi (app band hui thi) */
    fun revive(c: Context) {
        if (enabled() && !armed && !SaraService.running) ensureService(c)
    }

    // ---------------- listening loop ----------------
    private fun hold() {
        try {
            val c = ctx ?: return
            if (wl == null) wl = (c.getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sara:wake").apply { setReferenceCounted(false) }
            if (wl?.isHeld != true) wl?.acquire(3 * 60 * 60 * 1000L)
        } catch (_: Exception) { }
    }

    private fun lang(): String = Store.s("wakelang", "en-IN").ifBlank { "en-IN" }

    private fun begin() {
        val c = ctx ?: return
        if (!armed || paused || !enabled() || Brain.active || firing || listening) return
        if (c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        try {
            hold()
            val r = sr ?: SpeechRecognizer.createSpeechRecognizer(c).also { it.setRecognitionListener(listener); sr = it }
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang())
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, c.packageName)
            listening = true
            lastBegin = android.os.SystemClock.elapsedRealtime()
            r.startListening(i)
            // kuch phones par recognizer bina error diye atak jata hai: 26 sec baad naya shuru
            main.postDelayed({
                if (listening && armed && !paused && android.os.SystemClock.elapsedRealtime() - lastBegin >= 25000L) {
                    destroy(); again(300L)
                }
            }, 26000L)
        } catch (e: Throwable) {
            listening = false
            Brain.logd("wake begin: ${e.message}")
            destroy()
            again(2000L)
        }
    }

    private fun again(ms: Long) {
        if (!armed || paused || !enabled()) return
        main.postDelayed({ begin() }, ms)
    }

    private fun destroy() {
        listening = false
        try { sr?.cancel() } catch (_: Throwable) { }
        try { sr?.destroy() } catch (_: Throwable) { }
        sr = null
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(p: Bundle?) { fails = 0 }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(v: Float) {}
        override fun onBufferReceived(b: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(t: Int, p: Bundle?) {}
        override fun onPartialResults(b: Bundle?) { check(b, false) }
        override fun onResults(b: Bundle?) {
            listening = false
            if (!check(b, true)) again(150L)
        }
        override fun onError(e: Int) {
            listening = false
            when (e) {
                9 -> { // permission
                    Brain.logd("wake: mic permission nahi"); Store.put("wake", false); disarm()
                }
                6, 7 -> again(120L)                       // khamoshi / koi match nahi: foran dobara
                10 -> { destroy(); again(15000L) }        // too many requests
                12, 13 -> {                               // zabaan available nahi
                    if (lang() != "en-US") { Store.put("wakelang", "en-US"); destroy(); again(500L) } else { destroy(); again(5000L) }
                }
                else -> {                                 // network / audio / busy / server: naya recognizer
                    fails++
                    destroy()
                    again((700L * fails).coerceAtMost(8000L))
                }
            }
        }
    }

    // ---------------- matching ----------------
    private fun norm(s: String): String =
        s.lowercase().replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s]"), " ").replace(Regex("\\s+"), " ").trim()

    /** null = wake word nahi; warna wake word ke baad ka hissa (khali bhi ho sakta hai) */
    fun match(raw: String): String? {
        val t = norm(raw)
        if (t.isEmpty()) return null
        val custom = norm(Store.s("wakephrase", ""))
        if (custom.isNotEmpty()) {
            val i = t.indexOf(custom)
            return if (i >= 0) t.substring(i + custom.length).trim() else null
        }
        val words = t.split(' ').filter { it.isNotEmpty() }
        for (i in words.indices) {
            if (words[i] in subs && (i == 0 || words[i - 1] in pre)) {
                return words.drop(i + 1).joinToString(" ")
            }
        }
        return null
    }

    private fun check(b: Bundle?, isFinal: Boolean): Boolean {
        if (firing || paused) return false
        val list = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return false
        for (x in list) {
            val rest = match(x) ?: continue
            lastRest = rest
            if (isFinal) fireNow() else schedule()
            return true
        }
        return false
    }

    private fun schedule() {
        if (fireRunnable != null) return
        val r = Runnable { fireNow() }
        fireRunnable = r
        main.postDelayed(r, 1000L)   // "hey sara ..." ke baad ka hukm bhi sun lo
    }

    private fun cancelFire() {
        fireRunnable?.let { main.removeCallbacks(it) }
        fireRunnable = null
    }

    private fun fireNow() {
        cancelFire()
        if (firing) return
        firing = true
        val rest = lastRest
        lastRest = ""
        destroy()
        buzz()
        main.postDelayed({
            val c = ctx
            if (c == null) { firing = false; return@postDelayed }
            val err = try { Brain.startFromWake(c, rest) } catch (e: Throwable) { e.message ?: "error" }
            if (err != null) {
                Brain.logd("wake se start nahi hua: $err")
                firing = false
                again(1500L)
            }
            // theek hua to firing tab tak true rehta hai jab tak session khatam na ho (resume() use False karta hai)
        }, 150L)
    }

    private fun buzz() {
        try {
            val v = ctx?.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            v.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Throwable) { }
    }
}
