package com.sara.assistant

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Masla dhoondne wali jaanch: sab kuch asli test karti hai (andaza nahi) aur saaf likhti hai ke kya theek / kya kharab hai. Worker thread par chalao. */
object Diag {
    private val http = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).build()

    private fun get(url: String, key: String = ""): String = try {
        val rb = Request.Builder().url(url)
        if (key.isNotEmpty()) rb.header("x-goog-api-key", key)
        val t0 = System.currentTimeMillis()
        http.newCall(rb.build()).execute().use { r -> "code ${r.code} (${System.currentTimeMillis() - t0} ms)" }
    } catch (e: Exception) { "FAIL: ${e.javaClass.simpleName} ${e.message?.take(60)}" }

    fun run(ctx: Context): String {
        val sb = StringBuilder()
        sb.append("SARA Diagnostics\nAndroid ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT}), ${android.os.Build.MODEL}\n\n")
        val key = Store.s("key")
        sb.append("1) Internet / Google: ").append(get("https://generativelanguage.googleapis.com/")).append('\n')
        sb.append("2) Gemini key: ").append(if (key.isBlank()) "NAHI daali" else "daali hai, test: " + get("https://generativelanguage.googleapis.com/v1beta/models?pageSize=1", key)).append('\n')
        sb.append("   (code 200 = theek, 400/403 = key galat ya band, 429 = muft quota poora)\n")
        sb.append("3) OpenRouter key: ").append(if (Store.s("or_key").isBlank()) "nahi daali" else "daali hai").append('\n')
        sb.append("4) Live model: ").append(Store.s("model").ifBlank { "Auto" }).append(" | models: Gemini ${Router.count("gem")}, OpenRouter ${Router.count("or")}\n")
        sb.append("5) Voice session abhi: ").append(if (Brain.active) "chal rahi hai" else "band").append('\n')
        sb.append("\n").append(Actions.permissionStatus(ctx)).append('\n')
        sb.append("\nMind (yaaddasht): ${Mind.count()} records\n")
        if (Llm.lastError.isNotBlank()) sb.append("Aakhri AI error: ").append(Llm.lastError.take(160)).append('\n')
        if (Router.lastError.isNotBlank()) sb.append("Router error: ").append(Router.lastError.take(160)).append('\n')
        sb.append("\n6) Awaaz test: ").append(beep()).append('\n')
        sb.append("\nAakhri activity log:\n").append(Brain.logText().ifBlank { "(khali)" })
        return sb.toString()
    }

    /** 0.6 sec ki beep: sunayi de to speaker/volume theek hai, na de to media volume ya Bluetooth dekho */
    private fun beep(): String = try {
        val sr = 24000
        val n = sr * 6 / 10
        val data = ShortArray(n) { i -> (Math.sin(2.0 * Math.PI * 523.0 * i / sr) * 9000).toInt().toShort() }
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(sr).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(n * 2).setTransferMode(AudioTrack.MODE_STATIC).build()
        t.write(data, 0, n)
        t.play()
        Thread.sleep(750)
        t.release()
        "beep chali: ab sunayi di? (nahi di to media volume / Bluetooth / silent dekho)"
    } catch (e: Exception) { "beep nahi chal saki: ${e.message}" }
}
