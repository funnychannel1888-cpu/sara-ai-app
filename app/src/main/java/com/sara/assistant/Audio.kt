package com.sara.assistant

import android.annotation.SuppressLint
import android.media.*
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import java.util.concurrent.Executors

class Recorder(private val cb: (ByteArray) -> Unit) {
    @Volatile private var run = false

    @SuppressLint("MissingPermission")
    fun start() {
        if (run) return
        val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val a = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, 16000,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 6400))
        if (a.state != AudioRecord.STATE_INITIALIZED) {
            a.release()
            throw IllegalStateException("Mic shuru nahi hua (koi aur app mic use kar rahi hai ya permission nahi)")
        }
        var aec: AcousticEchoCanceler? = null
        var ns: NoiseSuppressor? = null
        try { if (AcousticEchoCanceler.isAvailable()) aec = AcousticEchoCanceler.create(a.audioSessionId)?.also { it.enabled = true } } catch (_: Throwable) { }
        try { if (NoiseSuppressor.isAvailable()) ns = NoiseSuppressor.create(a.audioSessionId)?.also { it.enabled = true } } catch (_: Throwable) { }
        a.startRecording()
        run = true
        Thread {
            val b = ByteArray(3200)
            try {
                while (run) {
                    val n = a.read(b, 0, b.size)
                    if (n > 0) cb(b.copyOf(n)) else if (n < 0) break
                }
            } catch (_: Throwable) { }
            try { a.stop() } catch (_: Throwable) { }
            try { a.release() } catch (_: Throwable) { }
            try { aec?.release() } catch (_: Throwable) { }
            try { ns?.release() } catch (_: Throwable) { }
        }.start()
    }
    fun stop() { run = false }
}

/** Audio chalata hai aur har 20ms ki (zor, zcr) list rakhta hai taaki hont asli playback ke saath hilen. */
class Player {
    private val t = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(24000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setBufferSizeInBytes(AudioTrack.getMinBufferSize(24000, AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT) * 4)
        .setTransferMode(AudioTrack.MODE_STREAM).build()
    private val ex = Executors.newSingleThreadExecutor()
    private val lock = Any()
    private val frames = ArrayList<FloatArray>()
    private var firstFrame = 0L
    private var baseHead = 0
    @Volatile private var epoch = 0
    @Volatile private var enq = 0L
    @Volatile private var lastMove = System.currentTimeMillis()
    private var lastHead = 0
    private var accSq = 0.0
    private var accZc = 0
    private var accN = 0
    private var prev = 0

    init { t.play() }

    fun play(b: ByteArray) {
        val e = epoch
        enq += b.size / 2
        lastMove = System.currentTimeMillis()
        ex.execute {
            try {
                if (e != epoch) return@execute
                analyze(b)
                var offset = 0
                while (offset < b.size && e == epoch) {
                    val written = t.write(b, offset, b.size - offset, AudioTrack.WRITE_BLOCKING)
                    if (written <= 0) break
                    offset += written
                }
            } catch (_: Throwable) { }
        }
    }

    /** Abhi awaaz chal rahi hai ya buffer mein baaki hai? (mic ko tab band rakhne ke liye) */
    fun busy(): Boolean = try {
        val head = t.playbackHeadPosition
        val played = (head - baseHead).toLong()
        val now = System.currentTimeMillis()
        if (head != lastHead) { lastHead = head; lastMove = now }
        val pend = enq - played > 1500L
        // Agar playback aage nahi barh rahi (write fail / track ruk gaya) to "busy" hamesha True reh kar mic ko hamesha ke liye mute kar deta tha (SARA chup ho jati thi). 2.5 s se zyada atki ho to khud theek.
        if (pend && now - lastMove > 2500L) { enq = played; false } else pend
    } catch (_: Throwable) { false }

    private fun analyze(b: ByteArray) {
        synchronized(lock) {
            var i = 0
            while (i + 1 < b.size) {
                val v = ((b[i].toInt() and 0xFF) or (b[i + 1].toInt() shl 8)).toShort().toInt()
                accSq += v.toDouble() * v
                if ((v >= 0) != (prev >= 0)) accZc++
                prev = v
                accN++
                if (accN == 480) {
                    val rms = Math.sqrt(accSq / 480.0).toFloat()
                    // Stable 0..1 envelope for speech; ZCR helps vary the mouth shape.
                    frames.add(floatArrayOf((rms / 10000f).coerceIn(0f, 1f), (accZc / 480f).coerceIn(0f, 1f)))
                    accSq = 0.0; accZc = 0; accN = 0
                }
                i += 2
            }
            if (frames.size > 3000) {
                val drop = frames.size - 2000
                repeat(drop) { frames.removeAt(0) }
                firstFrame += drop
            }
        }
    }

    /** out[0] = zor (0..1), out[1] = zcr (0..1) abhi jo awaaz sunai de rahi hai uski */
    fun mouth(out: FloatArray) {
        try {
            synchronized(lock) {
                val played = (t.playbackHeadPosition - baseHead).toLong() / 480L
                val idx = (played - firstFrame).toInt()
                if (idx in 0 until frames.size) { out[0] = frames[idx][0]; out[1] = frames[idx][1] }
                else { out[0] = 0f; out[1] = 0f }
            }
        } catch (_: Throwable) { out[0] = 0f; out[1] = 0f }
    }

    fun flush() {
        epoch++
        synchronized(lock) {
            frames.clear(); firstFrame = 0; accSq = 0.0; accZc = 0; accN = 0
            try {
                t.pause()
                t.flush()
                baseHead = t.playbackHeadPosition
                t.play()
            } catch (_: IllegalStateException) {
                baseHead = try { t.playbackHeadPosition } catch (_: Throwable) { 0 }
                try { t.play() } catch (_: IllegalStateException) { }
            }
            enq = 0L
            prev = 0
        }
    }

    fun release() {
        epoch++
        try { t.stop() } catch (_: Throwable) { }
        try { t.release() } catch (_: Throwable) { }
        ex.shutdown()
    }
}
