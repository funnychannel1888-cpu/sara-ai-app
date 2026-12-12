package com.sara.assistant

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Gemini Live ke models dhoondhna, connection test karna aur errors ko saaf lafzon mein batana. */
object LiveModels {
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()

    fun explain(code: Int?, msg: String?): String {
        val m = msg.orEmpty()
        return when {
            code == 401 || code == 403 || m.contains("API key", true) || m.contains("PERMISSION_DENIED", true) ->
                "API key galat/band hai ya is key ko Live access nahi ($code). aistudio.google.com/apikey se nayi key lo."
            code == 404 -> "Ye Live model nahi mila (404). Advanced mein Live Model khali chhodo, SARA khud sahi model dhoondh legi."
            code == 429 || m.contains("quota", true) || m.contains("RESOURCE_EXHAUSTED", true) ->
                "Gemini ki limit/quota khatam (429). Thodi der baad try karo ya billing check karo."
            code == 400 || m.contains("Unknown name", true) || m.contains("Invalid JSON", true) -> "Request format ko server ne nahi maana ($code) ${m.take(120)}"
            m.contains("Unable to resolve host", true) || m.contains("timeout", true) || m.contains("failed to connect", true) ->
                "Internet/DNS ka masla. Wi-Fi ya mobile data check karo."
            else -> (if (code != null) "code $code " else "") + m.take(140)
        }
    }

    fun describe(t: Throwable?, r: Response?): String {
        val code = r?.code
        val body = try { r?.body?.string().orEmpty() } catch (_: Throwable) { "" }
        val detail = try { JSONObject(body).optJSONObject("error")?.optString("message") ?: body } catch (_: Throwable) { body }
        return explain(code, (detail.ifBlank { t?.message ?: "" }))
    }

    /** Is key ke Live (bidiGenerateContent) models, behtareen pehle. */
    fun list(key: String): List<String> {
        val out = ArrayList<String>()
        var token = ""
        for (page in 0 until 3) {
            val url = "https://generativelanguage.googleapis.com/v1beta/models?pageSize=200" + if (token.isNotEmpty()) "&pageToken=$token" else ""
            val req = Request.Builder().url(url).header("x-goog-api-key", key).get().build()
            http.newCall(req).execute().use { r ->
                val body = r.body?.string().orEmpty()
                if (!r.isSuccessful) throw IllegalStateException(explain(r.code, body))
                val j = JSONObject(body)
                val a = j.optJSONArray("models") ?: JSONArray()
                for (i in 0 until a.length()) {
                    val m = a.getJSONObject(i)
                    val methods = m.optJSONArray("supportedGenerationMethods") ?: continue
                    var live = false
                    for (k in 0 until methods.length()) if (methods.optString(k) == "bidiGenerateContent") live = true
                    if (live) out.add(m.optString("name").removePrefix("models/"))
                }
                token = j.optString("nextPageToken")
            }
            if (token.isEmpty()) break
        }
        val liveNamed = out.filter { it.contains("live", true) || it.contains("native-audio", true) }
        val pool = if (liveNamed.isNotEmpty()) liveNamed else out
        return pool.sortedWith(compareBy<String>({ it.contains("preview") || it.contains("exp") }, { it.contains("thinking") }).thenByDescending { it })
    }

    /** Jo model chalna chahiye wo batata hai (network ho to list se, warna jo saved hai). */
    fun pick(key: String, current: String): String {
        val now = System.currentTimeMillis()
        val okAt = Store.s("modelOkAt", "0").toLongOrNull() ?: 0L
        if (current.isNotBlank() && Store.s("modelOk") == current && now - okAt < 12 * 3_600_000L) return current
        val l = try { list(key) } catch (_: Exception) { return current.ifBlank { Brain.DEFAULT_MODEL } }
        val m = when {
            current.isNotBlank() && l.contains(current) -> current
            l.isNotEmpty() -> l.first()
            else -> current.ifBlank { Brain.DEFAULT_MODEL }
        }
        Store.put("modelOk", m)
        Store.put("modelOkAt", now.toString())
        return m
    }

    private fun wsUrl(key: String) =
        "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$key"

    /** Live handshake test: setupComplete aaya to "OK:..." warna wajah. Blocking, worker thread par chalao. */
    fun test(key: String, model: String): String {
        val latch = CountDownLatch(1)
        val res = arrayOf("")
        val client = OkHttpClient.Builder().readTimeout(0, TimeUnit.SECONDS).build()
        fun done(s: String) { if (res[0].isEmpty()) { res[0] = s; latch.countDown() } }
        val ws = client.newWebSocket(Request.Builder().url(wsUrl(key)).build(), object : WebSocketListener() {
            override fun onOpen(w: WebSocket, r: Response) {
                val setup = JSONObject().put("setup", JSONObject().put("model", "models/$model")
                    .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("AUDIO"))))
                w.send(setup.toString())
            }
            override fun onMessage(w: WebSocket, text: String) { if (text.contains("setupComplete")) done("OK") }
            override fun onMessage(w: WebSocket, bytes: ByteString) { if (bytes.utf8().contains("setupComplete")) done("OK") }
            override fun onFailure(w: WebSocket, t: Throwable, r: Response?) { done(describe(t, r)) }
            override fun onClosed(w: WebSocket, code: Int, reason: String) { done(explain(code, reason).ifBlank { "closed $code" }) }
        })
        val finished = latch.await(14, TimeUnit.SECONDS)
        try { ws.close(1000, "test") } catch (_: Throwable) { }
        return if (!finished) "Server ne 14 second mein jawab nahi diya (network slow ya model ghalat)" else res[0]
    }
}
